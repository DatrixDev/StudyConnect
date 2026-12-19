package com.studyconnect.server.service.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiSourceDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.common.util.AiFormats;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.AiConversationStore;
import com.studyconnect.server.model.dao.AiConversationStore.Completion;
import com.studyconnect.server.model.dao.AiConversationStore.Conversation;
import com.studyconnect.server.model.dao.AiConversationStore.Message;
import com.studyconnect.server.model.dao.AiConversationStore.NewMessage;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.PermissionDeniedException;

import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Hội thoại Nexora AI có lịch sử lưu ở Server.
 *
 * <p>Gửi câu hỏi: kiểm tra quyền với tài liệu đính kèm, quota ngày và số yêu cầu đang chờ; lưu câu hỏi và một câu
 * trả lời PENDING; đưa yêu cầu vào {@link AiGateway}. Khi n8n trả lời, câu trả lời được lưu và đẩy về mọi
 * Client của người dùng qua sự kiện AI_JOB_UPDATED. Nguồn trích dẫn được kiểm tra lại quyền và lấy tên từ database.
 *
 * <p>Không có dữ liệu bí mật nào được gửi tới n8n: chỉ câu hỏi, lịch sử hội thoại của chính người hỏi và một grant
 * ngắn hạn chỉ dùng được cho đúng yêu cầu đó.
 */
public final class AiChatService {
    public static final int MAX_MESSAGES_RETURNED = 200;
    public static final int MAX_ANSWER_CHARS = 60_000;
    static final int MAX_SOURCES = 8;
    static final int HISTORY_ITEM_CHARS = 2_000;
    static final int AUTO_TITLE_LENGTH = 60;
    static final String RESTART_MESSAGE = "Server khởi động lại khi đang trả lời. Hãy bấm Tạo lại.";

    /** Nhận sự kiện để gửi tới mọi kết nối của người dùng. */
    @FunctionalInterface
    public interface EventSink {
        void publish(long userId, AiJobEventDTO event);
    }

    private final AiSettings settings;
    private final AiConversationStore conversations;
    private final AiJobStore jobs;
    private final AiGateway gateway;
    private final AiHealthMonitor health;
    private final AiAccess access;
    private final AiRequestGrants grants;
    private final Clock clock;
    private final AtomicBoolean recovered = new AtomicBoolean();
    /** Thời điểm dịch vụ được tạo (lúc Server khởi động): chỉ yêu cầu tạo trước đó mới là yêu cầu dang dở. */
    private final long bootMillis;
    private volatile EventSink events = (userId, event) -> { };

    public AiChatService(AiSettings settings, AiConversationStore conversations, AiJobStore jobs, AiGateway gateway,
                         AiHealthMonitor health, AiAccess access, AiRequestGrants grants, Clock clock) {
        this.settings = settings;
        this.conversations = conversations;
        this.jobs = jobs;
        this.gateway = gateway;
        this.health = health;
        this.access = access;
        this.grants = grants;
        this.clock = clock;
        this.bootMillis = clock.millis();
    }

    public void setEventSink(EventSink sink) {
        this.events = sink == null ? (userId, event) -> { } : sink;
    }

    public AiGateway gateway() {
        return gateway;
    }

    public AiHealthMonitor health() {
        return health;
    }

    public AiJobStore jobs() {
        return jobs;
    }

    public AiSettings settings() {
        return settings;
    }

    /** Một lần sau khi khởi động: yêu cầu còn dở từ lần chạy trước không còn luồng xử lý. */
    public void recover() throws SQLException {
        if (!recovered.compareAndSet(false, true)) return;
        try {
            int failedJobs = jobs.failInterrupted("Server khởi động lại khi yêu cầu đang xử lý", bootMillis);
            int failedMessages = conversations.failPending(RESTART_MESSAGE, bootMillis);
            if (failedJobs > 0 || failedMessages > 0) {
                System.out.println("[NEXORA] Đã đánh dấu " + failedJobs + " yêu cầu và " + failedMessages
                        + " câu trả lời dang dở là thất bại sau khi khởi động lại");
            }
        } catch (SQLException exception) {
            recovered.set(false);
            throw exception;
        }
    }

    // ------------------------------------------------------------------ trạng thái

    /** Đã cấu hình workflow v3 (NEXORA_CHAT_URL). Chưa cấu hình thì Client tiếp tục dùng luồng cũ AI_RAG_QUERY. */
    public boolean configured() {
        return settings.chatConfigured();
    }

    public AiStatusDTO status(long userId) throws SQLException {
        recover();
        AiStatusDTO status = new AiStatusDTO();
        AiHealthMonitor.Capabilities capabilities = capabilities();
        if (!settings.chatConfigured()) {
            status.setState(AiStatusDTO.NOT_CONFIGURED);
            status.setMessage("Nexora AI chưa được cấu hình trên Server.");
        } else if (gateway.breaker(AiGateway.Target.CHAT).state() == CircuitBreaker.State.OPEN) {
            long seconds = Math.max(1, (gateway.breaker(AiGateway.Target.CHAT).retryAfterMillis() + 999) / 1000);
            status.setState(AiStatusDTO.UNAVAILABLE);
            status.setMessage("Nexora AI tạm ngưng sau nhiều lỗi kết nối. Thử lại sau " + seconds + " giây.");
        } else if (health != null && health.n8nDown()) {
            status.setState(AiStatusDTO.UNAVAILABLE);
            status.setMessage("Server không kết nối được tới Nexora AI. Vui lòng thử lại sau.");
        } else {
            status.setState(AiStatusDTO.READY);
            status.setMessage("Nexora AI sẵn sàng");
        }
        status.setVisionAvailable(visionUsable(capabilities));
        status.setOcrAvailable(capabilities.ocr());
        status.setLegacyOfficeAvailable(capabilities.legacyOffice());
        status.setMaxMessageLength(AiCommandDTO.MAX_MESSAGE_LENGTH);
        status.setMaxAttachmentMb(settings.maxAttachmentMb());
        status.setDailyLimit(settings.dailyRequestsPerUser());
        status.setUsedToday(jobs.usageOn(userId, today()));
        status.setMaxPendingPerUser(settings.maxPendingPerUser());
        status.setExtensions(supportedExtensions(capabilities));
        return status;
    }

    private AiHealthMonitor.Capabilities capabilities() {
        return health == null ? AiHealthMonitor.Capabilities.unknown(settings.chatModel()) : health.capabilities();
    }

    private Boolean visionUsable(AiHealthMonitor.Capabilities capabilities) {
        if (!settings.visionEnabled()) return false;
        return capabilities.vision();
    }

    private List<String> supportedExtensions(AiHealthMonitor.Capabilities capabilities) {
        List<String> result = new ArrayList<>();
        boolean imagesReadable = !Boolean.FALSE.equals(capabilities.ocr()) || Boolean.TRUE.equals(visionUsable(capabilities));
        for (String extension : AiFormats.extensions()) {
            AiFormats.Format format = AiFormats.forExtension(extension).orElseThrow();
            if (format.image() && !imagesReadable) continue;
            if (AiFormats.GROUP_LEGACY_OFFICE.equals(format.group()) && Boolean.FALSE.equals(capabilities.legacyOffice())) {
                continue;
            }
            result.add(extension);
        }
        return result;
    }

    // ------------------------------------------------------------------ hội thoại

    public List<AiConversationDTO> list(long userId, AiCommandDTO command) throws SQLException {
        recover();
        int limit = command == null || command.getLimit() <= 0 ? 50 : Math.min(command.getLimit(), AiCommandDTO.MAX_PAGE_SIZE);
        int offset = command == null ? 0 : Math.max(0, command.getOffset());
        String query = command == null ? null : command.getQuery();
        if (query != null && query.length() > 100) query = query.substring(0, 100);
        List<AiConversationDTO> result = new ArrayList<>();
        for (Conversation conversation : conversations.list(userId, query, offset, limit)) {
            result.add(toDto(conversation, null));
        }
        return result;
    }

    public AiConversationDTO get(long userId, long conversationId) throws SQLException {
        recover();
        Conversation conversation = requireOwned(userId, conversationId);
        List<AiMessageDTO> messages = new ArrayList<>();
        for (Message message : conversations.messages(conversationId, MAX_MESSAGES_RETURNED)) {
            messages.add(toDto(message));
        }
        return toDto(conversation, messages);
    }

    public AiConversationDTO rename(long userId, long conversationId, String title) throws SQLException {
        String clean = title == null ? "" : title.replaceAll("\\s+", " ").strip();
        if (clean.isEmpty()) throw new IllegalArgumentException("Tên cuộc hội thoại không được để trống");
        if (clean.length() > AiCommandDTO.MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Tên cuộc hội thoại tối đa " + AiCommandDTO.MAX_TITLE_LENGTH + " ký tự");
        }
        requireOwned(userId, conversationId);
        if (!conversations.rename(conversationId, userId, clean)) {
            throw new NoSuchElementException("Không tìm thấy cuộc hội thoại");
        }
        return toDto(requireOwned(userId, conversationId), null);
    }

    public void delete(long userId, long conversationId) throws SQLException {
        requireOwned(userId, conversationId);
        for (AiJobStore.Job job : jobs.activeForConversation(conversationId)) {
            gateway.cancel(job.correlationId());
        }
        if (!conversations.delete(conversationId, userId)) {
            throw new NoSuchElementException("Không tìm thấy cuộc hội thoại");
        }
    }

    private Conversation requireOwned(long userId, long conversationId) throws SQLException {
        if (conversationId <= 0) throw new IllegalArgumentException("Mã cuộc hội thoại không hợp lệ");
        return conversations.find(conversationId)
                .filter(conversation -> conversation.userId() == userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy cuộc hội thoại"));
    }

    // ------------------------------------------------------------------ gửi câu hỏi

    public AiJobEventDTO send(long userId, AiCommandDTO command) throws SQLException {
        recover();
        if (command == null) throw new IllegalArgumentException("Thiếu nội dung câu hỏi");
        String text = command.getMessage() == null ? "" : command.getMessage().strip();
        String mode = command.getMode() == null || command.getMode().isBlank()
                ? AiCommandDTO.MODE_AUTO : command.getMode().trim().toUpperCase(Locale.ROOT);
        if (!AiCommandDTO.isMode(mode)) throw new IllegalArgumentException("Chế độ trả lời không hợp lệ");

        Conversation conversation = command.getConversationId() == null
                ? null : requireOwned(userId, command.getConversationId());
        AiAccess.Source attachment = null;
        if (command.getAttachmentId() != null) {
            String type = command.getSourceType() == null || command.getSourceType().isBlank()
                    ? AiCommandDTO.SOURCE_POST_ATTACHMENT : command.getSourceType().trim().toLowerCase(Locale.ROOT);
            if (!AiCommandDTO.isSourceType(type)) throw new IllegalArgumentException("Loại tài liệu không hợp lệ");
            if (command.getAttachmentId() <= 0) throw new IllegalArgumentException("Mã tài liệu không hợp lệ");
            attachment = access.find(userId, type, command.getAttachmentId())
                    .orElseThrow(() -> new PermissionDeniedException("Bạn không có quyền dùng tài liệu này với Nexora AI"));
            requireReadable(attachment);
        }
        if (text.isEmpty()) {
            if (attachment == null) throw new IllegalArgumentException("Câu hỏi không được để trống");
            text = defaultPrompt(attachment);
        }
        if (text.length() > AiCommandDTO.MAX_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("Câu hỏi tối đa " + AiCommandDTO.MAX_MESSAGE_LENGTH + " ký tự");
        }
        requireAvailable(userId);

        AiAccess.Source context = attachment;
        if (conversation == null) {
            conversation = conversations.create(userId, autoTitle(text, attachment),
                    attachment == null ? null : attachment.type(), attachment == null ? null : attachment.id(),
                    attachment == null ? null : attachment.name());
        } else if (attachment != null) {
            conversations.setContext(conversation.id(), attachment.type(), attachment.id(), attachment.name());
        } else {
            context = conversationContext(userId, conversation);
        }

        List<Message> previous = conversations.messages(conversation.id(), settings.historyMessages());
        Message question = conversations.addMessage(new NewMessage(conversation.id(), AiMessageDTO.ROLE_USER, text,
                AiMessageDTO.COMPLETED, attachment == null ? null : attachment.type(),
                attachment == null ? null : attachment.id(), attachment == null ? null : attachment.name()));
        Message answer = conversations.addMessage(new NewMessage(conversation.id(), AiMessageDTO.ROLE_ASSISTANT, "",
                AiMessageDTO.PENDING, null, null, null));
        AiJobEventDTO event = dispatch(userId, conversation.id(), answer.id(), text, mode, context, previous, false);
        event.setUserMessage(toDto(conversations.findMessage(question.id()).orElse(question)));
        return event;
    }

    /** Tạo lại câu trả lời mới nhất của cuộc hội thoại từ đúng câu hỏi trước nó. */
    public AiJobEventDTO retry(long userId, long messageId) throws SQLException {
        recover();
        Message message = conversations.findMessage(messageId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy câu trả lời"));
        Conversation conversation = requireOwned(userId, message.conversationId());
        if (!AiMessageDTO.ROLE_ASSISTANT.equals(message.role())) {
            throw new IllegalArgumentException("Chỉ tạo lại được câu trả lời của Nexora AI");
        }
        if (AiMessageDTO.PENDING.equals(message.status())) throw new IllegalStateException("Câu trả lời đang được tạo");
        List<Message> recent = conversations.messages(conversation.id(), settings.historyMessages() + 2);
        if (recent.isEmpty() || recent.get(recent.size() - 1).id() != messageId) {
            throw new IllegalArgumentException("Chỉ tạo lại được câu trả lời mới nhất");
        }
        if (recent.size() < 2 || !AiMessageDTO.ROLE_USER.equals(recent.get(recent.size() - 2).role())) {
            throw new IllegalStateException("Không tìm thấy câu hỏi của câu trả lời này");
        }
        Message question = recent.get(recent.size() - 2);
        AiAccess.Source context;
        if (question.attachmentType() != null && question.attachmentId() != null) {
            context = access.find(userId, question.attachmentType(), question.attachmentId())
                    .orElseThrow(() -> new PermissionDeniedException(
                            "Tài liệu của câu hỏi này không còn truy cập được"));
        } else {
            context = conversationContext(userId, conversation);
        }
        requireAvailable(userId);
        List<Message> previous = new ArrayList<>(recent.subList(0, recent.size() - 2));
        return dispatch(userId, conversation.id(), messageId, question.content(), AiCommandDTO.MODE_AUTO, context,
                previous, true);
    }

    public AiJobEventDTO cancel(long userId, long jobId) throws SQLException {
        AiJobStore.Job job = jobs.find(jobId)
                .filter(found -> found.userId() != null && found.userId() == userId
                        && AiJobStore.KIND_CHAT.equals(found.kind()))
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu"));
        if (job.finished()) throw new IllegalStateException("Yêu cầu đã kết thúc");
        if (!gateway.cancel(job.correlationId())) {
            // Không còn trong bộ nhớ (ví dụ Server vừa khởi động lại): đóng bản ghi trực tiếp.
            jobs.finish(jobId, AiJobEventDTO.CANCELLED, job.attempts(), AiException.Code.CANCELLED.name(), "Đã hủy", null);
            if (job.messageId() != null) {
                conversations.complete(job.messageId(), new Completion(AiMessageDTO.CANCELLED, "", null, null, null,
                        "Đã hủy", null));
            }
        }
        AiJobEventDTO event = new AiJobEventDTO();
        event.setJobId(jobId);
        AiJobStore.Job current = jobs.find(jobId).orElse(job);
        event.setStatus(current.status());
        if (job.messageId() != null) conversations.findMessage(job.messageId()).map(this::toDto).ifPresent(event::setMessage);
        if (job.conversationId() != null) {
            conversations.find(job.conversationId()).map(found -> toDto(found, null)).ifPresent(event::setConversation);
        }
        return event;
    }

    private AiAccess.Source conversationContext(long userId, Conversation conversation) throws SQLException {
        if (conversation.contextType() == null || conversation.contextId() == null) return null;
        return access.find(userId, conversation.contextType(), conversation.contextId())
                .orElseThrow(() -> new PermissionDeniedException("Tài liệu của cuộc hội thoại này không còn truy cập "
                        + "được. Hãy bắt đầu cuộc hội thoại mới."));
    }

    private void requireAvailable(long userId) throws SQLException {
        if (!settings.chatConfigured()) throw new IllegalStateException("Nexora AI chưa được cấu hình trên Server.");
        CircuitBreaker breaker = gateway.breaker(AiGateway.Target.CHAT);
        if (breaker.state() == CircuitBreaker.State.OPEN) {
            long seconds = Math.max(1, (breaker.retryAfterMillis() + 999) / 1000);
            throw new IllegalStateException("Nexora AI tạm ngưng sau nhiều lỗi kết nối. Thử lại sau " + seconds + " giây.");
        }
        if (!gateway.canAccept(userId)) {
            throw new IllegalStateException("Bạn đang có " + settings.maxPendingPerUser()
                    + " yêu cầu Nexora AI chưa xong. Vui lòng đợi hoặc hủy bớt.");
        }
        if (jobs.usageOn(userId, today()) >= settings.dailyRequestsPerUser()) {
            throw new IllegalStateException("Bạn đã dùng hết " + settings.dailyRequestsPerUser()
                    + " lượt hỏi Nexora AI hôm nay. Hạn mức được đặt lại vào 0 giờ.");
        }
    }

    /** Chặn sớm tệp mà máy chủ AI chắc chắn không đọc được (dựa trên khả năng đo được, không đoán). */
    private void requireReadable(AiAccess.Source source) {
        if (!AiCommandDTO.SOURCE_AI_ATTACHMENT.equals(source.type())) return;
        Optional<AiFormats.Format> format = AiFormats.forFileName(source.name());
        if (format.isEmpty()) throw new IllegalArgumentException("Nexora AI chưa hỗ trợ định dạng của tệp này");
        AiHealthMonitor.Capabilities capabilities = capabilities();
        if (format.get().image() && Boolean.FALSE.equals(capabilities.ocr())
                && !Boolean.TRUE.equals(visionUsable(capabilities))) {
            throw new IllegalStateException("Máy chủ AI hiện chưa đọc được ảnh (OCR chưa được cài).");
        }
        if (AiFormats.GROUP_LEGACY_OFFICE.equals(format.get().group())
                && Boolean.FALSE.equals(capabilities.legacyOffice())) {
            throw new IllegalStateException("Máy chủ AI chưa hỗ trợ tệp Office cũ (DOC/XLS/PPT). Hãy lưu sang DOCX/XLSX/PPTX.");
        }
    }

    private AiJobEventDTO dispatch(long userId, long conversationId, long answerId, String question, String mode,
                                   AiAccess.Source context, List<Message> previous, boolean regenerate)
            throws SQLException {
        String correlationId = UUID.randomUUID().toString();
        long jobId = jobs.create(new AiJobStore.NewJob(correlationId, userId, AiJobStore.KIND_CHAT, conversationId,
                answerId, context == null ? null : context.type(), context == null ? null : context.id()));
        if (regenerate) {
            if (!conversations.reset(answerId, jobId)) {
                jobs.finish(jobId, AiJobEventDTO.CANCELLED, 0, "DUPLICATE", "Câu trả lời đang được tạo lại", null);
                throw new IllegalStateException("Câu trả lời đang được tạo lại");
            }
        } else {
            conversations.setMessageJob(answerId, jobId);
        }
        LocalDate day = today();
        jobs.recordRequest(userId, day, AiJobStore.KIND_CHAT);

        AiRequestGrants.Scope scope = context == null ? AiRequestGrants.Scope.open() : switch (context.type()) {
            case AiCommandDTO.SOURCE_AI_ATTACHMENT ->
                    new AiRequestGrants.Scope(null, context.id(), null, AiRequestGrants.PURPOSE_QUERY);
            case AiCommandDTO.SOURCE_DOCUMENT ->
                    new AiRequestGrants.Scope(null, null, context.id(), AiRequestGrants.PURPOSE_QUERY);
            default -> new AiRequestGrants.Scope(context.id(), null, null, AiRequestGrants.PURPOSE_QUERY);
        };
        AiRequestGrants.Grant grant = grants.issue(userId, scope, settings.chatBudget().toMillis());
        JsonObject payload = payload(correlationId, grant.token(), question, mode, context, previous);
        ChatJob job = new ChatJob(userId, jobId, conversationId, answerId, day, grant.token(), payload);
        try {
            gateway.submit(AiGateway.Lane.INTERACTIVE, userId, correlationId, job);
        } catch (AiException busy) {
            job.finished(new AiGateway.Outcome(AiGateway.Status.FAILED, busy, 0, 0));
            return event(jobId, AiJobEventDTO.FAILED, conversationId, answerId);
        }
        return event(jobId, AiJobEventDTO.QUEUED, conversationId, answerId);
    }

    JsonObject payload(String correlationId, String grantToken, String question, String mode,
                       AiAccess.Source context, List<Message> previous) {
        JsonObject payload = new JsonObject();
        payload.addProperty("version", 3);
        payload.addProperty("correlationId", correlationId);
        payload.addProperty("grantToken", grantToken);
        payload.addProperty("mode", mode);
        payload.addProperty("question", question);
        payload.addProperty("language", "vi");
        if (!settings.chatModel().isBlank()) payload.addProperty("model", settings.chatModel());
        payload.add("history", history(previous));
        boolean image = false;
        if (context != null) {
            JsonObject source = new JsonObject();
            source.addProperty("type", context.type());
            source.addProperty("id", context.id());
            source.addProperty("name", context.name());
            source.addProperty("mimeType", context.mimeType());
            image = (context.mimeType() != null && context.mimeType().toLowerCase(Locale.ROOT).startsWith("image/"))
                    || AiFormats.isImage(context.name());
            source.addProperty("image", image);
            payload.add("source", source);
        }
        payload.addProperty("vision", image && Boolean.TRUE.equals(visionUsable(capabilities())));
        return payload;
    }

    /** Lịch sử gần nhất (chỉ tin đã hoàn tất), giới hạn theo số tin và tổng số ký tự, giữ thứ tự cũ → mới. */
    JsonArray history(List<Message> previous) {
        List<JsonObject> picked = new ArrayList<>();
        int budget = settings.historyChars();
        for (int index = previous.size() - 1; index >= 0 && budget > 0; index--) {
            Message message = previous.get(index);
            if (!AiMessageDTO.COMPLETED.equals(message.status()) || message.content() == null
                    || message.content().isBlank()) {
                continue;
            }
            String content = message.content().strip();
            if (content.length() > HISTORY_ITEM_CHARS) content = content.substring(0, HISTORY_ITEM_CHARS) + "…";
            if (content.length() > budget) break;
            budget -= content.length();
            JsonObject item = new JsonObject();
            item.addProperty("role", AiMessageDTO.ROLE_USER.equals(message.role()) ? "user" : "assistant");
            item.addProperty("content", content);
            picked.add(0, item);
        }
        JsonArray array = new JsonArray();
        picked.forEach(array::add);
        return array;
    }

    /** Một yêu cầu trả lời đang nằm trong AiGateway. */
    private final class ChatJob implements AiGateway.Job {
        private final long userId;
        private final long jobId;
        private final long conversationId;
        private final long answerId;
        private final LocalDate day;
        private final String grantToken;
        private final JsonObject payload;
        private volatile Answer answer;

        ChatJob(long userId, long jobId, long conversationId, long answerId, LocalDate day, String grantToken,
                JsonObject payload) {
            this.userId = userId;
            this.jobId = jobId;
            this.conversationId = conversationId;
            this.answerId = answerId;
            this.day = day;
            this.grantToken = grantToken;
            this.payload = payload;
        }

        @Override
        public void started() {
            try {
                jobs.markRunning(jobId);
                publish(userId, event(jobId, AiJobEventDTO.RUNNING, conversationId, answerId));
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không ghi được trạng thái RUNNING của yêu cầu #" + jobId + ": "
                        + exception.getMessage());
            }
        }

        @Override
        public void run(AiGateway.Call call) throws AiException {
            JsonObject response = call.post(AiGateway.Target.CHAT, settings.chatUrl(), payload, settings.chatTimeout());
            answer = parseAnswer(userId, response);
        }

        @Override
        public void finished(AiGateway.Outcome outcome) {
            grants.revoke(grantToken);
            Completion completion;
            String usage;
            String errorCode = outcome.error() == null ? null : outcome.error().code().name();
            switch (outcome.status()) {
                case COMPLETED -> {
                    Answer result = answer;
                    completion = new Completion(AiMessageDTO.COMPLETED, result.text(), result.analysis(), result.model(),
                            JsonUtils.toJson(result.sources()), null, outcome.latencyMs());
                    usage = AiJobStore.OUTCOME_SUCCEEDED;
                }
                case CANCELLED -> {
                    completion = new Completion(AiMessageDTO.CANCELLED, "", null, null, null, "Đã hủy", outcome.latencyMs());
                    usage = AiJobStore.OUTCOME_CANCELLED;
                }
                default -> {
                    String message = outcome.error() == null ? "Nexora AI gặp lỗi" : outcome.error().userMessage();
                    completion = new Completion(AiMessageDTO.FAILED, "", null, null, null, message, outcome.latencyMs());
                    usage = AiJobStore.OUTCOME_FAILED;
                    if (outcome.error() != null) {
                        System.err.println("[NEXORA] Yêu cầu #" + jobId + " lỗi " + errorCode + ": "
                                + outcome.error().getMessage());
                    }
                }
            }
            try {
                conversations.complete(answerId, completion);
                jobs.finish(jobId, outcome.status().name(), outcome.attempts(), errorCode,
                        outcome.error() == null ? null : outcome.error().getMessage(), outcome.latencyMs());
                jobs.recordOutcome(userId, day, AiJobStore.KIND_CHAT, usage, outcome.latencyMs());
                publish(userId, event(jobId, outcome.status().name(), conversationId, answerId));
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không lưu được kết quả yêu cầu #" + jobId + ": " + exception.getMessage());
            }
        }
    }

    record Answer(String text, String analysis, String model, List<AiSourceDTO> sources) {
    }

    /** Đọc và kiểm tra phản hồi của workflow; nguồn trích dẫn được kiểm tra quyền lại và đặt tên từ database. */
    Answer parseAnswer(long userId, JsonObject response) throws AiException {
        try {
            if (response.has("success") && !response.get("success").getAsBoolean()) {
                throw new AiException(AiException.Code.REJECTED, HttpAiTransport.workflowMessage(response));
            }
            JsonElement answerElement = response.get("answer");
            if (answerElement == null || !answerElement.isJsonPrimitive() || answerElement.getAsString().isBlank()) {
                throw new AiException(AiException.Code.BAD_RESPONSE, "Workflow không trả về câu trả lời");
            }
            String text = answerElement.getAsString().strip();
            if (text.length() > MAX_ANSWER_CHARS) text = text.substring(0, MAX_ANSWER_CHARS) + "\n\n…(đã rút gọn)";
            String analysis = stringOrNull(response, "analysis");
            if (analysis != null) analysis = analysis.toUpperCase(Locale.ROOT);
            if (analysis == null || !Set.of(AiMessageDTO.ANALYSIS_CHAT, AiMessageDTO.ANALYSIS_RAG, AiMessageDTO.ANALYSIS_OCR,
                    AiMessageDTO.ANALYSIS_VISION, AiMessageDTO.ANALYSIS_FILE).contains(analysis)) {
                analysis = AiMessageDTO.ANALYSIS_CHAT;
            }
            String model = stringOrNull(response, "model");
            if (model != null && model.length() > 120) model = model.substring(0, 120);
            List<AiSourceDTO> sources = verifiedSources(userId, response.get("sources"));
            if (AiMessageDTO.ANALYSIS_RAG.equals(analysis) && sources.isEmpty() && response.has("sources")
                    && response.get("sources").isJsonArray() && !response.get("sources").getAsJsonArray().isEmpty()) {
                // Mọi nguồn đều bị loại khi kiểm tra quyền: không trả câu trả lời dựa trên nguồn không được phép.
                throw new AiException(AiException.Code.REJECTED,
                        "Câu trả lời dựa trên tài liệu bạn không có quyền xem nên đã bị chặn.");
            }
            return new Answer(text, analysis, model, sources);
        } catch (AiException exception) {
            throw exception;
        } catch (SQLException exception) {
            throw new AiException(AiException.Code.BAD_RESPONSE, "Không kiểm tra được nguồn trích dẫn", exception);
        } catch (RuntimeException exception) {
            throw new AiException(AiException.Code.BAD_RESPONSE, "Phản hồi workflow không hợp lệ", exception);
        }
    }

    private List<AiSourceDTO> verifiedSources(long userId, JsonElement element) throws SQLException {
        List<AiSourceDTO> result = new ArrayList<>();
        if (element == null || !element.isJsonArray()) return result;
        Set<String> seen = new HashSet<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (result.size() >= MAX_SOURCES) break;
            if (!item.isJsonObject()) continue;
            JsonObject source = item.getAsJsonObject();
            String type = stringOrNull(source, "sourceType");
            if (type == null || !AiCommandDTO.isSourceType(type) || !source.has("id")) continue;
            long id;
            try {
                id = source.get("id").getAsLong();
            } catch (RuntimeException invalid) {
                continue;
            }
            Integer page = null;
            if (source.has("page") && source.get("page").isJsonPrimitive()) {
                try {
                    int value = source.get("page").getAsInt();
                    if (value > 0 && value < 100_000) page = value;
                } catch (RuntimeException ignored) {
                    // Trang không hợp lệ thì bỏ qua số trang, vẫn giữ nguồn.
                }
            }
            if (!seen.add(type + ":" + id + ":" + page)) continue;
            Optional<AiAccess.Source> allowed = access.find(userId, type, id);
            if (allowed.isEmpty()) continue;
            Double score = null;
            if (source.has("score") && source.get("score").isJsonPrimitive()) {
                try {
                    double value = source.get("score").getAsDouble();
                    if (Double.isFinite(value)) score = Math.round(value * 1000) / 1000.0;
                } catch (RuntimeException ignored) {
                    // Điểm không bắt buộc.
                }
            }
            result.add(new AiSourceDTO(type, id, allowed.get().name(), page, score));
        }
        return result;
    }

    private static String stringOrNull(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return null;
        String value = element.getAsString().strip();
        return value.isEmpty() ? null : value;
    }

    // ------------------------------------------------------------------ chuyển đổi

    private AiJobEventDTO event(long jobId, String status, long conversationId, long answerId) {
        AiJobEventDTO event = new AiJobEventDTO();
        event.setJobId(jobId);
        event.setStatus(status);
        try {
            conversations.find(conversationId).map(found -> toDto(found, null)).ifPresent(event::setConversation);
            conversations.findMessage(answerId).map(this::toDto).ifPresent(event::setMessage);
        } catch (SQLException exception) {
            System.err.println("[NEXORA] Không đọc được tin nhắn #" + answerId + ": " + exception.getMessage());
        }
        return event;
    }

    private void publish(long userId, AiJobEventDTO event) {
        try {
            events.publish(userId, event);
        } catch (RuntimeException exception) {
            System.err.println("[NEXORA] Không gửi được sự kiện AI cho #" + userId + ": " + exception.getMessage());
        }
    }

    AiConversationDTO toDto(Conversation conversation, List<AiMessageDTO> messages) {
        AiConversationDTO dto = new AiConversationDTO();
        dto.setId(conversation.id());
        dto.setTitle(conversation.title());
        dto.setMessageCount(conversation.messageCount());
        dto.setLastPreview(conversation.lastPreview());
        dto.setContextType(conversation.contextType());
        dto.setContextId(conversation.contextId());
        dto.setContextName(conversation.contextName());
        dto.setCreatedAt(conversation.createdAt());
        dto.setUpdatedAt(conversation.updatedAt());
        dto.setMessages(messages);
        return dto;
    }

    AiMessageDTO toDto(Message message) {
        AiMessageDTO dto = new AiMessageDTO();
        dto.setId(message.id());
        dto.setConversationId(message.conversationId());
        dto.setRole(message.role());
        dto.setContent(message.content());
        dto.setStatus(message.status());
        dto.setJobId(message.jobId());
        dto.setAnalysis(message.analysis());
        dto.setModel(message.model());
        dto.setAttachmentName(message.attachmentName());
        dto.setErrorMessage(message.errorMessage());
        dto.setCreatedAt(message.createdAt());
        dto.setCompletedAt(message.completedAt());
        dto.setLatencyMs(message.latencyMs());
        if (message.sourcesJson() != null && !message.sourcesJson().isBlank()) {
            try {
                AiSourceDTO[] sources = JsonUtils.fromJson(message.sourcesJson(), AiSourceDTO[].class);
                if (sources != null) dto.setSources(new ArrayList<>(Arrays.asList(sources)));
            } catch (RuntimeException exception) {
                dto.setSources(new ArrayList<>());
            }
        }
        return dto;
    }

    static String autoTitle(String text, AiAccess.Source attachment) {
        String single = text.replaceAll("\\s+", " ").strip();
        if (attachment != null && single.equals(defaultPrompt(attachment)) && attachment.name() != null) {
            single = attachment.name();
        }
        if (single.length() > AUTO_TITLE_LENGTH) single = single.substring(0, AUTO_TITLE_LENGTH - 1).strip() + "…";
        return single.isEmpty() ? "Cuộc hội thoại mới" : single;
    }

    static String defaultPrompt(AiAccess.Source attachment) {
        return AiFormats.isImage(attachment.name())
                ? "Hãy đọc và giải thích nội dung của hình ảnh đính kèm."
                : "Hãy tóm tắt ngắn gọn nội dung chính của tài liệu đính kèm.";
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
