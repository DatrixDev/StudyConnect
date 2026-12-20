package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.service.CallService;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ClientConnectionManagerTest {
    private static final long FIRST_USER = 9_000_000_011L;
    private static final long SECOND_USER = 9_000_000_012L;

    @Test
    void revokedSessionIsNotOnlineAndAllItsConnectionsAreClosed() throws Exception {
        try (Fixture fixture = new Fixture()) {
            String token = fixture.sessions.createSession(FIRST_USER);
            ClientHandler first = fixture.connect();
            ClientHandler second = fixture.connect();
            fixture.manager.authenticate(first, FIRST_USER, token);
            fixture.manager.authenticate(second, FIRST_USER, token);
            assertEquals(java.util.Set.of(FIRST_USER), fixture.manager.getOnlineUserIds());
            fixture.sessions.removeSession(token);
            assertTrue(fixture.manager.getOnlineUserIds().isEmpty());
            fixture.manager.disconnectExpiredSessions();
            assertFalse(first.isOpen());
            assertFalse(second.isOpen());
            assertEquals(0, fixture.manager.getConnectionCount());
            for (Socket peer : fixture.peers) assertEquals(-1, peer.getInputStream().read());
        }
    }

    @Test
    void cannotBindOtherUsersTokenOrResurrectAnUnregisteredConnection() throws Exception {
        try (Fixture fixture = new Fixture()) {
            String token = fixture.sessions.createSession(FIRST_USER);
            ClientHandler handler = fixture.connect();
            fixture.manager.authenticate(handler, SECOND_USER, token);
            assertTrue(fixture.manager.getOnlineUserIds().isEmpty());
            fixture.manager.unregister(handler);
            fixture.manager.authenticate(handler, FIRST_USER, token);
            assertTrue(fixture.manager.getOnlineUserIds().isEmpty());
        }
    }

    @Test
    void callEndsOnlyWhenLastConnectionOfParticipantLeaves() throws Exception {
        try (Fixture fixture = new Fixture()) {
            String firstToken = fixture.sessions.createSession(FIRST_USER);
            String secondToken = fixture.sessions.createSession(SECOND_USER);
            ClientHandler first = fixture.connect();
            ClientHandler another = fixture.connect();
            ClientHandler second = fixture.connect();
            fixture.manager.authenticate(first, FIRST_USER, firstToken);
            fixture.manager.authenticate(another, FIRST_USER, firstToken);
            fixture.manager.authenticate(second, SECOND_USER, secondToken);
            CallService calls = new CallService(fixture.manager);
            CallDTO[] ended = new CallDTO[1];
            fixture.manager.setUserDisconnectedListener(id -> {
                ended[0] = calls.disconnectUser(id);
                if (ended[0] != null) fixture.relay.removeCall(ended[0].getCallId());
            });
            CallRequestDTO command = new CallRequestDTO();
            command.setCalleeId(SECOND_USER);
            command.setType("AUDIO");
            CallDTO call = calls.requestCall(FIRST_USER, command);
            calls.acceptCall(SECOND_USER, call.getCallId());
            fixture.relay.registerCall(call.getCallId());
            fixture.manager.unregister(first);
            assertNull(ended[0]);
            fixture.manager.disconnectUser(FIRST_USER);
            assertEquals("ENDED", ended[0].getStatus());
            assertEquals(0, fixture.relay.getSnapshot().sessions());
            assertEquals(java.util.Set.of(SECOND_USER), fixture.manager.getOnlineUserIds());
        }
    }

    @Test
    void mediaEncryptionNeedsEveryOpenConnectionOfTheUserOnTheNewProtocol() throws Exception {
        int crypto = com.studyconnect.common.protocol.ProtocolInfo.VERSION_MEDIA_CRYPTO;
        try (Fixture fixture = new Fixture()) {
            assertFalse(fixture.manager.allConnectionsAtLeast(FIRST_USER, crypto), "Không có kết nối nào");
            String token = fixture.sessions.createSession(FIRST_USER);
            ClientHandler phone = fixture.connect();
            ClientHandler laptop = fixture.connect();
            fixture.manager.authenticate(phone, FIRST_USER, token);
            fixture.manager.authenticate(laptop, FIRST_USER, token);
            phone.setProtocolVersion(crypto);
            laptop.setProtocolVersion(com.studyconnect.common.protocol.ProtocolInfo.VERSION_RBAC);
            assertFalse(fixture.manager.allConnectionsAtLeast(FIRST_USER, crypto),
                    "Một thiết bị còn dùng bản cũ thì cuộc gọi không mã hóa (thiết bị đó phải nghe được)");
            laptop.close();
            assertTrue(fixture.manager.allConnectionsAtLeast(FIRST_USER, crypto), "Kết nối đã đóng không tính");
        }
    }

    @Test
    void switchingIdentityNotifiesWhenPreviousUserBecomesOffline() throws Exception {
        try (Fixture fixture = new Fixture()) {
            String first = fixture.sessions.createSession(FIRST_USER);
            String second = fixture.sessions.createSession(SECOND_USER);
            long[] disconnected = new long[1];
            fixture.manager.setUserDisconnectedListener(id -> disconnected[0] = id);
            ClientHandler handler = fixture.connect();
            fixture.manager.authenticate(handler, FIRST_USER, first);
            fixture.manager.authenticate(handler, SECOND_USER, second);
            assertEquals(FIRST_USER, disconnected[0]);
            assertEquals(java.util.Set.of(SECOND_USER), fixture.manager.getOnlineUserIds());
        }
    }

    private static class Fixture implements AutoCloseable {
        private final SessionManager sessions = SessionManager.getInstance();
        private final ClientConnectionManager manager = new ClientConnectionManager();
        private final AudioRelayServer relay = new AudioRelayServer(0);
        private final ServerSocket listener = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        private final RequestRouter router = new RequestRouter(manager, null, relay);
        private final List<Socket> peers = new ArrayList<>();
        private final List<Socket> accepted = new ArrayList<>();

        Fixture() throws Exception {
            manager.setPresenceChangedListener(null);
        }

        ClientHandler connect() throws Exception {
            Socket peer = new Socket(listener.getInetAddress(), listener.getLocalPort());
            peer.setSoTimeout(2000);
            peers.add(peer);
            Socket socket = listener.accept();
            accepted.add(socket);
            ClientHandler handler = new ClientHandler(socket, router, manager, null, null);
            manager.register(handler);
            return handler;
        }

        @Override
        public void close() throws Exception {
            manager.closeAll();
            relay.close();
            for (Socket socket : accepted) socket.close();
            for (Socket peer : peers) peer.close();
            listener.close();
            sessions.removeUserSessions(FIRST_USER);
            sessions.removeUserSessions(SECOND_USER);
        }
    }
}
