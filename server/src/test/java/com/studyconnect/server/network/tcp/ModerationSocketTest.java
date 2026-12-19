package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryModerationStore;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Báo cáo vi phạm, Moderator Center và hạn chế quyền qua socket thật (protocol v3). */
class ModerationSocketTest {
    private static final long AN = 301, BINH = 302, MOD = 303;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;

    @BeforeEach
    void startServer() throws IOException {
        InMemoryUserDAO users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(MOD, "mod", "Kiểm duyệt");
        InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
        rbac.grant(AN, DefaultRoles.USER);
        rbac.grant(BINH, DefaultRoles.USER);
        rbac.grant(MOD, DefaultRoles.MODERATOR);
        InMemoryModerationStore store = new InMemoryModerationStore();
        PermissionService permissions = new PermissionService(rbac, users);
        permissions.useRestrictionStore(store);

        GroupChatService groups = new GroupChatService(new InMemoryGroupChatDAO(users), users,
                GroupChatService.DEFAULT_MAX_MEMBERS);
        connections = new ClientConnectionManager();
        RequestRouter router = new RequestRouter(connections, new AudioRelayServer(0),
                new AuthService(users, sessions), users, groups);
        router.usePermissionService(permissions);
        router.useModerationStore(store);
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
        for (long id : new long[]{AN, BINH, MOD}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        ProtocolHelloDTO server = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                new ProtocolHelloDTO(ProtocolInfo.VERSION_RBAC, "test")), ProtocolHelloDTO.class);
        assertTrue(server.hasFeature(ProtocolInfo.FEATURE_MODERATION));
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        peer.drainEvents();
        return peer;
    }

    @Test
    void reportReachesModeratorsAndOnlyModeratorsSeeTheQueue() throws Exception {
        Peer an = connect(AN);
        Peer mod = connect(MOD);

        an.ok(ActionType.CONTENT_REPORT, ModerationCommandDTO.report("USER", BINH, "HARASSMENT", "Nhắn tin quấy rối"));
        assertEquals("1", mod.awaitEvent("MODERATION_QUEUE_CHANGED").data());
        an.assertNoEvent("MODERATION_QUEUE_CHANGED", 150);

        Reply duplicate = an.request(ActionType.CONTENT_REPORT, ModerationCommandDTO.report("USER", BINH, "SPAM", null));
        assertEquals(StatusCode.CONFLICT, duplicate.status(), duplicate.message());
        Reply self = an.request(ActionType.CONTENT_REPORT, ModerationCommandDTO.report("USER", AN, "SPAM", null));
        assertEquals(StatusCode.BAD_REQUEST, self.status(), self.message());
        Reply missing = an.request(ActionType.CONTENT_REPORT, ModerationCommandDTO.report("USER", 999_999, "SPAM", null));
        assertEquals(StatusCode.NOT_FOUND, missing.status(), missing.message());

        Reply forbidden = an.request(ActionType.MODERATION_REPORTS, new ModerationCommandDTO());
        assertEquals(StatusCode.FORBIDDEN, forbidden.status());
        ModerationPageDTO queue = JsonUtils.fromJson(mod.ok(ActionType.MODERATION_REPORTS, new ModerationCommandDTO()),
                ModerationPageDTO.class);
        assertEquals(1, queue.getTotal());
        assertEquals("USER", queue.getReports().get(0).getTargetType());
        assertEquals(BINH, queue.getReports().get(0).getTargetOwnerId());
    }

    @Test
    void restrictionIsPushedEnforcedWithReasonAndLifted() throws Exception {
        Peer binh = connect(BINH);
        Peer mod = connect(MOD);

        ModerationCommandDTO restrict = new ModerationCommandDTO();
        restrict.setUserId(BINH);
        restrict.setPermission(Permission.MESSAGE_SEND.name());
        restrict.setDurationMinutes(30);
        restrict.setNote("Spam tin nhắn");
        long restrictionId = JsonUtils.fromJson(mod.ok(ActionType.MODERATION_RESTRICT_USER, restrict), Long.class);

        AccessDTO pushed = JsonUtils.fromJson(binh.awaitEvent("PERMISSIONS_CHANGED").data(), AccessDTO.class);
        assertEquals(1, pushed.getRestrictions().size());
        assertEquals("MESSAGE_SEND", pushed.getRestrictions().get(0).getPermission());
        assertTrue(pushed.getReason().contains("Spam tin nhắn"));

        Reply blocked = binh.request(ActionType.SEND_MESSAGE, Map.of("receiverId", AN, "content", "hi"));
        assertEquals(StatusCode.FORBIDDEN, blocked.status());
        assertTrue(blocked.message().contains("Spam tin nhắn") && blocked.message().contains("còn"), blocked.message());

        Reply notAllowed = binh.request(ActionType.MODERATION_RESTRICT_USER, restrict);
        assertEquals(StatusCode.FORBIDDEN, notAllowed.status());
        ModerationCommandDTO indefinite = new ModerationCommandDTO();
        indefinite.setUserId(BINH);
        indefinite.setPermission(Permission.POST_CREATE.name());
        indefinite.setNote("x");
        Reply moderatorIndefinite = mod.request(ActionType.MODERATION_RESTRICT_USER, indefinite);
        assertEquals(StatusCode.FORBIDDEN, moderatorIndefinite.status(), moderatorIndefinite.message());

        ModerationPageDTO active = JsonUtils.fromJson(mod.ok(ActionType.MODERATION_RESTRICTIONS,
                new ModerationCommandDTO()), ModerationPageDTO.class);
        assertEquals(1, active.getRestrictions().size());

        ModerationCommandDTO lift = new ModerationCommandDTO();
        lift.setRestrictionId(restrictionId);
        lift.setNote("Đã nhắc nhở");
        mod.ok(ActionType.MODERATION_LIFT_RESTRICTION, lift);
        AccessDTO restored = JsonUtils.fromJson(binh.awaitEvent("PERMISSIONS_CHANGED").data(), AccessDTO.class);
        assertTrue(restored.getRestrictions().isEmpty());
        AccessDTO mine = JsonUtils.fromJson(binh.ok(ActionType.GET_MY_PERMISSIONS, null), AccessDTO.class);
        assertTrue(mine.getRestrictions().isEmpty());

        ModerationPageDTO history = JsonUtils.fromJson(mod.ok(ActionType.MODERATION_HISTORY, new ModerationCommandDTO()),
                ModerationPageDTO.class);
        assertEquals(List.of("RESTRICTION_LIFT", "USER_RESTRICT"),
                history.getActions().stream().map(action -> action.getAction()).sorted().toList());
    }
}
