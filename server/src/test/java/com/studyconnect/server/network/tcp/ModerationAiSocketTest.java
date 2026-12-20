package com.studyconnect.server.network.tcp;

import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryInsightStore;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.model.dao.InsightStore;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Event;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.DefaultRoles;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.FakeAiTransport;
import com.studyconnect.server.service.insight.InsightService;
import com.studyconnect.server.service.insight.InsightSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nexora gợi ý kiểm duyệt qua giao thức TCP thật: quyền REPORT_HANDLE/REPORT_VIEW, sự kiện MODERATION_AI_UPDATED. */
class ModerationAiSocketTest {
    private static final long AN = 431, MOD = 432;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private final FakeAiTransport transport = new FakeAiTransport();
    private final InMemoryInsightStore store = new InMemoryInsightStore(System::currentTimeMillis);
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;
    private RequestRouter router;
    private AiGateway gateway;

    @BeforeEach
    void startServer() throws IOException {
        InMemoryUserDAO users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(MOD, "mod", "Kiểm duyệt");
        InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
        rbac.grant(AN, DefaultRoles.USER);
        rbac.grant(MOD, DefaultRoles.MODERATOR);

        long now = System.currentTimeMillis();
        store.reports.put(51L, new InsightStore.ReportContext(51, "COMMENT", 300, AN, MOD, "HARASSMENT",
                "Lời lẽ xúc phạm", "PENDING", now));
        store.contents.put("COMMENT|300", new InsightStore.ContentSnapshot(null, "Bạn thật là ...", null, null, null,
                null, null, false, "VISIBLE", now - 60_000, "Hỏi về đệ quy", false));
        store.stats.put("COMMENT|300", new InsightStore.ReportStats(1, 1, 1, Map.of("HARASSMENT", 1)));

        connections = new ClientConnectionManager();
        router = new RequestRouter(connections, new AudioRelayServer(0), new AuthService(users, sessions), users,
                new GroupChatService(new InMemoryGroupChatDAO(users), users, GroupChatService.DEFAULT_MAX_MEMBERS));
        router.usePermissionService(new PermissionService(rbac, users));
        gateway = new AiGateway(AiSettings.forTests("http://n8n.test/chat", ""), transport);
        router.useInsightService(new InsightService(InsightSettings.forTests("http://n8n.test/moderation", ""),
                "qwen-test", store, new InMemoryAiJobStore(), gateway, AuditService.logOnly(), Clock.systemDefaultZone()));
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
        gateway.shutdown();
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        for (long id : new long[]{AN, MOD}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, int protocol, boolean expectFeature) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(protocol, "test")), ProtocolHelloDTO.class);
        assertEquals(expectFeature, hello.hasFeature(ProtocolInfo.FEATURE_AI_MODERATION));
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        peer.drainEvents();
        return peer;
    }

    private static ModerationCommandDTO report(long id) {
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setReportId(id);
        return command;
    }

    private static JsonObject reply() {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("category", "HARASSMENT");
        json.addProperty("severity", "MEDIUM");
        json.addProperty("confidence", 70);
        json.addProperty("summary", "Bình luận có lời lẽ xúc phạm người khác.");
        json.addProperty("explanation", "Câu chữ nhắm vào cá nhân.");
        json.addProperty("suggestedAction", "HIDE");
        json.addProperty("model", "qwen-test");
        return json;
    }

    @Test
    void moderatorGetsSuggestionAndEventOnlyForThemselves() throws Exception {
        Peer mod = connect(MOD, ProtocolInfo.CURRENT, true);
        Peer an = connect(AN, ProtocolInfo.CURRENT, true);
        transport.then(body -> reply());
        AiReviewDTO started = JsonUtils.fromJson(mod.ok(ActionType.MODERATION_AI_ANALYZE, report(51)), AiReviewDTO.class);
        assertEquals(51, started.getReportId());

        AiReviewDTO done = null;
        for (int i = 0; i < 3 && done == null; i++) {
            Event event = mod.awaitEvent("MODERATION_AI_UPDATED");
            AiReviewDTO dto = JsonUtils.fromJson(event.data(), AiReviewDTO.class);
            if (AiReviewDTO.READY.equals(dto.getStatus())) done = dto;
        }
        assertTrue(done != null, "Không nhận được đề xuất READY");
        assertEquals("HIDE", done.getSuggestedAction());
        an.assertNoEvent("MODERATION_AI_UPDATED", 150);

        AiReviewDTO[] list = JsonUtils.fromJson(mod.ok(ActionType.MODERATION_AI_REVIEWS, report(51)), AiReviewDTO[].class);
        assertEquals(1, list.length);
        assertEquals("HARASSMENT", list[0].getCategory());
        assertEquals("PENDING", store.reports.get(51L).status(), "AI không tự xử lý báo cáo");
    }

    @Test
    void ordinaryUsersAreForbiddenAndBadInputRejected() throws Exception {
        Peer an = connect(AN, ProtocolInfo.CURRENT, true);
        assertEquals(StatusCode.FORBIDDEN, an.request(ActionType.MODERATION_AI_ANALYZE, report(51)).status());
        assertEquals(StatusCode.FORBIDDEN, an.request(ActionType.MODERATION_AI_REVIEWS, report(51)).status());
        Peer mod = connect(MOD, ProtocolInfo.CURRENT, true);
        assertEquals(StatusCode.BAD_REQUEST, mod.request(ActionType.MODERATION_AI_ANALYZE, report(0)).status());
        assertEquals(StatusCode.NOT_FOUND, mod.request(ActionType.MODERATION_AI_REVIEWS, report(999)).status());
        assertTrue(transport.bodies().isEmpty());
    }

    @Test
    void olderClientsAndMissingServiceAreHandled() throws Exception {
        Peer legacy = connect(MOD, ProtocolInfo.VERSION_RBAC - 1, false);
        assertEquals(StatusCode.BAD_REQUEST, legacy.request(ActionType.MODERATION_AI_REVIEWS, report(51)).status());
        router.useInsightService(null);
        Peer mod = connect(MOD, ProtocolInfo.CURRENT, false);
        assertEquals(StatusCode.CONFLICT, mod.request(ActionType.MODERATION_AI_ANALYZE, report(51)).status());
        assertFalse(transport.bodies().size() > 0);
    }
}
