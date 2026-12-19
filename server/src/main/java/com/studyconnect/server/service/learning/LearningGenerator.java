package com.studyconnect.server.service.learning;

import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.util.AiFormats;
import com.studyconnect.server.model.dao.AiConversationStore;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.model.dao.LearningStore.NewCard;
import com.studyconnect.server.model.dao.LearningStore.NewQuestion;
import com.studyconnect.server.model.dao.LearningStore.SummaryResult;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.service.ai.AiAccess;
import com.studyconnect.server.service.ai.AiException;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiHealthMonitor;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.CircuitBreaker;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tạo nội dung học tập bằng Nexora AI: tóm tắt tài liệu, đề trắc nghiệm, bộ thẻ ghi nhớ.
 *
 * <p>Mỗi yêu cầu: kiểm tra quyền với nguồn (qua {@link AiAccess}, hoặc quyền sở hữu cuộc hội thoại), quota ngày và
 * số yêu cầu đang chờ; tạo bản ghi PENDING; đưa vào làn {@link AiGateway.Lane#LEARNING}. Workflow n8n đọc tệp bằng một
 * grant ngắn hạn chỉ dùng được cho đúng nguồn đó. Kết quả được {@link LearningContentValidator} kiểm tra trước khi lưu
 * và đẩy về Client bằng sự kiện LEARNING_UPDATED.
 *
 * <p>Không gửi mật khẩu, token phiên hay dữ liệu của người khác tới n8n: chỉ chủ đề người dùng nhập, nội dung hội thoại
 * của chính họ và grant.
 */
public final class LearningGenerator {
    static final int MAX_TRANSCRIPT_CHARS = 12_000;
    static final int TRANSCRIPT_MESSAGES = 40;
    static final int DEFAULT_QUESTIONS = 10;
    static final int DEFAULT_CARDS = 15;
    static final String RESTART_MESSAGE = "Server khởi động lại khi đang xử lý. Hãy tạo lại.";

    public static final String TARGET_SUMMARY = "summary";
    public static final String TARGET_QUIZ = "quiz";
    public static final String TARGET_DECK = "flashcard_deck";

    /** Nhận sự kiện để gửi tới mọi kết nối của người dùng. */
    @FunctionalInterface
    public interface EventSink {
        void publish(long userId, LearningEventDTO event);
    }

    private enum Kind {
        SUMMARY(LearningCommandDTO.KIND_SUMMARY, AiJobStore.KIND_SUMMARY, TARGET_SUMMARY, "Tóm tắt tài liệu"),
        QUIZ(LearningCommandDTO.KIND_QUIZ, AiJobStore.KIND_QUIZ, TARGET_QUIZ, "Tạo đề trắc nghiệm"),
        FLASHCARD(LearningCommandDTO.KIND_FLASHCARD, AiJobStore.KIND_FLASHCARD, TARGET_DECK, "Tạo thẻ ghi nhớ");

        final String eventKind;
        final String jobKind;
        final String target;
        final String label;

        Kind(String eventKind, String jobKind, String target, String label) {
            this.eventKind = eventKind;
            this.jobKind = jobKind;
            this.target = target;
            this.label = label;
        }
    }

    /** Nguồn nội dung đã kiểm tra quyền: tệp (có grant) hoặc văn bản hội thoại của chính người dùng. */
    record ResolvedSource(String type, Long id, String name, String mimeType, String text) {
        boolean file() {
            return LearningCommandDTO.isFileSource(type);
        }
    }

    private final AiSettings ai;
    private final LearningSettings settings;
    private final LearningStore store;
    private final AiJobStore jobs;
    private final AiGateway gateway;
    private final AiAccess access;
    private final AiConversationStore conversations;
    private final AiRequestGrants grants;
    private final AiHealthMonitor health;
    private final Clock clock;
    private final long bootMillis;
    private final AtomicBoolean recovered = new AtomicBoolean();
    private volatile EventSink events = (userId, event) -> { };

    public LearningGenerator(AiSettings ai, LearningSettings settings, LearningStore store, AiJobStore jobs,
                             AiGateway gateway, AiAccess access, AiConversationStore conversations,
                             AiRequestGrants grants, AiHealthMonitor health, Clock clock) {
        this.ai = ai;
        this.settings = settings;
        this.store = store;
        this.jobs = jobs;
        this.gateway = gateway;
        this.access = access;
        this.conversations = conversations;
        this.grants = grants;
        this.health = health;
        this.clock = clock;
        this.bootMillis = clock.millis();
    }

    public void setEventSink(EventSink sink) {
        this.events = sink == null ? (userId, event) -> { } : sink;
    }

    public LearningSettings settings() {
        return settings;
    }

    public AiGateway gateway() {
        return gateway;
    }

    /** Một lần sau khi khởi động: bản ghi PENDING của lần chạy trước không còn luồng xử lý. */
    public void recover() throws SQLException {
        if (!recovered.compareAndSet(false, true)) return;
        try {
            int failed = store.failPending(RESTART_MESSAGE, bootMillis);
            if (failed > 0) System.out.println("[NEXORA] Đã đánh dấu " + failed + " yêu cầu học tập dang dở là thất bại");
        } catch (SQLException exception) {
            recovered.set(false);
            throw exception;
        }
    }

    // ------------------------------------------------------------------ khả dụng

    /** null nếu dùng được; nếu không, lý do cho người dùng. */
    public String unavailableReason(String kind) {
        String url = urlFor(kind);
        if (url.isEmpty()) return "Chức năng này chưa được cấu hình trên Server.";
        CircuitBreaker breaker = gateway.breaker(AiGateway.Target.LEARNING);
        if (breaker.state() == CircuitBreaker.State.OPEN) {
            long seconds = Math.max(1, (breaker.retryAfterMillis() + 999) / 1000);
            return "Nexora AI tạm ngưng sau nhiều lỗi kết nối. Thử lại sau " + seconds + " giây.";
        }
        if (health != null && health.n8nDown()) return "Server không kết nối được tới Nexora AI. Vui lòng thử lại sau.";
        return null;
    }

    private String urlFor(String kind) {
        return switch (kind) {
            case LearningCommandDTO.KIND_SUMMARY -> settings.summaryUrl();
            case LearningCommandDTO.KIND_QUIZ -> settings.quizUrl();
            case LearningCommandDTO.KIND_FLASHCARD -> settings.flashcardUrl();
            default -> "";
        };
    }

    private void requireAvailable(long userId, Kind kind) throws SQLException {
        String reason = unavailableReason(kind.eventKind);
        if (reason != null) throw new IllegalStateException(reason);
        if (!gateway.canAccept(userId)) {
            throw new IllegalStateException("Bạn đang có " + ai.maxPendingPerUser()
                    + " yêu cầu Nexora AI chưa xong. Vui lòng đợi hoặc hủy bớt.");
        }
        if (jobs.usageOn(userId, today()) >= ai.dailyRequestsPerUser()) {
            throw new IllegalStateException("Bạn đã dùng hết " + ai.dailyRequestsPerUser()
                    + " lượt Nexora AI hôm nay. Hạn mức được đặt lại vào 0 giờ.");
        }
    }

    // ------------------------------------------------------------------ tạo yêu cầu

    public LearningEventDTO summarize(long userId, LearningCommandDTO command) throws SQLException {
        recover();
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin tóm tắt");
        if (!LearningCommandDTO.isFileSource(command.getSourceType())) {
            throw new IllegalArgumentException("Hãy chọn tài liệu cần tóm tắt");
        }
        ResolvedSource source = resolve(userId, command.getSourceType(), command.getSourceId());
        String mode = upper(command.getMode(), LearningCommandDTO.SUMMARY_SHORT);
        if (!LearningCommandDTO.isSummaryMode(mode)) throw new IllegalArgumentException("Kiểu tóm tắt không hợp lệ");
        String language = language(command.getLanguage());
        requireAvailable(userId, Kind.SUMMARY);

        LearningStore.Summary summary = store.createSummary(userId, source.type(), source.id(), source.name(), mode,
                language);
        JsonObject payload = basePayload(Kind.SUMMARY, language);
        payload.addProperty("mode", mode);
        return dispatch(userId, Kind.SUMMARY, summary.id(), source, payload, settings.summaryUrl(),
                settings.summaryTimeout(), 0, null);
    }

    public LearningEventDTO generateQuiz(long userId, LearningCommandDTO command) throws SQLException {
        recover();
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin đề trắc nghiệm");
        ResolvedSource source = optionalSource(userId, command);
        String topic = optionalText(command.getTopic(), LearningCommandDTO.MAX_TOPIC_LENGTH, "Chủ đề");
        if (source == null && topic == null) throw new IllegalArgumentException("Hãy chọn tài liệu hoặc nhập chủ đề");
        String scope = optionalText(command.getScope(), LearningCommandDTO.MAX_SCOPE_LENGTH, "Phạm vi kiến thức");
        int count = count(command.getCount(), DEFAULT_QUESTIONS, LearningCommandDTO.MIN_QUESTIONS,
                LearningCommandDTO.MAX_QUESTIONS, "Số câu hỏi");
        String difficulty = upper(command.getDifficulty(), LearningCommandDTO.DIFFICULTY_MEDIUM);
        if (!LearningCommandDTO.isDifficulty(difficulty)) throw new IllegalArgumentException("Độ khó không hợp lệ");
        String language = language(command.getLanguage());
        Integer[] pages = pages(command, source);
        String title = title(command.getTitle(), "Trắc nghiệm: ", source, topic);
        requireAvailable(userId, Kind.QUIZ);

        LearningStore.Quiz quiz = store.createQuiz(new LearningStore.NewQuiz(userId, title,
                source == null ? null : source.type(), source == null ? null : source.id(),
                source == null ? null : source.name(), topic, scope, pages[0], pages[1], difficulty, language, count));
        JsonObject payload = basePayload(Kind.QUIZ, language);
        addCommon(payload, topic, scope, pages, count, difficulty);
        return dispatch(userId, Kind.QUIZ, quiz.id(), source, payload, settings.quizUrl(), settings.generateTimeout(),
                count, difficulty);
    }

    public LearningEventDTO generateFlashcards(long userId, LearningCommandDTO command) throws SQLException {
        recover();
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin bộ thẻ");
        ResolvedSource source = optionalSource(userId, command);
        String topic = optionalText(command.getTopic(), LearningCommandDTO.MAX_TOPIC_LENGTH, "Chủ đề");
        if (source == null && topic == null) {
            throw new IllegalArgumentException("Hãy chọn tài liệu, cuộc hội thoại hoặc nhập chủ đề/danh sách từ");
        }
        String scope = optionalText(command.getScope(), LearningCommandDTO.MAX_SCOPE_LENGTH, "Phạm vi kiến thức");
        int count = count(command.getCount(), DEFAULT_CARDS, LearningCommandDTO.MIN_CARDS, LearningCommandDTO.MAX_CARDS,
                "Số thẻ");
        String defaultKind = source == null ? LearningCommandDTO.CARDS_TOPIC
                : LearningCommandDTO.SOURCE_CONVERSATION.equals(source.type()) ? LearningCommandDTO.CARDS_CONVERSATION
                : LearningCommandDTO.CARDS_DOCUMENT;
        String cardKind = upper(command.getCardKind(), defaultKind);
        if (!LearningCommandDTO.isCardKind(cardKind)) throw new IllegalArgumentException("Loại thẻ không hợp lệ");
        if (LearningCommandDTO.CARDS_CONVERSATION.equals(cardKind)
                && (source == null || !LearningCommandDTO.SOURCE_CONVERSATION.equals(source.type()))) {
            throw new IllegalArgumentException("Hãy chọn cuộc hội thoại để tạo thẻ từ hội thoại");
        }
        String difficulty = upper(command.getDifficulty(), LearningCommandDTO.DIFFICULTY_MIXED);
        if (!LearningCommandDTO.isDifficulty(difficulty)) throw new IllegalArgumentException("Độ khó không hợp lệ");
        String language = language(command.getLanguage());
        Integer[] pages = pages(command, source);
        String title = title(command.getTitle(), "Thẻ ghi nhớ: ", source, topic);
        requireAvailable(userId, Kind.FLASHCARD);

        LearningStore.Deck deck = store.createDeck(new LearningStore.NewDeck(userId, title, cardKind,
                source == null ? null : source.type(), source == null ? null : source.id(),
                source == null ? null : source.name(), topic, language, LearningStore.PENDING));
        JsonObject payload = basePayload(Kind.FLASHCARD, language);
        addCommon(payload, topic, scope, pages, count, difficulty);
        payload.addProperty("cardKind", cardKind);
        return dispatch(userId, Kind.FLASHCARD, deck.id(), source, payload, settings.flashcardUrl(),
                settings.generateTimeout(), count, difficulty);
    }

    private ResolvedSource optionalSource(long userId, LearningCommandDTO command) throws SQLException {
        String type = command.getSourceType() == null || command.getSourceType().isBlank()
                ? null : command.getSourceType().trim().toLowerCase(Locale.ROOT);
        if (type == null) {
            if (command.getSourceId() != null) throw new IllegalArgumentException("Thiếu loại nguồn nội dung");
            return null;
        }
        return resolve(userId, type, command.getSourceId());
    }

    ResolvedSource resolve(long userId, String type, Long id) throws SQLException {
        if (id == null || id <= 0) throw new IllegalArgumentException("Mã nguồn nội dung không hợp lệ");
        if (LearningCommandDTO.SOURCE_CONVERSATION.equals(type)) {
            if (conversations == null) throw new IllegalStateException("Server chưa bật lịch sử Nexora AI");
            AiConversationStore.Conversation conversation = conversations.find(id)
                    .filter(found -> found.userId() == userId)
                    .orElseThrow(() -> new NoSuchElementException("Không tìm thấy cuộc hội thoại"));
            String transcript = transcript(conversations.messages(id, TRANSCRIPT_MESSAGES));
            if (transcript.isBlank()) throw new IllegalArgumentException("Cuộc hội thoại chưa có nội dung để tạo thẻ");
            return new ResolvedSource(type, id, conversation.title(), null, transcript);
        }
        if (!LearningCommandDTO.isFileSource(type)) throw new IllegalArgumentException("Loại nguồn nội dung không hợp lệ");
        AiAccess.Source source = access.find(userId, type, id)
                .orElseThrow(() -> new PermissionDeniedException("Bạn không có quyền dùng tài liệu này với Nexora AI"));
        requireReadable(source);
        return new ResolvedSource(type, id, source.name(), source.mimeType(), null);
    }

    /** Chặn sớm tệp mà máy chủ AI chắc chắn không đọc được (theo khả năng đo được, không đoán). */
    private void requireReadable(AiAccess.Source source) {
        if (!AiCommandDTO.SOURCE_AI_ATTACHMENT.equals(source.type())) return;
        Optional<AiFormats.Format> format = AiFormats.forFileName(source.name());
        if (format.isEmpty()) throw new IllegalArgumentException("Nexora AI chưa hỗ trợ định dạng của tệp này");
        AiHealthMonitor.Capabilities capabilities = health == null
                ? AiHealthMonitor.Capabilities.unknown(ai.chatModel()) : health.capabilities();
        if (format.get().image() && Boolean.FALSE.equals(capabilities.ocr())) {
            throw new IllegalStateException("Máy chủ AI hiện chưa đọc được chữ trong ảnh (OCR chưa được cài).");
        }
        if (AiFormats.GROUP_LEGACY_OFFICE.equals(format.get().group()) && Boolean.FALSE.equals(capabilities.legacyOffice())) {
            throw new IllegalStateException("Máy chủ AI chưa hỗ trợ tệp Office cũ (DOC/XLS/PPT). Hãy lưu sang DOCX/XLSX/PPTX.");
        }
    }

    /** Các tin đã hoàn tất của cuộc hội thoại, giữ phần mới nhất nếu quá dài. */
    static String transcript(List<AiConversationStore.Message> messages) {
        StringBuilder text = new StringBuilder();
        for (int index = messages.size() - 1; index >= 0; index--) {
            AiConversationStore.Message message = messages.get(index);
            if (!AiMessageDTO.COMPLETED.equals(message.status()) || message.content() == null
                    || message.content().isBlank()) {
                continue;
            }
            String block = (AiMessageDTO.ROLE_USER.equals(message.role()) ? "Người học: " : "Nexora: ")
                    + message.content().strip() + "\n\n";
            if (text.length() + block.length() > MAX_TRANSCRIPT_CHARS) {
                if (text.isEmpty()) text.insert(0, block.substring(block.length() - MAX_TRANSCRIPT_CHARS));
                break;
            }
            text.insert(0, block);
        }
        return text.toString().strip();
    }

    private JsonObject basePayload(Kind kind, String language) {
        JsonObject payload = new JsonObject();
        payload.addProperty("version", 3);
        payload.addProperty("kind", kind.eventKind.toLowerCase(Locale.ROOT));
        payload.addProperty("language", language);
        if (!ai.chatModel().isBlank()) payload.addProperty("model", ai.chatModel());
        return payload;
    }

    private static void addCommon(JsonObject payload, String topic, String scope, Integer[] pages, int count,
                                  String difficulty) {
        if (topic != null) payload.addProperty("topic", topic);
        if (scope != null) payload.addProperty("scope", scope);
        if (pages[0] != null) payload.addProperty("pageFrom", pages[0]);
        if (pages[1] != null) payload.addProperty("pageTo", pages[1]);
        payload.addProperty("count", count);
        payload.addProperty("difficulty", difficulty);
    }

    private LearningEventDTO dispatch(long userId, Kind kind, long recordId, ResolvedSource source, JsonObject payload,
                                      String url, Duration timeout, int requested, String difficulty)
            throws SQLException {
        String correlationId = UUID.randomUUID().toString();
        long jobId = jobs.create(new AiJobStore.NewJob(correlationId, userId, kind.jobKind, null, null, kind.target,
                recordId));
        switch (kind) {
            case SUMMARY -> store.setSummaryJob(recordId, jobId);
            case QUIZ -> store.setQuizJob(recordId, jobId);
            case FLASHCARD -> store.setDeckJob(recordId, jobId);
        }
        LocalDate day = today();
        jobs.recordRequest(userId, day, kind.jobKind);

        payload.addProperty("correlationId", correlationId);
        String grantToken = null;
        if (source != null && source.file()) {
            AiRequestGrants.Scope scope = switch (source.type()) {
                case LearningCommandDTO.SOURCE_AI_ATTACHMENT ->
                        new AiRequestGrants.Scope(null, source.id(), null, AiRequestGrants.PURPOSE_QUERY);
                case LearningCommandDTO.SOURCE_DOCUMENT ->
                        new AiRequestGrants.Scope(null, null, source.id(), AiRequestGrants.PURPOSE_QUERY);
                default -> new AiRequestGrants.Scope(source.id(), null, null, AiRequestGrants.PURPOSE_QUERY);
            };
            grantToken = grants.issue(userId, scope, settings.grantBudget(timeout, ai.maxRetries()).toMillis()).token();
            payload.addProperty("grantToken", grantToken);
            JsonObject file = new JsonObject();
            file.addProperty("type", source.type());
            file.addProperty("id", source.id());
            file.addProperty("name", source.name());
            file.addProperty("mimeType", source.mimeType());
            payload.add("source", file);
        } else if (source != null) {
            JsonObject text = new JsonObject();
            text.addProperty("type", source.type());
            text.addProperty("id", source.id());
            text.addProperty("name", source.name());
            payload.add("source", text);
            payload.addProperty("text", source.text());
        }
        GenerationJob job = new GenerationJob(userId, kind, recordId, jobId, day, grantToken, payload, url, timeout,
                requested, difficulty);
        try {
            gateway.submit(AiGateway.Lane.LEARNING, userId, correlationId, job);
        } catch (AiException busy) {
            job.finished(new AiGateway.Outcome(AiGateway.Status.FAILED, busy, 0, 0));
            return new LearningEventDTO(kind.eventKind, recordId, jobId, AiJobEventDTO.FAILED, busy.userMessage());
        }
        return new LearningEventDTO(kind.eventKind, recordId, jobId, AiJobEventDTO.QUEUED, null);
    }

    /** Một yêu cầu tạo nội dung đang nằm trong AiGateway. */
    private final class GenerationJob implements AiGateway.Job {
        private final long userId;
        private final Kind kind;
        private final long recordId;
        private final long jobId;
        private final LocalDate day;
        private final String grantToken;
        private final JsonObject payload;
        private final String url;
        private final Duration timeout;
        private final int requested;
        private final String difficulty;
        private volatile Object result;

        GenerationJob(long userId, Kind kind, long recordId, long jobId, LocalDate day, String grantToken,
                      JsonObject payload, String url, Duration timeout, int requested, String difficulty) {
            this.userId = userId;
            this.kind = kind;
            this.recordId = recordId;
            this.jobId = jobId;
            this.day = day;
            this.grantToken = grantToken;
            this.payload = payload;
            this.url = url;
            this.timeout = timeout;
            this.requested = requested;
            this.difficulty = difficulty;
        }

        @Override
        public void started() {
            try {
                jobs.markRunning(jobId);
                publish(userId, new LearningEventDTO(kind.eventKind, recordId, jobId, AiJobEventDTO.RUNNING, null));
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không ghi được trạng thái RUNNING của yêu cầu #" + jobId + ": "
                        + exception.getMessage());
            }
        }

        @Override
        public void run(AiGateway.Call call) throws AiException {
            JsonObject response = call.post(AiGateway.Target.LEARNING, url, payload, timeout);
            result = switch (kind) {
                case SUMMARY -> LearningContentValidator.summary(response);
                case QUIZ -> new Generated<>(LearningContentValidator.questions(response, requested, difficulty),
                        LearningContentValidator.model(response));
                case FLASHCARD -> new Generated<>(LearningContentValidator.cards(response, requested, difficulty),
                        LearningContentValidator.model(response));
            };
        }

        @Override
        @SuppressWarnings("unchecked")
        public void finished(AiGateway.Outcome outcome) {
            if (grantToken != null) grants.revoke(grantToken);
            String status = outcome.status().name();
            String errorCode = outcome.error() == null ? null : outcome.error().code().name();
            String message = switch (outcome.status()) {
                case COMPLETED -> null;
                case CANCELLED -> "Đã hủy";
                case FAILED -> outcome.error() == null ? kind.label + " thất bại" : outcome.error().userMessage();
            };
            try {
                if (outcome.status() == AiGateway.Status.COMPLETED) {
                    switch (kind) {
                        case SUMMARY -> store.completeSummary(recordId, LearningStore.READY, (SummaryResult) result, null);
                        case QUIZ -> {
                            Generated<NewQuestion> generated = (Generated<NewQuestion>) result;
                            store.completeQuiz(recordId, LearningStore.READY, generated.model(), null, generated.items());
                        }
                        case FLASHCARD -> {
                            Generated<NewCard> generated = (Generated<NewCard>) result;
                            store.completeDeck(recordId, LearningStore.READY, generated.model(), null, generated.items());
                        }
                    }
                } else {
                    String recordStatus = outcome.status() == AiGateway.Status.CANCELLED
                            ? LearningStore.CANCELLED : LearningStore.FAILED;
                    switch (kind) {
                        case SUMMARY -> store.completeSummary(recordId, recordStatus, null, message);
                        case QUIZ -> store.completeQuiz(recordId, recordStatus, null, message, List.of());
                        case FLASHCARD -> store.completeDeck(recordId, recordStatus, null, message, List.of());
                    }
                    if (outcome.status() == AiGateway.Status.FAILED && outcome.error() != null) {
                        System.err.println("[NEXORA] " + kind.label + " #" + recordId + " lỗi " + errorCode + ": "
                                + outcome.error().getMessage());
                    }
                }
                jobs.finish(jobId, status, outcome.attempts(), errorCode,
                        outcome.error() == null ? null : outcome.error().getMessage(), outcome.latencyMs());
                jobs.recordOutcome(userId, day, kind.jobKind, switch (outcome.status()) {
                    case COMPLETED -> AiJobStore.OUTCOME_SUCCEEDED;
                    case CANCELLED -> AiJobStore.OUTCOME_CANCELLED;
                    case FAILED -> AiJobStore.OUTCOME_FAILED;
                }, outcome.latencyMs());
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không lưu được kết quả " + kind.label + " #" + recordId + ": "
                        + exception.getMessage());
                message = "Không lưu được kết quả, vui lòng thử lại";
                status = AiJobEventDTO.FAILED;
            }
            publish(userId, new LearningEventDTO(kind.eventKind, recordId, jobId, status, message));
        }
    }

    private record Generated<T>(List<T> items, String model) {
    }

    // ------------------------------------------------------------------ hủy

    /** Hủy yêu cầu còn đang chờ/đang chạy của bản ghi (nếu có). Gọi trước khi xóa bản ghi. */
    public void cancelJob(Long jobId) throws SQLException {
        if (jobId == null) return;
        Optional<AiJobStore.Job> job = jobs.find(jobId);
        if (job.isEmpty() || job.get().finished()) return;
        if (!gateway.cancel(job.get().correlationId())) {
            jobs.finish(jobId, AiJobEventDTO.CANCELLED, job.get().attempts(), AiException.Code.CANCELLED.name(),
                    "Đã hủy", null);
        }
    }

    public LearningEventDTO cancel(long userId, String kind, long id) throws SQLException {
        String normalized = kind == null ? "" : kind.trim().toUpperCase(Locale.ROOT);
        Long jobId;
        String status;
        switch (normalized) {
            case LearningCommandDTO.KIND_SUMMARY -> {
                LearningStore.Summary summary = store.findSummary(id).filter(found -> found.userId() == userId)
                        .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bản tóm tắt"));
                jobId = summary.jobId();
                status = summary.status();
            }
            case LearningCommandDTO.KIND_QUIZ -> {
                LearningStore.Quiz quiz = store.findQuiz(id).filter(found -> found.userId() == userId)
                        .orElseThrow(() -> new NoSuchElementException("Không tìm thấy đề trắc nghiệm"));
                jobId = quiz.jobId();
                status = quiz.status();
            }
            case LearningCommandDTO.KIND_FLASHCARD -> {
                LearningStore.Deck deck = store.findDeck(id, clock.millis(), SpacedRepetition.MASTERED_INTERVAL_DAYS)
                        .filter(found -> found.userId() == userId)
                        .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bộ thẻ"));
                jobId = deck.jobId();
                status = deck.status();
            }
            default -> throw new IllegalArgumentException("Loại yêu cầu không hợp lệ");
        }
        if (!LearningStore.PENDING.equals(status)) throw new IllegalStateException("Yêu cầu đã kết thúc");
        Optional<AiJobStore.Job> job = jobId == null ? Optional.empty() : jobs.find(jobId);
        boolean inMemory = job.isPresent() && !job.get().finished() && gateway.cancel(job.get().correlationId());
        if (!inMemory) {
            // Không còn trong bộ nhớ (ví dụ Server vừa khởi động lại): đóng bản ghi trực tiếp.
            if (job.isPresent() && !job.get().finished()) {
                jobs.finish(jobId, AiJobEventDTO.CANCELLED, job.get().attempts(), AiException.Code.CANCELLED.name(),
                        "Đã hủy", null);
            }
            switch (normalized) {
                case LearningCommandDTO.KIND_SUMMARY -> store.completeSummary(id, LearningStore.CANCELLED, null, "Đã hủy");
                case LearningCommandDTO.KIND_QUIZ -> store.completeQuiz(id, LearningStore.CANCELLED, null, "Đã hủy", List.of());
                default -> store.completeDeck(id, LearningStore.CANCELLED, null, "Đã hủy", List.of());
            }
        }
        return new LearningEventDTO(normalized, id, jobId, AiJobEventDTO.CANCELLED, "Đã hủy");
    }

    // ------------------------------------------------------------------ tiện ích

    private void publish(long userId, LearningEventDTO event) {
        try {
            events.publish(userId, event);
        } catch (RuntimeException exception) {
            System.err.println("[NEXORA] Không gửi được sự kiện học tập cho #" + userId + ": " + exception.getMessage());
        }
    }

    private static String upper(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim().toUpperCase(Locale.ROOT);
    }

    static String language(String value) {
        String language = value == null || value.isBlank() ? "vi" : value.trim().toLowerCase(Locale.ROOT);
        if (!LearningCommandDTO.isLanguage(language)) throw new IllegalArgumentException("Ngôn ngữ không được hỗ trợ");
        return language;
    }

    static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String clean = LearningContentValidator.clean(value, Integer.MAX_VALUE, false);
        if (clean.isEmpty()) return null;
        if (clean.length() > max) throw new IllegalArgumentException(label + " tối đa " + max + " ký tự");
        return clean;
    }

    static int count(Integer value, int fallback, int min, int max, String label) {
        int count = value == null ? fallback : value;
        if (count < min || count > max) throw new IllegalArgumentException(label + " phải từ " + min + " đến " + max);
        return count;
    }

    private static Integer[] pages(LearningCommandDTO command, ResolvedSource source) {
        Integer from = command.getPageFrom();
        Integer to = command.getPageTo();
        if (from == null && to == null) return new Integer[]{null, null};
        if (source == null || !source.file()) throw new IllegalArgumentException("Chỉ chọn được trang khi dùng tài liệu");
        if ((from != null && from < 1) || (to != null && to < 1)) throw new IllegalArgumentException("Số trang không hợp lệ");
        if (from != null && to != null && from > to) throw new IllegalArgumentException("Trang bắt đầu lớn hơn trang kết thúc");
        return new Integer[]{from, to};
    }

    private static String title(String requested, String prefix, ResolvedSource source, String topic) {
        String clean = optionalText(requested, LearningCommandDTO.MAX_TITLE_LENGTH, "Tên");
        if (clean != null) return clean;
        String base = prefix + (source != null ? source.name() : topic);
        return base.length() > LearningCommandDTO.MAX_TITLE_LENGTH
                ? base.substring(0, LearningCommandDTO.MAX_TITLE_LENGTH - 1).strip() + "…" : base;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
