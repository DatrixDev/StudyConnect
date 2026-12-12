package com.studyconnect.server.service;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.network.tcp.ClientConnectionManager;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;

public class CallService implements AutoCloseable {
    public static final String RINGING = "RINGING";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String REJECTED = "REJECTED";
    public static final String MISSED = "MISSED";
    public static final String ENDED = "ENDED";

    /** Cuộc gọi đã nhận mà quá thời gian này không có gói media nào thì xem như mất kết nối. */
    private static final long MEDIA_TIMEOUT_MILLIS = 30_000;

    private final ClientConnectionManager connectionManager;
    private final CallHistoryDAO historyDAO;
    private final long ringTimeoutMillis;
    private final Map<Long, String> activeCallsByUser = new ConcurrentHashMap<>();
    private final Map<String, CallDTO> calls = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> ringTimers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "studyconnect-call-timer");
        thread.setDaemon(true);
        return thread;
    });
    // Ghi lịch sử tuần tự ngoài khóa cuộc gọi để MySQL chậm không làm treo signaling.
    private final ExecutorService historyWriter = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "studyconnect-call-history");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Consumer<CallDTO> autoEndListener;
    private volatile ToLongFunction<String> mediaActivity;

    public CallService(ClientConnectionManager connectionManager) {
        this(connectionManager, null, 45);
    }

    public CallService(ClientConnectionManager connectionManager, CallHistoryDAO historyDAO, int ringTimeoutSeconds) {
        if (connectionManager == null) {
            throw new IllegalArgumentException(
                    "ConnectionManager không được null"
            );
        }
        if (ringTimeoutSeconds <= 0) throw new IllegalArgumentException("Timeout đổ chuông không hợp lệ");
        this.connectionManager = connectionManager;
        this.historyDAO = historyDAO;
        this.ringTimeoutMillis = TimeUnit.SECONDS.toMillis(ringTimeoutSeconds);
        scheduler.scheduleWithFixedDelay(this::checkMediaActivity, 5, 5, TimeUnit.SECONDS);
    }

    /** Được gọi khi Server tự kết thúc cuộc gọi (không trả lời, mất media). */
    public void setAutoEndListener(Consumer<CallDTO> listener) {
        autoEndListener = listener;
    }

    /** Trả về thời điểm nhận gói media gần nhất của cuộc gọi (0 nếu chưa có). */
    public void setMediaActivity(ToLongFunction<String> activity) {
        mediaActivity = activity;
    }

    public synchronized CallDTO requestCall(long callerId, CallRequestDTO request) {
        if (request == null) {
            throw new IllegalArgumentException(
                    "Thông tin cuộc gọi không hợp lệ"
            );
        }
        long calleeId = request.getCalleeId();
        if (callerId <= 0 || calleeId <= 0 || callerId == calleeId) {
            throw new IllegalArgumentException(
                    "Người gọi hoặc người nhận không hợp lệ"
            );
        }

        String type = request.getType();

        if (type == null || (!type.equalsIgnoreCase("AUDIO") && !type.equalsIgnoreCase("VIDEO"))) {
            throw new IllegalArgumentException(
                    "Loại cuộc gọi phải là AUDIO hoặc VIDEO"
            );
        }

        if (!connectionManager.getOnlineUserIds().contains(calleeId)) {
            throw new NoSuchElementException(
                    "Người nhận không online"
            );
        }

        if (activeCallsByUser.containsKey(callerId) || activeCallsByUser.containsKey(calleeId)) {
            throw new IllegalArgumentException(
                    "Người dùng đang có cuộc gọi khác"
            );
        }
        long now = System.currentTimeMillis();

        CallDTO call = new CallDTO(
                UUID.randomUUID().toString(),
                callerId,
                calleeId,
                type.toUpperCase(),
                RINGING,
                now
        );
        calls.put(call.getCallId(), call);
        activeCallsByUser.put(callerId, call.getCallId());
        activeCallsByUser.put(calleeId, call.getCallId());
        ringTimers.put(call.getCallId(), scheduler.schedule(
                () -> expireRinging(call.getCallId()), ringTimeoutMillis, TimeUnit.MILLISECONDS));
        persist(call, true);

        return copy(call);
    }

    /** Gắn tên hiển thị để Client không phải tra cứu khi hiện cuộc gọi đến. */
    public synchronized CallDTO setParticipantNames(String callId, String callerName, String calleeName) {
        CallDTO call = requireCall(callId);
        call.setCallerName(callerName);
        call.setCalleeName(calleeName);
        return copy(call);
    }

    public synchronized CallDTO acceptCall(
            long userId,
            String callId
    ) {
        CallDTO call = requireCall(callId);
        if (call.getCalleeId() != userId) {
            throw new SecurityException(
                    "Bạn không phải người nhận cuộc gọi này"
            );
        }
        if (!RINGING.equals(call.getStatus())) {
            throw new IllegalArgumentException(
                    "Cuộc gọi không còn ở trạng thái chờ"
            );
        }
        cancelRingTimer(callId);
        call.setStatus(ACCEPTED);
        call.setAnsweredAt(System.currentTimeMillis());
        persist(call, false);
        return copy(call);
    }

    public synchronized CallDTO rejectCall(
            long userId,
            String callId
    ) {
        CallDTO call = requireCall(callId);
        if (call.getCalleeId() != userId) {
            throw new SecurityException(
                    "Cuộc gọi không hợp lệ"
            );
        }
        if (!RINGING.equals(call.getStatus())) {
            throw new IllegalArgumentException(
                    "Cuộc gọi không còn ở trạng thái chờ"
            );
        }
        return finish(call, REJECTED, "REJECTED");
    }

    public synchronized CallDTO endCall(long userId, String callId) {
        return endCall(userId, callId, "HANGUP");
    }

    private CallDTO endCall(long userId, String callId, String reason) {
        CallDTO call = requireCall(callId);
        if (call.getCallerId() != userId
                && call.getCalleeId() != userId) {
            throw new SecurityException(
                    "Bạn không thuộc cuộc gọi này"
            );
        }
        // Người gọi hủy khi chưa có người nhận: ghi nhận là cuộc gọi bị hủy.
        String endReason = RINGING.equals(call.getStatus()) && "HANGUP".equals(reason) ? "CANCELLED" : reason;
        return finish(call, ENDED, endReason);
    }

    /** Quản trị viên kết thúc phiên giao tiếp. */
    public synchronized CallDTO endCallByAdmin(String callId) {
        return finish(requireCall(callId), ENDED, "ADMIN");
    }

    public synchronized CallDTO disconnectUser(long userId) {
        String callId = activeCallsByUser.get(userId);
        return callId == null ? null : endCall(userId, callId, "DISCONNECTED");
    }

    public List<CallDTO> getActiveCalls() {
        List<CallDTO> result = new ArrayList<>();
        for (CallDTO call : calls.values()) result.add(copy(call));
        result.sort((first, second) -> Long.compare(second.getCreatedAt(), first.getCreatedAt()));
        return result;
    }

    public boolean isParticipant(String callId, long userId) {
        CallDTO call = callId == null ? null : calls.get(callId);
        return call != null && (call.getCallerId() == userId || call.getCalleeId() == userId);
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        historyWriter.shutdown();
    }

    private void expireRinging(String callId) {
        CallDTO ended;
        synchronized (this) {
            CallDTO call = calls.get(callId);
            if (call == null || !RINGING.equals(call.getStatus())) return;
            ended = finish(call, MISSED, "NO_ANSWER");
        }
        notifyAutoEnd(ended);
    }

    private void checkMediaActivity() {
        ToLongFunction<String> activity = mediaActivity;
        if (activity == null) return;
        long now = System.currentTimeMillis();
        List<CallDTO> ended = new ArrayList<>();
        synchronized (this) {
            for (CallDTO call : new ArrayList<>(calls.values())) {
                if (!ACCEPTED.equals(call.getStatus())) continue;
                long last = Math.max(call.getAnsweredAt(), activity.applyAsLong(call.getCallId()));
                if (now - last > MEDIA_TIMEOUT_MILLIS) ended.add(finish(call, ENDED, "MEDIA_TIMEOUT"));
            }
        }
        for (CallDTO call : ended) notifyAutoEnd(call);
    }

    private CallDTO finish(CallDTO call, String status, String reason) {
        if (!RINGING.equals(call.getStatus()) && !ACCEPTED.equals(call.getStatus())) {
            throw new IllegalArgumentException("Cuộc gọi đã kết thúc");
        }
        cancelRingTimer(call.getCallId());
        call.setStatus(status);
        call.setEndReason(reason);
        call.setEndedAt(System.currentTimeMillis());
        clearActiveUsers(call);
        calls.remove(call.getCallId());
        persist(call, false);
        return copy(call);
    }

    private void notifyAutoEnd(CallDTO call) {
        Consumer<CallDTO> listener = autoEndListener;
        if (listener == null || call == null) return;
        try {
            listener.accept(call);
        } catch (RuntimeException exception) {
            System.err.println("Không thể thông báo kết thúc cuộc gọi: " + exception.getMessage());
        }
    }

    private void cancelRingTimer(String callId) {
        ScheduledFuture<?> timer = ringTimers.remove(callId);
        if (timer != null) timer.cancel(false);
    }

    private CallDTO requireCall(
            String callId
    ) {
        if (callId == null || callId.isBlank()) {
            throw new IllegalArgumentException(
                    "Mã cuộc gọi không hợp lệ"
            );
        }
        CallDTO call = calls.get(callId);
        if (call == null) {
            throw new NoSuchElementException(
                    "Không tìm thấy cuộc gọi hoặc cuộc gọi đã kết thúc"
            );
        }
        return call;
    }

    private void clearActiveUsers(CallDTO call) {
        activeCallsByUser.remove(
                call.getCallerId(),
                call.getCallId()
        );

        activeCallsByUser.remove(
                call.getCalleeId(),
                call.getCallId()
        );
    }

    private void persist(CallDTO call, boolean created) {
        if (historyDAO == null) return;
        CallDTO snapshot = copy(call);
        try {
            historyWriter.execute(() -> {
                try {
                    if (created) historyDAO.insert(snapshot);
                    else historyDAO.update(snapshot);
                } catch (SQLException exception) {
                    System.err.println("Không thể lưu lịch sử cuộc gọi " + snapshot.getCallId()
                            + ": " + exception.getMessage());
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Server đang dừng: bản ghi dang dở được đóng lại ở lần khởi động sau.
        }
    }

    private CallDTO copy(CallDTO source) {
        CallDTO call = new CallDTO(source.getCallId(), source.getCallerId(), source.getCalleeId(),
                source.getType(), source.getStatus(), source.getCreatedAt());
        call.setAnsweredAt(source.getAnsweredAt());
        call.setEndedAt(source.getEndedAt());
        call.setEndReason(source.getEndReason());
        call.setCallerName(source.getCallerName());
        call.setCalleeName(source.getCalleeName());
        call.setAudioPort(source.getAudioPort());
        call.setVideoPort(source.getVideoPort());
        return call;
    }
}
