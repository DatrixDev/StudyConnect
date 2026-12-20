package com.studyconnect.server.service.ai;

import com.google.gson.JsonObject;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Cổng duy nhất để Server gọi Nexora AI (n8n).
 *
 * <ul>
 *   <li>Ba làn xử lý có giới hạn: {@link Lane#INTERACTIVE} cho câu hỏi của người dùng (số luồng và hàng đợi theo
 *       cấu hình), {@link Lane#LEARNING} cho tóm tắt/tạo trắc nghiệm/thẻ ghi nhớ (việc dài, mặc định một luồng) và
 *       {@link Lane#BACKGROUND} một luồng cho nạp tài liệu và gợi ý, để việc dài không chiếm chỗ của người đang hỏi.</li>
 *   <li>Mỗi người chỉ có tối đa {@code maxPendingPerUser} yêu cầu chưa xong.</li>
 *   <li>Mỗi lần gọi có timeout; lỗi tạm thời (mất kết nối, timeout, 429/502/503/504) được thử lại tối đa
 *       {@code maxRetries} lần, lỗi nghiệp vụ thì không.</li>
 *   <li>Circuit breaker riêng cho từng workflow: lỗi liên tiếp thì từ chối ngay trong một khoảng thời gian.</li>
 *   <li>Hủy được cả khi đang chờ trong hàng đợi lẫn khi đang chờ n8n trả lời.</li>
 * </ul>
 *
 * Gateway không ghi database; dịch vụ gọi nó lưu trạng thái trong {@link Job#started()} và {@link Job#finished}.
 */
public final class AiGateway {
    public enum Lane { INTERACTIVE, LEARNING, BACKGROUND }

    /** Workflow được gọi; mỗi loại có circuit breaker riêng. */
    public enum Target { CHAT, INGEST, LEARNING, RECOMMEND, INSIGHT }

    public static final int DEFAULT_LEARNING_THREADS = 1;
    public static final int DEFAULT_LEARNING_QUEUE = 16;

    public enum Status { COMPLETED, FAILED, CANCELLED }

    static final int BACKGROUND_QUEUE_CAPACITY = 2_000;
    static final int MAX_RECENT_ERRORS = 50;
    static final long RETRY_BACKOFF_MILLIS = 750;

    /** Một yêu cầu AI. {@link #finished} được gọi đúng một lần, kể cả khi bị hủy trước khi chạy. */
    public interface Job {
        default void started() {
        }

        void run(Call call) throws AiException;

        void finished(Outcome outcome);
    }

    public record Outcome(Status status, AiException error, long latencyMs, int attempts) {
    }

    public record ErrorEntry(long at, String target, String code, String message, String correlationId) {
    }

    public record Snapshot(long submitted, long completed, long failed, long cancelled, long rejected, int running,
                           int queuedInteractive, int queuedLearning, int queuedBackground, long averageLatencyMs,
                           long lastLatencyMs,
                           Map<Target, CircuitBreaker.State> circuits, Map<Target, Long> retryAfterMillis,
                           List<ErrorEntry> recentErrors) {
    }

    /** Ngữ cảnh của một yêu cầu đang chạy: mọi lời gọi ra ngoài phải đi qua {@link #post}. */
    public final class Call {
        private final Entry entry;
        private int attempts;

        private Call(Entry entry) {
            this.entry = entry;
        }

        public Cancellation cancellation() {
            return entry.cancellation;
        }

        public String correlationId() {
            return entry.correlationId;
        }

        int attempts() {
            return attempts;
        }

        public JsonObject post(Target target, String url, JsonObject body, Duration timeout) throws AiException {
            if (url == null || url.isBlank()) {
                throw new AiException(AiException.Code.NOT_CONFIGURED, "Chưa cấu hình URL workflow " + target);
            }
            CircuitBreaker breaker = breakers.get(target);
            AiException last = null;
            for (int attempt = 0; attempt <= settings.maxRetries(); attempt++) {
                entry.cancellation.throwIfCancelled();
                if (!breaker.tryAcquire()) {
                    long seconds = Math.max(1, (breaker.retryAfterMillis() + 999) / 1000);
                    throw new AiException(AiException.Code.UNAVAILABLE,
                            "Nexora AI đang tạm ngắt sau nhiều lỗi liên tiếp, thử lại sau " + seconds + " giây");
                }
                attempts++;
                try {
                    JsonObject result = transport.post(url, body, timeout, entry.cancellation);
                    breaker.onSuccess();
                    return result;
                } catch (AiException exception) {
                    switch (exception.code()) {
                        case CANCELLED -> {
                            breaker.release();
                            throw exception;
                        }
                        // Dịch vụ vẫn trả lời được: không tính là sự cố kết nối.
                        case REJECTED -> breaker.onSuccess();
                        default -> breaker.onFailure();
                    }
                    last = exception;
                    if (!exception.retryable() || attempt >= settings.maxRetries()) throw exception;
                    entry.cancellation.sleep(RETRY_BACKOFF_MILLIS * (attempt + 1));
                }
            }
            throw last;
        }
    }

    private static final class Entry {
        final String correlationId;
        final Lane lane;
        final Long userId;
        final Job job;
        final Cancellation cancellation = new Cancellation();
        final AtomicBoolean finished = new AtomicBoolean();
        /** 0 = đang chờ, 1 = đang chạy, 2 = bị hủy trước khi chạy. */
        final AtomicInteger phase = new AtomicInteger();
        volatile boolean started;
        volatile Future<?> future;
        volatile long startedAt;
        volatile int attempts;

        Entry(String correlationId, Lane lane, Long userId, Job job) {
            this.correlationId = correlationId;
            this.lane = lane;
            this.userId = userId;
            this.job = job;
        }
    }

    private final AiSettings settings;
    private final AiTransport transport;
    private final LongSupplier clock;
    private final Map<Target, CircuitBreaker> breakers = new EnumMap<>(Target.class);
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Map<Long, AtomicInteger> pendingByUser = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor interactive;
    private final ThreadPoolExecutor learning;
    private final ThreadPoolExecutor background;
    private final AtomicLong submitted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong cancelled = new AtomicLong();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong latencyTotal = new AtomicLong();
    private final AtomicLong latencyCount = new AtomicLong();
    private final AtomicLong lastLatency = new AtomicLong();
    private final AtomicInteger running = new AtomicInteger();
    private final Deque<ErrorEntry> recentErrors = new ArrayDeque<>();
    private volatile boolean shutdown;

    public AiGateway(AiSettings settings, AiTransport transport) {
        this(settings, transport, System::currentTimeMillis);
    }

    public AiGateway(AiSettings settings, AiTransport transport, LongSupplier clock) {
        this(settings, transport, clock, DEFAULT_LEARNING_THREADS, DEFAULT_LEARNING_QUEUE);
    }

    public AiGateway(AiSettings settings, AiTransport transport, LongSupplier clock, int learningThreads,
                     int learningQueue) {
        this.settings = settings;
        this.transport = transport;
        this.clock = clock;
        for (Target target : Target.values()) {
            breakers.put(target, new CircuitBreaker(target.name(), settings.circuitFailures(),
                    settings.circuitOpen().toMillis(), clock));
        }
        this.interactive = executor("nexora-ai-", settings.maxConcurrent(), settings.queueCapacity());
        this.learning = executor("nexora-learn-", Math.max(1, learningThreads), Math.max(1, learningQueue));
        this.background = executor("nexora-index-", 1, BACKGROUND_QUEUE_CAPACITY);
    }

    private static ThreadPoolExecutor executor(String prefix, int threads, int capacity) {
        AtomicInteger counter = new AtomicInteger();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(threads, threads, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(capacity), runnable -> {
            Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    public AiSettings settings() {
        return settings;
    }

    /** Có thể nhận thêm yêu cầu của người này không (kiểm tra trước khi ghi database). */
    public boolean canAccept(long userId) {
        return !shutdown && pendingFor(userId) < settings.maxPendingPerUser();
    }

    public int pendingFor(long userId) {
        AtomicInteger count = pendingByUser.get(userId);
        return count == null ? 0 : count.get();
    }

    public boolean isPending(String correlationId) {
        return entries.containsKey(correlationId);
    }

    /**
     * Đưa yêu cầu vào hàng đợi.
     *
     * @throws AiException {@link AiException.Code#BUSY} khi hàng đợi đầy hoặc người dùng có quá nhiều yêu cầu chờ
     */
    public void submit(Lane lane, Long userId, String correlationId, Job job) throws AiException {
        if (shutdown) throw new AiException(AiException.Code.BUSY, "Server đang dừng Nexora AI");
        Entry entry = new Entry(correlationId, lane, userId, job);
        if (userId != null) {
            AtomicInteger count = pendingByUser.computeIfAbsent(userId, id -> new AtomicInteger());
            if (count.incrementAndGet() > settings.maxPendingPerUser()) {
                count.decrementAndGet();
                rejected.incrementAndGet();
                throw new AiException(AiException.Code.BUSY, "Bạn đang có " + settings.maxPendingPerUser()
                        + " yêu cầu Nexora AI chưa xong. Vui lòng đợi hoặc hủy bớt.");
            }
        }
        if (entries.putIfAbsent(correlationId, entry) != null) {
            releaseUser(entry);
            throw new IllegalArgumentException("Mã yêu cầu AI bị trùng");
        }
        try {
            entry.future = executorFor(lane).submit(() -> execute(entry));
        } catch (RejectedExecutionException exception) {
            entries.remove(correlationId, entry);
            releaseUser(entry);
            rejected.incrementAndGet();
            throw new AiException(AiException.Code.BUSY, switch (lane) {
                case INTERACTIVE -> "Nexora AI đang có quá nhiều yêu cầu, vui lòng thử lại sau ít phút.";
                case LEARNING -> "Đang có nhiều yêu cầu tóm tắt/tạo đề chờ xử lý, vui lòng thử lại sau ít phút.";
                case BACKGROUND -> "Hàng đợi xử lý nền của Nexora AI đã đầy";
            });
        }
        submitted.incrementAndGet();
    }

    private ThreadPoolExecutor executorFor(Lane lane) {
        return switch (lane) {
            case INTERACTIVE -> interactive;
            case LEARNING -> learning;
            case BACKGROUND -> background;
        };
    }

    /** @return false nếu không còn yêu cầu này (đã xong hoặc chưa từng có) */
    public boolean cancel(String correlationId) {
        Entry entry = entries.get(correlationId);
        if (entry == null) return false;
        entry.cancellation.cancel();
        if (entry.phase.compareAndSet(0, 2)) {
            // Chưa chạy: bỏ khỏi hàng đợi và kết thúc ngay. Đang chạy thì cờ hủy làm lời gọi n8n dừng lại.
            Future<?> future = entry.future;
            if (future != null) future.cancel(false);
            finish(entry, Status.CANCELLED, new AiException(AiException.Code.CANCELLED, "Đã hủy"));
        }
        return true;
    }

    private void execute(Entry entry) {
        if (!entry.phase.compareAndSet(0, 1)) return;
        if (entry.cancellation.isCancelled()) {
            finish(entry, Status.CANCELLED, new AiException(AiException.Code.CANCELLED, "Đã hủy"));
            return;
        }
        entry.started = true;
        entry.startedAt = clock.getAsLong();
        running.incrementAndGet();
        Call call = new Call(entry);
        try {
            entry.job.started();
            entry.job.run(call);
            entry.attempts = call.attempts();
            finish(entry, Status.COMPLETED, null);
        } catch (AiException exception) {
            entry.attempts = call.attempts();
            boolean wasCancelled = exception.code() == AiException.Code.CANCELLED || entry.cancellation.isCancelled();
            finish(entry, wasCancelled ? Status.CANCELLED : Status.FAILED,
                    wasCancelled && exception.code() != AiException.Code.CANCELLED
                            ? new AiException(AiException.Code.CANCELLED, "Đã hủy", exception) : exception);
        } catch (RuntimeException exception) {
            entry.attempts = call.attempts();
            System.err.println("[NEXORA] Lỗi nội bộ khi xử lý " + entry.correlationId + ": " + exception);
            finish(entry, Status.FAILED,
                    new AiException(AiException.Code.BAD_RESPONSE, "Lỗi nội bộ khi xử lý kết quả AI", exception));
        } finally {
            running.decrementAndGet();
        }
    }

    private void finish(Entry entry, Status status, AiException error) {
        if (!entry.finished.compareAndSet(false, true)) return;
        entries.remove(entry.correlationId, entry);
        releaseUser(entry);
        long latency = entry.started ? Math.max(0, clock.getAsLong() - entry.startedAt) : 0;
        switch (status) {
            case COMPLETED -> {
                completed.incrementAndGet();
                latencyTotal.addAndGet(latency);
                latencyCount.incrementAndGet();
                lastLatency.set(latency);
            }
            case FAILED -> {
                failed.incrementAndGet();
                rememberError(entry, error);
            }
            case CANCELLED -> cancelled.incrementAndGet();
        }
        try {
            entry.job.finished(new Outcome(status, error, latency, entry.attempts));
        } catch (RuntimeException exception) {
            System.err.println("[NEXORA] Không lưu được kết quả " + entry.correlationId + ": " + exception);
        }
    }

    private void releaseUser(Entry entry) {
        if (entry.userId == null) return;
        AtomicInteger count = pendingByUser.get(entry.userId);
        if (count != null && count.decrementAndGet() <= 0) pendingByUser.remove(entry.userId, count);
    }

    private void rememberError(Entry entry, AiException error) {
        String code = error == null ? "UNKNOWN" : error.code().name();
        String message = error == null || error.getMessage() == null ? "" : error.getMessage();
        if (message.length() > 300) message = message.substring(0, 300) + "…";
        synchronized (recentErrors) {
            recentErrors.addFirst(new ErrorEntry(clock.getAsLong(), entry.lane.name(), code, message,
                    entry.correlationId));
            while (recentErrors.size() > MAX_RECENT_ERRORS) recentErrors.removeLast();
        }
    }

    public CircuitBreaker breaker(Target target) {
        return breakers.get(target);
    }

    public Snapshot snapshot() {
        Map<Target, CircuitBreaker.State> circuits = new EnumMap<>(Target.class);
        Map<Target, Long> retryAfter = new EnumMap<>(Target.class);
        for (Map.Entry<Target, CircuitBreaker> breaker : breakers.entrySet()) {
            circuits.put(breaker.getKey(), breaker.getValue().state());
            retryAfter.put(breaker.getKey(), breaker.getValue().retryAfterMillis());
        }
        List<ErrorEntry> errors;
        synchronized (recentErrors) {
            errors = new ArrayList<>(recentErrors);
        }
        long count = latencyCount.get();
        return new Snapshot(submitted.get(), completed.get(), failed.get(), cancelled.get(), rejected.get(),
                running.get(), interactive.getQueue().size(), learning.getQueue().size(), background.getQueue().size(),
                count == 0 ? 0 : latencyTotal.get() / count, lastLatency.get(), circuits, retryAfter, errors);
    }

    /** Dừng Server: hủy mọi yêu cầu đang chờ/đang chạy (kết quả được lưu là CANCELLED). */
    public void shutdown() {
        shutdown = true;
        for (Entry entry : new ArrayList<>(entries.values())) cancel(entry.correlationId);
        interactive.shutdownNow();
        learning.shutdownNow();
        background.shutdownNow();
    }
}
