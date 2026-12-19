package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.tcp.TestPeers.Reply;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.security.DefaultRoles;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Kiểm tra phân quyền qua socket thật: protocol v3, FORBIDDEN, PERMISSIONS_CHANGED, tương thích v2. */
class RbacSocketTest {
    private static final long AN = 201, BINH = 202, CHI = 203;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private InMemoryUserDAO users;
    private InMemoryRbacDAO rbac;
    private PermissionService permissions;
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;

    @BeforeEach
    void startServer() throws IOException {
        users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(CHI, "chi", "Chi");
        rbac = new InMemoryRbacDAO(users);
        rbac.grant(AN, DefaultRoles.USER);
        rbac.grant(CHI, DefaultRoles.USER);
        EnumSet<Permission> limited = EnumSet.copyOf(DefaultRoles.permissions(DefaultRoles.USER));
        limited.removeAll(EnumSet.of(Permission.AI_CHAT, Permission.MESSAGE_SEND, Permission.VIDEO_CALL));
        rbac.putRole("LIMITED", 5, limited);
        rbac.grant(BINH, "LIMITED");
        permissions = new PermissionService(rbac, users);

        GroupChatService groups = new GroupChatService(new InMemoryGroupChatDAO(users), users,
                GroupChatService.DEFAULT_MAX_MEMBERS);
        connections = new ClientConnectionManager();
        RequestRouter router = new RequestRouter(connections, new AudioRelayServer(0),
                new AuthService(users, sessions), users, groups);
        router.usePermissionService(permissions);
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
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        for (long id : new long[]{AN, BINH, CHI}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, int protocolVersion) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        if (protocolVersion > ProtocolInfo.VERSION_LEGACY) {
            ProtocolHelloDTO server = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                    new ProtocolHelloDTO(protocolVersion, "test")), ProtocolHelloDTO.class);
            assertEquals(protocolVersion, server.getProtocolVersion());
            assertEquals(protocolVersion >= ProtocolInfo.VERSION_RBAC, server.hasFeature(ProtocolInfo.FEATURE_RBAC));
        }
        peer.token = sessions.createSession(userId);
        return peer;
    }

    @Test
    void resumeAndGetMyPermissionsReturnRolesAndPermissions() throws Exception {
        Peer an = connect(AN, ProtocolInfo.VERSION_RBAC);
        AuthResponseDTO resumed = JsonUtils.fromJson(an.ok(ActionType.RESUME_SESSION, null), AuthResponseDTO.class);
        assertNotNull(resumed.getAccess());
        assertEquals(List.of(DefaultRoles.USER), resumed.getAccess().getRoles());
        assertTrue(resumed.getAccess().permissionSet().contains(Permission.AI_CHAT));
        assertFalse(resumed.getAccess().permissionSet().contains(Permission.CONTENT_MODERATE));

        AccessDTO mine = JsonUtils.fromJson(an.ok(ActionType.GET_MY_PERMISSIONS, null), AccessDTO.class);
        assertEquals(AN, mine.getUserId());
        assertEquals(resumed.getAccess().getPermissions(), mine.getPermissions());
    }

    @Test
    void missingPermissionIsForbiddenAndBadTokensAreUnauthorized() throws Exception {
        Peer binh = connect(BINH, ProtocolInfo.VERSION_RBAC);
        binh.ok(ActionType.RESUME_SESSION, null);

        Reply ai = binh.request(ActionType.AI_RAG_QUERY, Map.of("question", "Xin chào"));
        assertEquals(StatusCode.FORBIDDEN, ai.status(), ai.message());
        assertTrue(ai.message().contains(Permission.AI_CHAT.getDescription()));
        assertEquals(StatusCode.FORBIDDEN, binh.request(ActionType.SEND_MESSAGE, Map.of("receiverId", AN,
                "content", "hi")).status());
        Reply video = binh.request(ActionType.REQUEST_CALL, new CallRequestDTO(AN, "VIDEO"));
        assertEquals(StatusCode.FORBIDDEN, video.status(), video.message());
        binh.ok(ActionType.GET_MY_PERMISSIONS, null);

        Peer anonymous = new Peer(serverSocket.getLocalPort());
        peers.add(anonymous);
        assertEquals(StatusCode.UNAUTHORIZED, anonymous.request(ActionType.GET_MY_PERMISSIONS, null).status());
        anonymous.token = "not-a-real-token";
        assertEquals(StatusCode.UNAUTHORIZED, anonymous.request(ActionType.AI_RAG_QUERY,
                Map.of("question", "x")).status());
        assertEquals(StatusCode.SUCCESS, anonymous.request(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")).status(), "CLIENT_HELLO là công khai");
    }

    @Test
    void lockedAccountIsRejectedBeforePermissionCheck() throws Exception {
        Peer an = connect(AN, ProtocolInfo.VERSION_RBAC);
        an.ok(ActionType.RESUME_SESSION, null);
        users.lock(AN);
        Reply reply = an.request(ActionType.GET_MY_PERMISSIONS, null);
        assertEquals(StatusCode.UNAUTHORIZED, reply.status(), reply.message());
    }

    @Test
    void permissionChangesArePushedOnlyToProtocolV3Clients() throws Exception {
        Peer an = connect(AN, ProtocolInfo.VERSION_RBAC);
        an.ok(ActionType.RESUME_SESSION, null);
        Peer chi = connect(CHI, ProtocolInfo.VERSION_GROUPS);
        chi.ok(ActionType.RESUME_SESSION, null);

        rbac.grant(AN, DefaultRoles.MODERATOR);
        rbac.grant(CHI, DefaultRoles.MODERATOR);
        permissions.notifyChanged(List.of(AN, CHI), "Bạn được gán vai trò Kiểm duyệt viên.");

        AccessDTO changed = JsonUtils.fromJson(an.awaitEvent("PERMISSIONS_CHANGED").data(), AccessDTO.class);
        assertTrue(changed.permissionSet().contains(Permission.CONTENT_MODERATE));
        assertEquals(List.of(DefaultRoles.MODERATOR, DefaultRoles.USER), changed.getRoles());
        assertEquals("Bạn được gán vai trò Kiểm duyệt viên.", changed.getReason());
        chi.assertNoEvent("PERMISSIONS_CHANGED", 300);

        AccessDTO chiAccess = JsonUtils.fromJson(chi.ok(ActionType.GET_MY_PERMISSIONS, null), AccessDTO.class);
        assertTrue(chiAccess.permissionSet().contains(Permission.CONTENT_MODERATE),
                "Client v2 vẫn được Server áp quyền mới");
    }
}
