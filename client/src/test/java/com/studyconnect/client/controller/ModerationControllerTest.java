package com.studyconnect.client.controller;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.ModerationClientService;
import com.studyconnect.client.view.moderation.ModeratorCenterPanel;
import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Moderator Center gọi Nexora qua Server và nhận kết quả bằng sự kiện MODERATION_AI_UPDATED. */
class ModerationControllerTest {
    static final class FakeServer extends TCPClient {
        final List<ActionType> actions = new CopyOnWriteArrayList<>();
        final List<String> payloads = new CopyOnWriteArrayList<>();
        final Map<ActionType, Response<String>> replies = new ConcurrentHashMap<>();
        final Map<ServerEventType, Consumer<ServerEvent<String>>> listeners = new ConcurrentHashMap<>();
        volatile Set<String> features = Set.of(ProtocolInfo.FEATURE_MODERATION, ProtocolInfo.FEATURE_AI_MODERATION);

        FakeServer() {
            super("127.0.0.1", 1);
        }

        @Override
        public boolean supportsFeature(String feature) {
            return features.contains(feature);
        }

        @Override
        public void addServerEventListener(ServerEventType type, Consumer<ServerEvent<String>> listener) {
            listeners.put(type, listener);
        }

        @Override
        public void removeServerEventListener(ServerEventType type, Consumer<ServerEvent<String>> listener) {
            listeners.remove(type, listener);
        }

        @Override
        public Response<String> sendRequest(Request<String> request) {
            actions.add(request.getAction());
            payloads.add(request.getData());
            Response<String> reply = replies.get(request.getAction());
            return reply != null ? reply : Response.success("1", "ok", "[]");
        }

        void emit(ServerEventType type, Object data) {
            listeners.get(type).accept(new ServerEvent<>(type, JsonUtils.toJson(data)));
        }
    }

    @AfterEach
    void clear() {
        CurrentUser.clear();
    }

    private static void login(String... permissions) {
        AuthResponseDTO session = new AuthResponseDTO();
        session.setToken("token");
        session.setUser(new UserDTO(5, "mod", "Kiểm duyệt", "mod@example.invalid", null, true));
        session.setAccess(new AccessDTO(5, List.of("MODERATOR"), List.of(permissions)));
        CurrentUser.setSession(session);
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            final boolean[] done = new boolean[1];
            SwingUtilities.invokeAndWait(() -> done[0] = condition.getAsBoolean());
            if (done[0]) return;
            Thread.sleep(20);
        }
        fail("Hết thời gian chờ");
    }

    private static ReportDTO report() {
        ReportDTO report = new ReportDTO();
        report.setId(9);
        report.setTargetType("POST");
        report.setTargetId(100);
        report.setTargetOwnerId(12);
        report.setReason("SPAM");
        report.setStatus(ReportDTO.PENDING);
        return report;
    }

    private static AiReviewDTO review(String status) {
        AiReviewDTO review = new AiReviewDTO();
        review.setId(1);
        review.setReportId(9);
        review.setStatus(status);
        review.setCreatedAt(1000);
        if (AiReviewDTO.READY.equals(status)) {
            review.setCategory("SPAM");
            review.setSeverity("MEDIUM");
            review.setSuggestedAction("WARN");
            review.setSummary("Quảng cáo khóa học.");
        }
        return review;
    }

    @Test
    void analyzeSendsReportIdAndEventUpdatesTheCard() throws Exception {
        login("REPORT_VIEW", "REPORT_HANDLE");
        FakeServer server = new FakeServer();
        server.replies.put(ActionType.MODERATION_AI_ANALYZE,
                Response.success("1", "ok", JsonUtils.toJson(review(AiReviewDTO.PENDING))));
        ModeratorCenterPanel view = new ModeratorCenterPanel();
        ModerationController controller = new ModerationController(null, view, new ModerationClientService(server, () -> "token-for-test"),
                server, open -> { });
        assertTrue(server.listeners.containsKey(ServerEventType.MODERATION_AI_UPDATED));

        SwingUtilities.invokeAndWait(() -> view.selectReportForTest(report()));
        await(() -> server.actions.contains(ActionType.MODERATION_AI_REVIEWS));
        ModerationCommandDTO load = JsonUtils.fromJson(server.payloads.get(server.actions.indexOf(
                ActionType.MODERATION_AI_REVIEWS)), ModerationCommandDTO.class);
        assertEquals(9, load.getReportId());

        SwingUtilities.invokeAndWait(() -> controller.analyzeReport(report()));
        await(() -> server.actions.contains(ActionType.MODERATION_AI_ANALYZE));
        await(() -> view.aiCardText().contains("Nexora đang đọc"));

        server.emit(ServerEventType.MODERATION_AI_UPDATED, review(AiReviewDTO.READY));
        await(() -> view.aiCardText().contains("Quảng cáo khóa học."));
        for (ActionType handling : List.of(ActionType.MODERATION_REPORT_UPDATE, ActionType.MODERATION_SET_CONTENT_STATUS,
                ActionType.MODERATION_WARN_USER, ActionType.MODERATION_RESTRICT_USER)) {
            assertFalse(server.actions.contains(handling), "AI không tự xử lý: " + server.actions);
        }

        controller.close();
        assertFalse(server.listeners.containsKey(ServerEventType.MODERATION_AI_UPDATED), "Gỡ listener khi đóng");
    }

    @Test
    void serverErrorIsShownInTheCard() throws Exception {
        login("REPORT_VIEW", "REPORT_HANDLE");
        FakeServer server = new FakeServer();
        server.replies.put(ActionType.MODERATION_AI_REVIEWS,
                Response.error("1", StatusCode.CONFLICT, "Database chưa áp dụng migration V15"));
        ModeratorCenterPanel view = new ModeratorCenterPanel();
        ModerationController controller = new ModerationController(null, view, new ModerationClientService(server, () -> "token-for-test"),
                server, open -> { });
        SwingUtilities.invokeAndWait(() -> view.selectReportForTest(report()));
        await(() -> view.aiCardText().contains("V15"));
        controller.close();
    }

    @Test
    void oldServerNeverReceivesAiRequests() throws Exception {
        login("REPORT_VIEW", "REPORT_HANDLE");
        FakeServer server = new FakeServer();
        server.features = Set.of(ProtocolInfo.FEATURE_MODERATION);
        ModeratorCenterPanel view = new ModeratorCenterPanel();
        ModerationController controller = new ModerationController(null, view, new ModerationClientService(server, () -> "token-for-test"),
                server, open -> { });
        SwingUtilities.invokeAndWait(() -> view.selectReportForTest(report()));
        Thread.sleep(100);
        assertFalse(server.actions.contains(ActionType.MODERATION_AI_REVIEWS));
        controller.close();
    }
}
