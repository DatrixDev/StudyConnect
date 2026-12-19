package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryAiConversationStore;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Event;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.tcp.TestPeers.Reply;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import com.studyconnect.server.service.ai.AiAccess;
import com.studyconnect.server.service.ai.AiChatService;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.FakeAiTransport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hội thoại Nexora AI qua giao thức TCP thật: quyền, sở hữu, sự kiện AI_JOB_UPDATED và client cũ. */
class NexoraConversationSocketTest {
    private static final long AN = 311, BINH = 312;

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
        connections = new ClientConnectionManager();
        router = new RequestRouter(connections, new AudioRelayServer(0), new AuthService(users, sessions), users,
                new GroupChatService(new InMemoryGroupChatDAO(users), users, GroupChatService.DEFAULT_MAX_MEMBERS));
        AiSettings settings = AiSettings.forTests("http://n8n.test/chat", "");
        AiAccess access = (userId, type, id) -> userId == AN && AiCommandDTO.SOURCE_AI_ATTACHMENT.equals(type) && id == 10
                ? Optional.of(new AiAccess.Source(type, id, "bai-tap.pdf", "application/pdf")) : Optional.empty();
        AiChatService service = new AiChatService(settings, new InMemoryAiConversationStore(), new InMemoryAiJobStore(),
                new AiGateway(settings, transport), null, access, AiRequestGrants.getDefault(), Clock.systemDefaultZone());
        router.useAiChatService(service, access);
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
        for (long id : new long[]{AN, BINH}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, int protocol) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        if (protocol > 0) {
            ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                    new ProtocolHelloDTO(protocol, "test")), ProtocolHelloDTO.class);
            assertEquals(protocol >= ProtocolInfo.VERSION_RBAC, hello.hasFeature(ProtocolInfo.FEATURE_AI_CONVERSATIONS),
                    "Chỉ client v3 được báo có lịch sử Nexora AI");
        }
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        return peer;
    }

    private static AiCommandDTO command(Long conversationId, String message) {
        AiCommandDTO command = new AiCommandDTO();
        command.setConversationId(conversationId);
        command.setMessage(message);
        return command;
    }

    @Test
    void askOverTheWireAndReceiveTheAnswerAsAnEvent() throws Exception {
        Peer an = connect(AN, ProtocolInfo.CURRENT);
        Peer binh = connect(BINH, ProtocolInfo.CURRENT);
        AiStatusDTO status = JsonUtils.fromJson(an.ok(ActionType.AI_STATUS, null), AiStatusDTO.class);
        assertEquals(AiStatusDTO.READY, status.getState());

        transport.then(body -> FakeAiTransport.answer("Ngăn xếp hoạt động theo LIFO.", "CHAT"));
        AiJobEventDTO queued = JsonUtils.fromJson(an.ok(ActionType.AI_CHAT_SEND, command(null, "Ngăn xếp là gì?")),
                AiJobEventDTO.class);
        assertEquals(AiJobEventDTO.QUEUED, queued.getStatus());
        AiJobEventDTO done = awaitStatus(an, AiJobEventDTO.COMPLETED);
        assertEquals(queued.getJobId(), done.getJobId());
        assertEquals("Ngăn xếp hoạt động theo LIFO.", done.getMessage().getContent());
        binh.assertNoEvent("AI_JOB_UPDATED", 150);

        long conversation = queued.getConversation().getId();
        AiConversationDTO[] list = JsonUtils.fromJson(an.ok(ActionType.AI_CONVERSATION_LIST, new AiCommandDTO()),
                AiConversationDTO[].class);
        assertEquals(1, list.length);
        AiConversationDTO full = JsonUtils.fromJson(an.ok(ActionType.AI_CONVERSATION_GET, command(conversation, null)),
                AiConversationDTO.class);
        assertEquals(List.of(AiMessageDTO.ROLE_USER, AiMessageDTO.ROLE_ASSISTANT),
                full.getMessages().stream().map(AiMessageDTO::getRole).toList());

        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.AI_CONVERSATION_GET,
                command(conversation, null)).status(), "Không xem được hội thoại của người khác");
        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.AI_CHAT_SEND,
                command(conversation, "Chen vào")).status());
        AiCommandDTO cancel = new AiCommandDTO();
        cancel.setJobId(queued.getJobId());
        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.AI_CHAT_CANCEL, cancel).status());

        AiCommandDTO stolen = command(null, "Đọc tệp");
        stolen.setAttachmentId(10L);
        stolen.setSourceType(AiCommandDTO.SOURCE_AI_ATTACHMENT);
        assertEquals(StatusCode.FORBIDDEN, binh.request(ActionType.AI_CHAT_SEND, stolen).status());
        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.AI_CHAT_SEND, command(null, " ")).status());
        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.AI_CONVERSATION_GET, new AiCommandDTO()).status());

        AiCommandDTO rename = command(conversation, null);
        rename.setTitle("Ôn thi CTDL");
        assertEquals("Ôn thi CTDL", JsonUtils.fromJson(an.ok(ActionType.AI_CONVERSATION_RENAME, rename),
                AiConversationDTO.class).getTitle());
        an.ok(ActionType.AI_CONVERSATION_DELETE, command(conversation, null));
        assertEquals(StatusCode.NOT_FOUND, an.request(ActionType.AI_CONVERSATION_GET,
                command(conversation, null)).status());
    }

    @Test
    void cancelOverTheWire() throws Exception {
        Peer an = connect(AN, ProtocolInfo.CURRENT);
        transport.hold();
        AiJobEventDTO queued = JsonUtils.fromJson(an.ok(ActionType.AI_CHAT_SEND, command(null, "Câu hỏi dài")),
                AiJobEventDTO.class);
        assertTrue(transport.awaitEntered(5000));
        AiCommandDTO cancel = new AiCommandDTO();
        cancel.setJobId(queued.getJobId());
        an.ok(ActionType.AI_CHAT_CANCEL, cancel);
        AiJobEventDTO cancelled = awaitStatus(an, AiJobEventDTO.CANCELLED);
        assertEquals(AiMessageDTO.CANCELLED, cancelled.getMessage().getStatus());
        assertEquals(StatusCode.CONFLICT, an.request(ActionType.AI_CHAT_CANCEL, cancel).status());
    }

    @Test
    void olderClientsKeepTheLegacyFlowAndGetNoNewEvents() throws Exception {
        Peer legacy = connect(AN, ProtocolInfo.VERSION_RBAC - 1);
        Reply reply = legacy.request(ActionType.AI_STATUS, null);
        assertEquals(StatusCode.BAD_REQUEST, reply.status());
        assertTrue(reply.message().contains("cập nhật"), reply.message());
        Peer modern = connect(AN, ProtocolInfo.CURRENT);
        modern.ok(ActionType.AI_CHAT_SEND, command(null, "Xin chào"));
        awaitStatus(modern, AiJobEventDTO.COMPLETED);
        legacy.assertNoEvent("AI_JOB_UPDATED", 150);
    }

    @Test
    void featureFlagIsHiddenWhenTheSchemaIsMissing() throws Exception {
        router.useAiChatService(null, null);
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
        assertFalse(hello.hasFeature(ProtocolInfo.FEATURE_AI_CONVERSATIONS));
        peer.token = sessions.createSession(AN);
        peer.ok(ActionType.RESUME_SESSION, null);
        Reply reply = peer.request(ActionType.AI_STATUS, null);
        assertEquals(StatusCode.CONFLICT, reply.status());
    }

    @Test
    void featureFlagIsHiddenUntilTheV3WorkflowIsConfigured() throws Exception {
        AiSettings unconfigured = AiSettings.forTests("", "");
        AiAccess access = (userId, type, id) -> Optional.empty();
        router.useAiChatService(new AiChatService(unconfigured, new InMemoryAiConversationStore(), new InMemoryAiJobStore(),
                new AiGateway(unconfigured, transport), null, access, AiRequestGrants.getDefault(),
                Clock.systemDefaultZone()), access);
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
        assertFalse(hello.hasFeature(ProtocolInfo.FEATURE_AI_CONVERSATIONS),
                "Chưa có NEXORA_CHAT_URL thì Client giữ luồng AI_RAG_QUERY đang chạy");
    }

    private static AiJobEventDTO awaitStatus(Peer peer, String status) throws Exception {
        for (int i = 0; i < 5; i++) {
            Event event = peer.awaitEvent("AI_JOB_UPDATED");
            AiJobEventDTO dto = JsonUtils.fromJson(event.data(), AiJobEventDTO.class);
            if (status.equals(dto.getStatus())) return dto;
        }
        throw new AssertionError("Không nhận được sự kiện " + status);
    }
}
