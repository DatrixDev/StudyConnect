package com.studyconnect.server.network.tcp;

import com.google.gson.JsonParser;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.tcp.TestPeers.Reply;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import com.studyconnect.server.service.NexoraRagService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Nexora AI qua socket thật với backend giả: không lộ session token, không chặn kết nối, đúng loại tệp. */
class NexoraAiSocketTest {
    private static final long AN = 301, BINH = 302;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private final List<NexoraRagService.Query> queries = new CopyOnWriteArrayList<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private volatile boolean failNext;
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;
    private RequestRouter router;

    @BeforeEach
    void startServer() throws IOException {
        InMemoryUserDAO users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        connections = new ClientConnectionManager();
        router = new RequestRouter(connections, new AudioRelayServer(0), new AuthService(users, sessions), users,
                new GroupChatService(new InMemoryGroupChatDAO(users), users, GroupChatService.DEFAULT_MAX_MEMBERS));
        router.useAiBackend(new RequestRouter.AiBackend() {
            @Override
            public String ask(NexoraRagService.Query query) throws IOException {
                queries.add(query);
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) throw new IOException("test timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
                if (failNext) throw new IOException("n8n không phản hồi");
                return "Trả lời cho: " + query.question();
            }

            @Override
            public boolean ownsAiAttachment(long aiAttachmentId, long userId) {
                return aiAttachmentId == 10 && userId == AN;
            }

            @Override
            public boolean canAccessPostAttachment(long attachmentId, long userId) {
                return attachmentId == 1;
            }

            @Override
            public boolean isVisiblePostDocument(long attachmentId) {
                return attachmentId == 1;
            }
        });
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
        release.countDown();
        router.shutdownAi();
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        for (long id : new long[]{AN, BINH}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        peer.ok(ActionType.CLIENT_HELLO, new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test"));
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        return peer;
    }

    private static CompletableFuture<Reply> async(Peer peer, Map<String, Object> payload) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return peer.request(ActionType.AI_RAG_QUERY, payload);
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    private void awaitQueries(int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (queries.size() < count && System.currentTimeMillis() < deadline) Thread.sleep(10);
        assertEquals(count, queries.size());
    }

    @Test
    void aiAnswersInTheBackgroundWithAGrantInsteadOfTheSessionToken() throws Exception {
        Peer an = connect(AN);
        CompletableFuture<Reply> pending = async(an, Map.of("question", "Đạo hàm là gì?"));
        awaitQueries(1);

        Reply ping = an.request(ActionType.PING, null);
        assertEquals(StatusCode.SUCCESS, ping.status(), "Kết nối vẫn phục vụ request khác khi AI đang trả lời");
        assertFalse(pending.isDone());

        NexoraRagService.Query query = queries.get(0);
        assertTrue(query.grantToken().startsWith(AiRequestGrants.PREFIX));
        assertNotEquals(an.token, query.grantToken());
        assertEquals(AN, AiRequestGrants.getDefault().find(query.grantToken()).orElseThrow().userId());
        assertNull(query.attachmentId());
        assertNull(query.aiAttachmentId());

        release.countDown();
        Reply reply = pending.get(5, TimeUnit.SECONDS);
        assertEquals(StatusCode.SUCCESS, reply.status(), reply.message());
        assertEquals("Trả lời cho: Đạo hàm là gì?",
                JsonParser.parseString(reply.data()).getAsJsonObject().get("answer").getAsString());
        assertTrue(AiRequestGrants.getDefault().find(query.grantToken()).isEmpty(), "Grant bị thu hồi khi xong");
    }

    @Test
    void attachmentsAreRoutedByTypeAndOwnershipIsChecked() throws Exception {
        release.countDown();
        Peer an = connect(AN);
        Peer binh = connect(BINH);

        assertEquals(StatusCode.SUCCESS, an.request(ActionType.AI_RAG_QUERY,
                Map.of("question", "Tóm tắt", "attachmentId", 10, "sourceType", "ai_attachment")).status());
        assertEquals(10L, queries.get(0).aiAttachmentId());
        assertNull(queries.get(0).attachmentId(), "Mã tệp AI không bị gửi như mã tệp bài viết");

        assertEquals(StatusCode.SUCCESS, an.request(ActionType.AI_RAG_QUERY,
                Map.of("question", "Tóm tắt", "attachmentId", 1, "sourceType", "post_attachment")).status());
        assertEquals(1L, queries.get(1).attachmentId());
        assertNull(queries.get(1).aiAttachmentId());

        Reply foreign = binh.request(ActionType.AI_RAG_QUERY,
                Map.of("question", "Tóm tắt", "attachmentId", 10, "sourceType", "ai_attachment"));
        assertEquals(StatusCode.FORBIDDEN, foreign.status(), "Không dùng được tệp AI của người khác");
        Reply hidden = an.request(ActionType.AI_RAG_QUERY, Map.of("question", "Tóm tắt", "attachmentId", 2));
        assertEquals(StatusCode.FORBIDDEN, hidden.status());
        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.AI_RAG_QUERY,
                Map.of("question", "x", "attachmentId", 1, "sourceType", "other")).status());
        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.AI_RAG_QUERY,
                Map.of("question", "x".repeat(4001))).status());
        assertEquals(2, queries.size(), "Request bị từ chối không tới n8n");
    }

    @Test
    void limitsConcurrentQuestionsPerUserAndReportsBackendErrors() throws Exception {
        Peer an = connect(AN);
        CompletableFuture<Reply> first = async(an, Map.of("question", "1"));
        CompletableFuture<Reply> second = async(an, Map.of("question", "2"));
        awaitQueries(2);
        Reply third = an.request(ActionType.AI_RAG_QUERY, Map.of("question", "3"));
        assertEquals(StatusCode.CONFLICT, third.status(), third.message());

        failNext = true;
        release.countDown();
        assertEquals(StatusCode.SERVER_ERROR, first.get(5, TimeUnit.SECONDS).status());
        Reply failed = second.get(5, TimeUnit.SECONDS);
        assertEquals(StatusCode.SERVER_ERROR, failed.status());
        assertTrue(failed.message().contains("NEXORA"));
    }

    @Test
    void protocolV2ClientsStillGetAnswers() throws Exception {
        release.countDown();
        Peer legacy = new Peer(serverSocket.getLocalPort());
        peers.add(legacy);
        assertEquals(ProtocolInfo.VERSION_GROUPS, JsonUtils.fromJson(legacy.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(ProtocolInfo.VERSION_GROUPS, "old")), ProtocolHelloDTO.class).getProtocolVersion());
        legacy.token = sessions.createSession(BINH);
        assertEquals(StatusCode.SUCCESS, legacy.request(ActionType.AI_RAG_QUERY, Map.of("question", "Xin chào")).status());
    }
}
