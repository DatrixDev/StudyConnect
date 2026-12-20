package com.studyconnect.server.service.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.server.model.dao.AiConversationStore;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.InMemoryAiConversationStore;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.PermissionDeniedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiChatServiceTest {
    static final long AN = 1;
    static final long BINH = 2;
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T03:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
    static final LocalDate TODAY = LocalDate.of(2026, 12, 20);

    private final FakeAiTransport transport = new FakeAiTransport();
    private final InMemoryAiConversationStore conversations = new InMemoryAiConversationStore();
    private final InMemoryAiJobStore jobs = new InMemoryAiJobStore();
    private final List<long[]> eventUsers = new CopyOnWriteArrayList<>();
    private final List<AiJobEventDTO> events = new CopyOnWriteArrayList<>();
    /** "userId|type|id" -> (tên, mime) */
    private final Map<String, String[]> allowed = new HashMap<>();
    private AiGateway gateway;
    private AiChatService service;

    private final AiAccess access = (userId, type, id) -> {
        String[] value = allowed.get(userId + "|" + type + "|" + id);
        return value == null ? Optional.empty() : Optional.of(new AiAccess.Source(type, id, value[0], value[1]));
    };

    @BeforeEach
    void setUp() {
        allow(AN, AiCommandDTO.SOURCE_AI_ATTACHMENT, 11, "bai-tap.png", "image/png");
        allow(AN, AiCommandDTO.SOURCE_AI_ATTACHMENT, 12, "de-cuong.pdf", "application/pdf");
        allow(AN, AiCommandDTO.SOURCE_DOCUMENT, 21, "Giáo trình CTDL", "application/pdf");
        allow(BINH, AiCommandDTO.SOURCE_DOCUMENT, 21, "Giáo trình CTDL", "application/pdf");
        allow(BINH, AiCommandDTO.SOURCE_DOCUMENT, 22, "Ghi chú riêng của Bình", "application/pdf");
        service = service(AiSettings.forTests("http://n8n.test/chat", ""), null);
    }

    @AfterEach
    void tearDown() {
        if (gateway != null) gateway.shutdown();
    }

    private AiChatService service(AiSettings settings, AiHealthMonitor health) {
        if (gateway != null) gateway.shutdown();
        gateway = new AiGateway(settings, transport);
        AiChatService created = new AiChatService(settings, conversations, jobs, gateway, health, access,
                AiRequestGrants.getDefault(), CLOCK);
        created.setEventSink((userId, event) -> {
            eventUsers.add(new long[]{userId});
            events.add(event);
        });
        return created;
    }

    private void allow(long userId, String type, long id, String name, String mime) {
        allowed.put(userId + "|" + type + "|" + id, new String[]{name, mime});
    }

    private static AiCommandDTO ask(String text) {
        AiCommandDTO command = new AiCommandDTO();
        command.setMessage(text);
        return command;
    }

    private static AiCommandDTO ask(Long conversationId, String text) {
        AiCommandDTO command = ask(text);
        command.setConversationId(conversationId);
        return command;
    }

    private AiConversationStore.Message awaitFinished(long messageId) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            AiConversationStore.Message message = conversations.findMessage(messageId).orElseThrow();
            if (!AiMessageDTO.PENDING.equals(message.status())) {
                // finished() lưu tin nhắn trước rồi mới ghi job/usage/sự kiện: chờ thêm cho đủ.
                Thread.sleep(50);
                return conversations.findMessage(messageId).orElseThrow();
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Câu trả lời #" + messageId + " không kết thúc");
    }

    @Test
    void sendsQuestionStoresAnswerAndPushesEvents() throws Exception {
        transport.then(body -> FakeAiTransport.answer("Đệ quy là hàm tự gọi lại chính nó.", "CHAT"));
        AiJobEventDTO queued = service.send(AN, ask("  Giải thích đệ quy  "));
        assertEquals(AiJobEventDTO.QUEUED, queued.getStatus());
        assertEquals("Giải thích đệ quy", queued.getUserMessage().getContent());
        assertEquals("Giải thích đệ quy", queued.getConversation().getTitle(), "Tiêu đề tự lấy từ câu hỏi");
        assertTrue(queued.getMessage().isPending());

        AiConversationStore.Message answer = awaitFinished(queued.getMessage().getId());
        assertEquals(AiMessageDTO.COMPLETED, answer.status());
        assertEquals("Đệ quy là hàm tự gọi lại chính nó.", answer.content());
        assertEquals("CHAT", answer.analysis());
        assertEquals("qwen-test", answer.model());

        JsonObject payload = transport.bodies().get(0);
        assertEquals(3, payload.get("version").getAsInt());
        assertEquals("AUTO", payload.get("mode").getAsString());
        assertEquals("Giải thích đệ quy", payload.get("question").getAsString());
        assertEquals(0, payload.getAsJsonArray("history").size());
        assertFalse(payload.has("source"));
        assertFalse(payload.has("model"), "Chưa cấu hình model thì workflow dùng model mặc định của nó");
        assertFalse(payload.get("vision").getAsBoolean());
        String grant = payload.get("grantToken").getAsString();
        assertTrue(grant.startsWith("aig_"));
        assertTrue(AiRequestGrants.getDefault().find(grant).isEmpty(), "Grant bị thu hồi khi có câu trả lời");
        assertFalse(payload.toString().contains("sessionToken"), "Không gửi token đăng nhập ra n8n");

        List<String> statuses = events.stream().map(AiJobEventDTO::getStatus).toList();
        assertTrue(statuses.contains(AiJobEventDTO.RUNNING), statuses.toString());
        assertEquals(AiJobEventDTO.COMPLETED, statuses.get(statuses.size() - 1));
        assertTrue(eventUsers.stream().allMatch(user -> user[0] == AN), "Sự kiện chỉ gửi cho người hỏi");
        AiJobStore.Job job = jobs.find(queued.getJobId()).orElseThrow();
        assertEquals("COMPLETED", job.status());
        assertEquals(1, job.attempts());
        assertEquals(1, jobs.usageRow(AN, TODAY, AiJobStore.KIND_CHAT)[0]);
        assertEquals(1, jobs.usageRow(AN, TODAY, AiJobStore.KIND_CHAT)[1]);

        AiJobEventDTO second = service.send(AN, ask(queued.getConversation().getId(), "Cho ví dụ bằng Java"));
        awaitFinished(second.getMessage().getId());
        JsonArray history = transport.bodies().get(1).getAsJsonArray("history");
        assertEquals(2, history.size(), "Gửi kèm lượt hỏi đáp trước");
        assertEquals("user", history.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals("assistant", history.get(1).getAsJsonObject().get("role").getAsString());
        AiConversationDTO full = service.get(AN, queued.getConversation().getId());
        assertEquals(4, full.getMessages().size());
        assertEquals(4, full.getMessageCount());
    }

    @Test
    void ragSourcesAreRecheckedAndNamedByServer() throws Exception {
        transport.then(body -> {
            JsonObject json = FakeAiTransport.answer("Theo giáo trình [1], ngăn xếp là LIFO.", "RAG");
            JsonArray sources = new JsonArray();
            sources.add(source("document", 21, 3, 0.81234));
            sources.add(source("document", 22, 1, 0.9));
            sources.add(source("hacker", 5, 1, 0.9));
            sources.add(source("document", 21, 3, 0.5));
            json.add("sources", sources);
            return json;
        });
        AiJobEventDTO event = service.send(AN, ask("Ngăn xếp là gì?"));
        AiConversationStore.Message answer = awaitFinished(event.getMessage().getId());
        AiMessageDTO dto = service.get(AN, event.getConversation().getId()).getMessages().get(1);
        assertEquals(AiMessageDTO.COMPLETED, answer.status());
        assertEquals(1, dto.getSources().size(), "Bỏ nguồn không có quyền, sai loại và trùng");
        assertEquals("Giáo trình CTDL", dto.getSources().get(0).getTitle(), "Tên nguồn lấy từ Server");
        assertEquals(3, dto.getSources().get(0).getPage());
        assertEquals(0.812, dto.getSources().get(0).getScore());

        transport.then(body -> {
            JsonObject json = FakeAiTransport.answer("Ghi chú của Bình viết rằng...", "RAG");
            JsonArray sources = new JsonArray();
            sources.add(source("document", 22, 1, 0.9));
            json.add("sources", sources);
            return json;
        });
        AiJobEventDTO leaked = service.send(AN, ask("Bình ghi gì?"));
        AiConversationStore.Message blocked = awaitFinished(leaked.getMessage().getId());
        assertEquals(AiMessageDTO.FAILED, blocked.status(), "Câu trả lời chỉ dựa trên tài liệu không có quyền bị chặn");
        assertEquals("", blocked.content());
        assertTrue(blocked.errorMessage().contains("không có quyền"), blocked.errorMessage());
    }

    private static JsonObject source(String type, long id, int page, double score) {
        JsonObject json = new JsonObject();
        json.addProperty("sourceType", type);
        json.addProperty("id", id);
        json.addProperty("page", page);
        json.addProperty("score", score);
        return json;
    }

    @Test
    void attachmentsNeedPermissionAndBecomeConversationContext() throws Exception {
        AiCommandDTO stolen = ask("Đọc giúp tôi");
        stolen.setAttachmentId(11L);
        stolen.setSourceType(AiCommandDTO.SOURCE_AI_ATTACHMENT);
        assertThrows(PermissionDeniedException.class, () -> service.send(BINH, stolen),
                "Không dùng được tệp AI của người khác");
        assertEquals(0, conversations.conversationCount(), "Bị từ chối thì không tạo gì");

        AiCommandDTO withFile = ask("");
        withFile.setAttachmentId(12L);
        withFile.setSourceType(AiCommandDTO.SOURCE_AI_ATTACHMENT);
        AiJobEventDTO first = service.send(AN, withFile);
        assertEquals("de-cuong.pdf", first.getConversation().getTitle(), "Không có câu hỏi thì đặt tên theo tệp");
        assertEquals("de-cuong.pdf", first.getUserMessage().getAttachmentName());
        assertTrue(first.getUserMessage().getContent().contains("tóm tắt"), "Câu hỏi mặc định khi chỉ gửi tệp");
        awaitFinished(first.getMessage().getId());
        JsonObject source = transport.bodies().get(0).getAsJsonObject("source");
        assertEquals("ai_attachment", source.get("type").getAsString());
        assertEquals(12, source.get("id").getAsLong());
        assertFalse(source.get("image").getAsBoolean());

        AiJobEventDTO followUp = service.send(AN, ask(first.getConversation().getId(), "Chương 2 nói gì?"));
        awaitFinished(followUp.getMessage().getId());
        assertEquals(12, transport.bodies().get(1).getAsJsonObject("source").get("id").getAsLong(),
                "Câu hỏi tiếp theo vẫn dùng tệp của cuộc hội thoại");
        String grant = transport.bodies().get(1).get("grantToken").getAsString();
        assertTrue(grant.startsWith("aig_"));

        allowed.remove(AN + "|ai_attachment|12");
        assertThrows(PermissionDeniedException.class,
                () -> service.send(AN, ask(first.getConversation().getId(), "Còn gì nữa?")),
                "Mất quyền với tệp thì không hỏi tiếp được");

        AiCommandDTO document = ask("Tóm tắt chương 1");
        document.setAttachmentId(22L);
        document.setSourceType(AiCommandDTO.SOURCE_DOCUMENT);
        assertThrows(PermissionDeniedException.class, () -> service.send(AN, document),
                "Tài liệu riêng của người khác");
        document.setSourceType("../../etc");
        assertThrows(IllegalArgumentException.class, () -> service.send(AN, document));
    }

    @Test
    void conversationsArePrivateToTheirOwner() throws Exception {
        AiJobEventDTO event = service.send(AN, ask("Câu hỏi riêng của An"));
        awaitFinished(event.getMessage().getId());
        long id = event.getConversation().getId();

        assertThrows(NoSuchElementException.class, () -> service.get(BINH, id));
        assertThrows(NoSuchElementException.class, () -> service.rename(BINH, id, "Của tôi"));
        assertThrows(NoSuchElementException.class, () -> service.delete(BINH, id));
        assertThrows(NoSuchElementException.class, () -> service.send(BINH, ask(id, "Chen vào")));
        assertThrows(NoSuchElementException.class, () -> service.retry(BINH, event.getMessage().getId()));
        assertThrows(NoSuchElementException.class, () -> service.cancel(BINH, event.getJobId()));
        assertTrue(service.list(BINH, new AiCommandDTO()).isEmpty());

        assertThrows(IllegalArgumentException.class, () -> service.rename(AN, id, "   "));
        assertThrows(IllegalArgumentException.class, () -> service.rename(AN, id, "x".repeat(121)));
        assertEquals("Ôn tập cấu trúc dữ liệu", service.rename(AN, id, "  Ôn tập   cấu trúc dữ liệu ").getTitle());

        service.send(AN, ask("Một câu khác"));
        AiCommandDTO search = new AiCommandDTO();
        search.setQuery("cấu trúc");
        assertEquals(1, service.list(AN, search).size());
        assertEquals(2, service.list(AN, new AiCommandDTO()).size());

        service.delete(AN, id);
        assertThrows(NoSuchElementException.class, () -> service.get(AN, id));
        assertEquals(1, service.list(AN, new AiCommandDTO()).size());
    }

    @Test
    void validatesInputConfigurationAndDailyQuota() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> service.send(AN, ask("   ")));
        assertThrows(IllegalArgumentException.class, () -> service.send(AN, ask("a".repeat(4001))));
        AiCommandDTO mode = ask("Xin chào");
        mode.setMode("SHELL");
        assertThrows(IllegalArgumentException.class, () -> service.send(AN, mode));

        AiChatService unconfigured = service(AiSettings.forTests("", ""), null);
        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> unconfigured.send(AN, ask("Xin chào")));
        assertTrue(missing.getMessage().contains("chưa được cấu hình"));
        assertEquals(AiStatusDTO.NOT_CONFIGURED, unconfigured.status(AN).getState());

        AiSettings limited = new AiSettings("http://n8n.test/chat", "", "", "", "", "", "", "", true,
                Duration.ofSeconds(5), Duration.ofSeconds(5), 0, 5, Duration.ofSeconds(30), 2, 8, 5, 2, 10, 8000,
                Duration.ofSeconds(30), 25, "", "");
        AiChatService quota = service(limited, null);
        awaitFinished(quota.send(AN, ask("Một")).getMessage().getId());
        awaitFinished(quota.send(AN, ask("Hai")).getMessage().getId());
        IllegalStateException exhausted = assertThrows(IllegalStateException.class, () -> quota.send(AN, ask("Ba")));
        assertTrue(exhausted.getMessage().contains("2 lượt"), exhausted.getMessage());
        AiStatusDTO status = quota.status(AN);
        assertEquals(2, status.getUsedToday());
        assertEquals(2, status.getDailyLimit());
        assertTrue(status.getExtensions().contains("docx"));
        assertTrue(status.getExtensions().contains("png"), "Chưa biết khả năng OCR thì không chặn ảnh");
        awaitFinished(quota.send(BINH, ask("Người khác vẫn hỏi được")).getMessage().getId());
    }

    @Test
    void retryRegeneratesOnlyTheLatestAnswer() throws Exception {
        transport.then(body -> FakeAiTransport.answer("Trả lời 1", "CHAT"))
                .then(body -> FakeAiTransport.answer("Trả lời 2", "CHAT"))
                .then(body -> FakeAiTransport.answer("Trả lời 2 (bản mới)", "CHAT"));
        AiJobEventDTO first = service.send(AN, ask("Câu 1"));
        awaitFinished(first.getMessage().getId());
        long conversation = first.getConversation().getId();
        AiJobEventDTO second = service.send(AN, ask(conversation, "Câu 2"));
        awaitFinished(second.getMessage().getId());

        assertThrows(IllegalArgumentException.class, () -> service.retry(AN, first.getMessage().getId()),
                "Chỉ tạo lại câu trả lời mới nhất");
        assertThrows(IllegalArgumentException.class, () -> service.retry(AN, second.getUserMessage().getId()),
                "Không tạo lại câu hỏi");
        // Giữ câu trả lời mới lại để kiểm trạng thái chờ ngay sau khi tạo lại (transport giả trả lời tức thì).
        transport.hold();
        AiJobEventDTO retried = service.retry(AN, second.getMessage().getId());
        assertEquals(second.getMessage().getId(), retried.getMessage().getId(), "Thay nội dung của chính tin đó");
        assertTrue(retried.getMessage().isPending());
        assertTrue(retried.getJobId() != second.getJobId());
        transport.release();
        AiConversationStore.Message regenerated = awaitFinished(second.getMessage().getId());
        assertEquals("Trả lời 2 (bản mới)", regenerated.content());

        JsonObject payload = transport.bodies().get(2);
        assertEquals("Câu 2", payload.get("question").getAsString());
        JsonArray history = payload.getAsJsonArray("history");
        assertEquals(2, history.size(), "Lịch sử chỉ gồm lượt trước câu hỏi được tạo lại");
        assertEquals("Câu 1", history.get(0).getAsJsonObject().get("content").getAsString());
        assertEquals(4, service.get(AN, conversation).getMessages().size(), "Không thêm tin nhắn mới");
    }

    @Test
    void cancelStopsAPendingAnswer() throws Exception {
        transport.hold();
        AiJobEventDTO event = service.send(AN, ask("Viết bài luận 5000 chữ"));
        assertTrue(transport.awaitEntered(5000));
        AiJobEventDTO cancelled = service.cancel(AN, event.getJobId());
        assertNotNull(cancelled);
        AiConversationStore.Message message = awaitFinished(event.getMessage().getId());
        assertEquals(AiMessageDTO.CANCELLED, message.status());
        Thread.sleep(100);
        assertEquals("CANCELLED", jobs.find(event.getJobId()).orElseThrow().status());
        assertEquals(1, jobs.usageRow(AN, TODAY, AiJobStore.KIND_CHAT)[3], "Tính là lượt bị hủy");
        assertThrows(IllegalStateException.class, () -> service.cancel(AN, event.getJobId()), "Đã kết thúc");
        transport.release();
    }

    @Test
    void recoveryFailsWorkInterruptedByARestart() throws Exception {
        AiConversationStore.Conversation conversation = conversations.create(AN, "Dở dang", null, null, null);
        conversations.addMessage(new AiConversationStore.NewMessage(conversation.id(), AiMessageDTO.ROLE_USER,
                "Câu hỏi trước khi Server tắt", AiMessageDTO.COMPLETED, null, null, null));
        AiConversationStore.Message pending = conversations.addMessage(new AiConversationStore.NewMessage(
                conversation.id(), AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.PENDING, null, null, null));
        long job = jobs.create(new AiJobStore.NewJob("old-run", AN, AiJobStore.KIND_CHAT, conversation.id(),
                pending.id(), null, null));
        jobs.markRunning(job);

        service.status(AN);
        AiConversationStore.Message failed = conversations.findMessage(pending.id()).orElseThrow();
        assertEquals(AiMessageDTO.FAILED, failed.status());
        assertEquals(AiChatService.RESTART_MESSAGE, failed.errorMessage());
        assertEquals("INTERRUPTED", jobs.find(job).orElseThrow().errorCode());
        AiJobEventDTO retried = service.retry(AN, pending.id());
        assertEquals(AiJobEventDTO.QUEUED, retried.getStatus(), "Câu trả lời dở dang tạo lại được");
    }

    @Test
    void visionFlagFollowsMeasuredModelCapabilities() throws Exception {
        AiSettings settings = new AiSettings("http://n8n.test/chat", "", "", "http://ollama.test", "", "",
                "http://extractor.test", "qwen-vl", true, Duration.ofSeconds(5), Duration.ofSeconds(5), 0, 5,
                Duration.ofSeconds(30), 2, 8, 2, 200, 10, 8000, Duration.ofSeconds(30), 25, "", "");
        List<String> visionCapabilities = new ArrayList<>(List.of("completion", "vision"));
        boolean[] ocrInstalled = {true};
        AiHealthMonitor.Probe probe = new AiHealthMonitor.Probe() {
            @Override
            public AiHealthMonitor.ProbeResponse get(String url, Map<String, String> headers, Duration timeout) {
                if (url.endsWith("/capabilities")) {
                    return new AiHealthMonitor.ProbeResponse(200, "{\"ocr\":{\"available\":" + ocrInstalled[0]
                            + ",\"languages\":[\"vie\",\"eng\"]},\"libreoffice\":{\"available\":false}}");
                }
                return new AiHealthMonitor.ProbeResponse(200, "{\"version\":\"0.12.0\"}");
            }

            @Override
            public AiHealthMonitor.ProbeResponse post(String url, String json, Duration timeout) {
                return new AiHealthMonitor.ProbeResponse(200, "{\"capabilities\":"
                        + new com.google.gson.Gson().toJson(visionCapabilities) + "}");
            }
        };
        AiHealthMonitor health = new AiHealthMonitor(settings, probe, System::currentTimeMillis);
        health.checkNow();
        AiChatService vision = service(settings, health);
        AiStatusDTO status = vision.status(AN);
        assertEquals(Boolean.TRUE, status.getVisionAvailable());
        assertEquals(Boolean.TRUE, status.getOcrAvailable());
        assertFalse(status.getExtensions().contains("doc"), "Không có LibreOffice thì không nhận DOC");

        AiCommandDTO image = ask("Hình này vẽ gì?");
        image.setAttachmentId(11L);
        image.setSourceType(AiCommandDTO.SOURCE_AI_ATTACHMENT);
        awaitFinished(vision.send(AN, image).getMessage().getId());
        JsonObject payload = transport.bodies().get(transport.bodies().size() - 1);
        assertTrue(payload.get("vision").getAsBoolean());
        assertTrue(payload.getAsJsonObject("source").get("image").getAsBoolean());
        assertEquals("qwen-vl", payload.get("model").getAsString(), "Workflow dùng đúng model Server đã cấu hình");

        visionCapabilities.remove("vision");
        ocrInstalled[0] = false;
        health.checkNow();
        assertEquals(Boolean.FALSE, vision.status(AN).getVisionAvailable());
        assertFalse(vision.status(AN).getExtensions().contains("png"), "Không OCR, không Vision thì không nhận ảnh");
        IllegalStateException noReader = assertThrows(IllegalStateException.class, () -> vision.send(AN, image));
        assertTrue(noReader.getMessage().contains("OCR"));
    }

    @Test
    void workflowErrorsBecomeFailedAnswersWithClearMessages() throws Exception {
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", false);
            JsonObject error = new JsonObject();
            error.addProperty("code", "EXTRACT_FAILED");
            error.addProperty("message", "Không đọc được nội dung tệp PDF");
            json.add("error", error);
            return json;
        });
        AiJobEventDTO rejected = service.send(AN, ask("Đọc tệp"));
        AiConversationStore.Message failed = awaitFinished(rejected.getMessage().getId());
        assertEquals(AiMessageDTO.FAILED, failed.status());
        assertEquals("Không đọc được nội dung tệp PDF", failed.errorMessage());

        transport.then(body -> { throw new AiException(AiException.Code.TIMEOUT, "timeout"); })
                .then(body -> { throw new AiException(AiException.Code.TIMEOUT, "timeout"); });
        AiJobEventDTO slow = service.send(AN, ask(rejected.getConversation().getId(), "Câu hỏi khó"));
        AiConversationStore.Message timeout = awaitFinished(slow.getMessage().getId());
        assertTrue(timeout.errorMessage().contains("quá lâu"), timeout.errorMessage());
        assertEquals(2, jobs.find(slow.getJobId()).orElseThrow().attempts(), "Timeout được thử lại 1 lần");
        assertEquals("TIMEOUT", jobs.find(slow.getJobId()).orElseThrow().errorCode());

        transport.then(body -> new JsonObject());
        AiJobEventDTO empty = service.send(AN, ask(rejected.getConversation().getId(), "Thêm"));
        assertTrue(awaitFinished(empty.getMessage().getId()).errorMessage().contains("gặp lỗi"));
    }
}
