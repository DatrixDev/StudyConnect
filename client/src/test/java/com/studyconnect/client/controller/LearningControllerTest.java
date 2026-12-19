package com.studyconnect.client.controller;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.LearningClientService;
import com.studyconnect.client.view.learning.LearningPage;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiSummaryDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.LearningStatusDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class LearningControllerTest {
    /** Server giả: trả lời theo action, ghi lại thứ tự lệnh và nội dung gửi đi. */
    static final class FakeServer extends TCPClient {
        final List<ActionType> actions = new CopyOnWriteArrayList<>();
        final List<String> payloads = new CopyOnWriteArrayList<>();
        final Map<ActionType, Response<String>> replies = new ConcurrentHashMap<>();
        volatile boolean learning = true;

        FakeServer() {
            super("127.0.0.1", 1);
        }

        @Override
        public boolean supportsFeature(String feature) {
            return learning && ProtocolInfo.FEATURE_AI_LEARNING.equals(feature);
        }

        @Override
        public Response<String> sendRequest(Request<String> request) {
            actions.add(request.getAction());
            payloads.add(request.getData());
            Response<String> reply = replies.get(request.getAction());
            return reply != null ? reply : Response.success("1", "ok", "[]");
        }

        void reply(ActionType action, Object data) {
            replies.put(action, Response.success("1", "ok", JsonUtils.toJson(data)));
        }

        long count(ActionType action) {
            return actions.stream().filter(action::equals).count();
        }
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

    private static LearningStatusDTO status() {
        LearningStatusDTO status = new LearningStatusDTO();
        status.setSummaryAvailable(true);
        status.setQuizAvailable(true);
        status.setFlashcardAvailable(true);
        status.setDailyLimit(20);
        status.setUsedToday(1);
        return status;
    }

    private static LearningController controller(FakeServer server, LearningPage page) {
        return new LearningController(null, page,
                new LearningClientService(server, new FileTransferClient("127.0.0.1", 1), "token-for-test"),
                null, null, server);
    }

    @Test
    void stayOffWhenServerHasNoLearningFeature() {
        FakeServer server = new FakeServer();
        server.learning = false;
        LearningController controller = controller(server, new LearningPage());
        assertFalse(controller.start());
        controller.onPageShown();
        assertTrue(server.actions.isEmpty(), "Không gửi lệnh học tập tới Server cũ");
        controller.close();
    }

    @Test
    void openingThePageLoadsStatusAndCurrentTab() throws Exception {
        FakeServer server = new FakeServer();
        server.reply(ActionType.LEARNING_STATUS, status());
        LearningPage page = new LearningPage();
        LearningController controller = controller(server, page);
        assertTrue(controller.start());
        SwingUtilities.invokeAndWait(controller::onPageShown);
        await(() -> page.quotaText().contains("1/20"));
        assertTrue(server.actions.contains(ActionType.SUMMARY_LIST));
        controller.close();
    }

    @Test
    void generatingASummaryOpensTheNewRecord() throws Exception {
        FakeServer server = new FakeServer();
        server.reply(ActionType.LEARNING_STATUS, status());
        server.reply(ActionType.SUMMARY_CREATE, new LearningEventDTO(LearningCommandDTO.KIND_SUMMARY, 41, 7L,
                AiJobEventDTO.QUEUED, null));
        AiSummaryDTO summary = new AiSummaryDTO();
        summary.setId(41);
        summary.setStatus(AiSummaryDTO.PENDING);
        summary.setSource(new LearningSourceDTO(LearningCommandDTO.SOURCE_DOCUMENT, 5L, "Cấu trúc dữ liệu"));
        server.reply(ActionType.SUMMARY_LIST, List.of(summary));
        server.reply(ActionType.SUMMARY_GET, summary);
        LearningPage page = new LearningPage();
        LearningController controller = controller(server, page);
        controller.start();
        LearningCommandDTO command = new LearningCommandDTO();
        command.setSourceType(LearningCommandDTO.SOURCE_DOCUMENT);
        command.setSourceId(5L);
        command.setMode(LearningCommandDTO.SUMMARY_SHORT);
        SwingUtilities.invokeAndWait(() -> controller.generate(LearningCommandDTO.KIND_SUMMARY, command, null));
        await(() -> page.summaries().currentId() != null && page.summaries().currentId() == 41);
        assertTrue(page.noticeText().contains("đã nhận yêu cầu"), page.noticeText());
        String sent = server.payloads.get(server.actions.indexOf(ActionType.SUMMARY_CREATE));
        assertTrue(sent.contains("\"sourceId\":5") && sent.contains(LearningCommandDTO.SUMMARY_SHORT), sent);
        controller.close();
    }

    @Test
    void rejectedRequestShowsTheServerMessage() throws Exception {
        FakeServer server = new FakeServer();
        server.replies.put(ActionType.QUIZ_GENERATE,
                Response.error("1", StatusCode.FORBIDDEN, "Bạn đã dùng hết lượt Nexora hôm nay."));
        LearningPage page = new LearningPage();
        LearningController controller = controller(server, page);
        controller.start();
        LearningCommandDTO command = new LearningCommandDTO();
        command.setTopic("Đệ quy");
        command.setCount(10);
        SwingUtilities.invokeAndWait(() -> controller.generate(LearningCommandDTO.KIND_QUIZ, command, null));
        await(() -> page.noticeText().contains("hết lượt"));
        assertEquals(0, server.count(ActionType.QUIZ_LIST), "Không tải lại danh sách khi Server từ chối");
        controller.close();
    }

    @Test
    void finishedJobRefreshesTheOpenQuiz() throws Exception {
        FakeServer server = new FakeServer();
        QuizDTO quiz = new QuizDTO();
        quiz.setId(9);
        quiz.setTitle("Trắc nghiệm: Đệ quy");
        quiz.setStatus(AiSummaryDTO.PENDING);
        server.reply(ActionType.QUIZ_LIST, List.of(quiz));
        server.reply(ActionType.QUIZ_GET, quiz);
        LearningPage page = new LearningPage();
        LearningController controller = controller(server, page);
        controller.start();
        SwingUtilities.invokeAndWait(() -> controller.openQuiz(9));
        await(() -> page.quizzes().currentId() != null);
        long before = server.count(ActionType.QUIZ_GET);
        SwingUtilities.invokeAndWait(() -> controller.onEvent(new LearningEventDTO(LearningCommandDTO.KIND_QUIZ, 9, 3L,
                AiJobEventDTO.COMPLETED, null)));
        await(() -> server.count(ActionType.QUIZ_GET) > before && server.count(ActionType.QUIZ_LIST) > 0);
        assertTrue(page.noticeText().contains("đã tạo xong đề trắc nghiệm"), page.noticeText());
        assertTrue(server.actions.contains(ActionType.LEARNING_STATUS), "Cập nhật lại quota sau khi xong");
        controller.close();
    }

    @Test
    void semanticRecommendationEventReloadsOnlyTheVisibleTab() throws Exception {
        FakeServer server = new FakeServer();
        RecommendationDTO value = new RecommendationDTO();
        value.setItems(List.of());
        value.setSemanticState(RecommendationDTO.SEMANTIC_READY);
        server.reply(ActionType.RECOMMENDATION_LIST, value);
        LearningPage page = new LearningPage();
        LearningController controller = controller(server, page);
        controller.start();
        LearningEventDTO event = new LearningEventDTO(LearningCommandDTO.KIND_RECOMMENDATION, 0, 4L,
                AiJobEventDTO.COMPLETED, null);
        SwingUtilities.invokeAndWait(() -> controller.onEvent(event));
        Thread.sleep(150);
        assertEquals(0, server.count(ActionType.RECOMMENDATION_LIST), "Tab khác đang mở: không tải gợi ý");
        SwingUtilities.invokeAndWait(() -> page.selectTab(LearningPage.TAB_RECOMMEND));
        await(() -> server.count(ActionType.RECOMMENDATION_LIST) == 1);
        SwingUtilities.invokeAndWait(() -> controller.onEvent(event));
        await(() -> server.count(ActionType.RECOMMENDATION_LIST) == 2);
        controller.close();
    }

    @Test
    void closedControllerIgnoresLateEvents() throws Exception {
        FakeServer server = new FakeServer();
        LearningPage page = new LearningPage();
        LearningController controller = controller(server, page);
        controller.start();
        controller.close();
        SwingUtilities.invokeAndWait(() -> controller.onEvent(new LearningEventDTO(LearningCommandDTO.KIND_SUMMARY, 1,
                null, AiJobEventDTO.COMPLETED, null)));
        Thread.sleep(100);
        assertTrue(server.actions.isEmpty());
    }
}
