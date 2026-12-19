package com.studyconnect.server.network.tcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.dto.LearningStatusDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryAiConversationStore;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryLearningStore;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Event;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.tcp.TestPeers.Reply;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.DefaultRoles;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import com.studyconnect.server.service.ai.AiAccess;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.FakeAiTransport;
import com.studyconnect.server.service.learning.LearningService;
import com.studyconnect.server.service.learning.LearningSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Học tập với Nexora AI qua giao thức TCP thật: quyền theo vai trò, chủ sở hữu, sự kiện LEARNING_UPDATED. */
class LearningSocketTest {
    private static final long AN = 411, BINH = 412, KHACH = 413;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private final FakeAiTransport transport = new FakeAiTransport();
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;
    private RequestRouter router;

    @BeforeEach
    void startServer() throws IOException {
        InMemoryUserDAO users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(KHACH, "khach", "Khách");
        InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
        rbac.grant(AN, DefaultRoles.USER);
        rbac.grant(BINH, DefaultRoles.USER);
        // Vai trò chỉ được học trên nội dung có sẵn, không được dùng AI để tạo đề/thẻ.
        Set<Permission> limited = EnumSet.copyOf(DefaultRoles.permissions(DefaultRoles.USER));
        limited.removeAll(Set.of(Permission.AI_GENERATE_QUIZ, Permission.AI_GENERATE_FLASHCARD, Permission.AI_CHAT,
                Permission.DOCUMENT_DOWNLOAD));
        rbac.putRole("HOC_VIEN_HAN_CHE", 15, limited);
        rbac.grant(KHACH, "HOC_VIEN_HAN_CHE");

        connections = new ClientConnectionManager();
        router = new RequestRouter(connections, new AudioRelayServer(0), new AuthService(users, sessions), users,
                new GroupChatService(new InMemoryGroupChatDAO(users), users, GroupChatService.DEFAULT_MAX_MEMBERS));
        router.usePermissionService(new PermissionService(rbac, users));
        AiSettings ai = AiSettings.forTests("http://n8n.test/chat", "");
        AiAccess access = (userId, type, id) -> Optional.empty();
        router.useLearningService(LearningService.create(ai,
                LearningSettings.forTests("http://n8n.test/summary", "http://n8n.test/quiz", "http://n8n.test/cards", ""),
                new InMemoryLearningStore(), new InMemoryAiJobStore(), new AiGateway(ai, transport), access,
                new InMemoryAiConversationStore(), AiRequestGrants.getDefault(), null, null, Clock.systemDefaultZone()));
        serverSocket = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
        Thread acceptor = new Thread(() -> {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    ClientHandler handler = new ClientHandler(socket, router, connections, message -> { }, null);
                    connections.register(handler);
                    Thread thread = new Thread(handler, "test-client-handler");
                    thread.setDaemon(true);
                    thread.start();
                } catch (IOException closed) {
                    return;
                }
            }
        }, "test-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopServer() throws IOException {
        transport.release();
        router.shutdownAi();
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        for (long id : new long[]{AN, BINH, KHACH}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, int protocol) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(protocol, "test")), ProtocolHelloDTO.class);
        assertEquals(protocol >= ProtocolInfo.VERSION_RBAC, hello.hasFeature(ProtocolInfo.FEATURE_AI_LEARNING),
                "Chỉ client v3 được báo có chức năng học tập");
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        peer.drainEvents();
        return peer;
    }

    private static LearningCommandDTO topic(String topic, int count) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setTopic(topic);
        command.setCount(count);
        return command;
    }

    private static LearningCommandDTO id(long id) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setId(id);
        return command;
    }

    private static JsonObject quizReply() {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        JsonArray questions = new JsonArray();
        String[][] data = {{"Stack theo nguyên tắc?", "LIFO", "FIFO"}, {"Queue theo nguyên tắc?", "LIFO", "FIFO"},
                {"Mảng truy cập theo chỉ số?", "O(1)", "O(n)"}};
        int[] correct = {0, 1, 0};
        for (int index = 0; index < data.length; index++) {
            JsonObject question = new JsonObject();
            question.addProperty("question", data[index][0]);
            JsonArray options = new JsonArray();
            options.add(data[index][1]);
            options.add(data[index][2]);
            question.add("options", options);
            question.addProperty("correctIndex", correct[index]);
            question.addProperty("explanation", "Giải thích " + index);
            questions.add(question);
        }
        json.add("questions", questions);
        return json;
    }

    private static LearningEventDTO awaitLearning(Peer peer, String status) throws Exception {
        for (int i = 0; i < 5; i++) {
            Event event = peer.awaitEvent("LEARNING_UPDATED");
            LearningEventDTO dto = JsonUtils.fromJson(event.data(), LearningEventDTO.class);
            if (status.equals(dto.getStatus())) return dto;
        }
        throw new AssertionError("Không nhận được sự kiện " + status);
    }

    @Test
    void generateTakeAndGradeAQuizOverTheWire() throws Exception {
        Peer an = connect(AN, ProtocolInfo.CURRENT);
        Peer binh = connect(BINH, ProtocolInfo.CURRENT);
        LearningStatusDTO status = JsonUtils.fromJson(an.ok(ActionType.LEARNING_STATUS, null), LearningStatusDTO.class);
        assertTrue(status.isQuizAvailable());

        transport.then(body -> quizReply());
        LearningEventDTO queued = JsonUtils.fromJson(an.ok(ActionType.QUIZ_GENERATE, topic("Cấu trúc dữ liệu", 3)),
                LearningEventDTO.class);
        LearningEventDTO done = awaitLearning(an, AiJobEventDTO.COMPLETED);
        assertEquals(queued.getId(), done.getId());
        assertEquals(LearningCommandDTO.KIND_QUIZ, done.getKind());
        binh.assertNoEvent("LEARNING_UPDATED", 150);

        QuizDTO quiz = JsonUtils.fromJson(an.ok(ActionType.QUIZ_GET, id(queued.getId())), QuizDTO.class);
        assertEquals(3, quiz.getQuestions().size());
        assertNull(quiz.getQuestions().get(0).getCorrectIndex(), "Đáp án không đi qua mạng trước khi nộp");

        LearningCommandDTO start = id(quiz.getId());
        start.setQuizMode(LearningCommandDTO.QUIZ_EXAM);
        QuizAttemptDTO attempt = JsonUtils.fromJson(an.ok(ActionType.QUIZ_ATTEMPT_START, start), QuizAttemptDTO.class);
        LearningCommandDTO answer = id(attempt.getId());
        answer.setQuestionId(quiz.getQuestions().get(0).getId());
        answer.setSelectedIndex(0);
        an.ok(ActionType.QUIZ_ATTEMPT_ANSWER, answer);
        QuizAttemptDTO graded = JsonUtils.fromJson(an.ok(ActionType.QUIZ_ATTEMPT_SUBMIT, id(attempt.getId())),
                QuizAttemptDTO.class);
        assertEquals(1, graded.getScore());
        assertEquals(0, graded.getQuestions().get(0).getCorrectIndex());
        assertEquals(StatusCode.CONFLICT, an.request(ActionType.QUIZ_ATTEMPT_SUBMIT, id(attempt.getId())).status());

        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.QUIZ_GET, id(quiz.getId())).status(),
                "Không xem được đề của người khác");
        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.QUIZ_ATTEMPT_GET, id(attempt.getId())).status());
        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.QUIZ_GET, new LearningCommandDTO()).status());
        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.QUIZ_GENERATE, topic(" ", 3)).status());
    }

    @Test
    void rolesWithoutAiPermissionsCanStillStudyTheirOwnCards() throws Exception {
        Peer khach = connect(KHACH, ProtocolInfo.CURRENT);
        assertEquals(StatusCode.FORBIDDEN, khach.request(ActionType.QUIZ_GENERATE, topic("Đồ thị", 5)).status());
        assertEquals(StatusCode.FORBIDDEN, khach.request(ActionType.FLASHCARD_GENERATE, topic("Đồ thị", 5)).status());
        LearningCommandDTO summary = new LearningCommandDTO();
        summary.setSourceType(LearningCommandDTO.SOURCE_DOCUMENT);
        summary.setSourceId(1L);
        assertEquals(StatusCode.FORBIDDEN, khach.request(ActionType.SUMMARY_CREATE, summary).status());
        assertEquals(StatusCode.FORBIDDEN, khach.request(ActionType.RECOMMENDATION_LIST, null).status());
        assertTrue(transport.bodies().isEmpty());

        LearningCommandDTO create = new LearningCommandDTO();
        create.setTitle("Công thức hình học");
        create.setCardKind(LearningCommandDTO.CARDS_FORMULA);
        FlashcardDeckDTO deck = JsonUtils.fromJson(khach.ok(ActionType.FLASHCARD_DECK_CREATE, create),
                FlashcardDeckDTO.class);
        LearningCommandDTO card = id(deck.getId());
        card.setFront("Diện tích hình tròn");
        card.setBack("S = πr²");
        FlashcardDTO saved = JsonUtils.fromJson(khach.ok(ActionType.FLASHCARD_CARD_SAVE, card), FlashcardDTO.class);
        LearningCommandDTO review = new LearningCommandDTO();
        review.setCardId(saved.getId());
        review.setResult(LearningCommandDTO.REVIEW_REMEMBERED);
        FlashcardDTO reviewed = JsonUtils.fromJson(khach.ok(ActionType.FLASHCARD_REVIEW, review), FlashcardDTO.class);
        assertEquals(1, reviewed.getIntervalDays());

        Peer an = connect(AN, ProtocolInfo.CURRENT);
        assertEquals(StatusCode.NOT_FOUND, an.request(ActionType.FLASHCARD_REVIEW, review).status());
        assertEquals(StatusCode.NOT_FOUND, an.request(ActionType.FLASHCARD_DECK_DELETE, id(deck.getId())).status());
    }

    @Test
    void olderClientsAreAskedToUpdate() throws Exception {
        Peer legacy = connect(AN, ProtocolInfo.VERSION_RBAC - 1);
        Reply reply = legacy.request(ActionType.LEARNING_STATUS, null);
        assertEquals(StatusCode.BAD_REQUEST, reply.status());
        assertTrue(reply.message().contains("cập nhật"), reply.message());
    }

    @Test
    void featureIsHiddenWithoutTheService() throws Exception {
        router.useLearningService(null);
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
        assertFalse(hello.hasFeature(ProtocolInfo.FEATURE_AI_LEARNING));
        peer.token = sessions.createSession(AN);
        peer.ok(ActionType.RESUME_SESSION, null);
        assertEquals(StatusCode.CONFLICT, peer.request(ActionType.QUIZ_LIST, null).status());
    }
}
