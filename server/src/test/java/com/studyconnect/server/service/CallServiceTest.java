package com.studyconnect.server.service;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.ClientConnectionManager;
import com.studyconnect.server.network.tcp.ClientHandler;
import com.studyconnect.server.network.tcp.RequestRouter;
import com.studyconnect.server.network.udp.AudioRelayServer;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Kiểm thử vòng đời cuộc gọi không cần MySQL: lịch sử ghi vào DAO giả trong bộ nhớ. */
class CallServiceTest {
    private static final long CALLER = 9_000_000_101L;
    private static final long CALLEE = 9_000_000_102L;

    @Test
    void unansweredCallTimesOutAsMissedAndHistoryIsUpdated() throws Exception {
        try (Fixture fixture = new Fixture()) {
            RecordingHistory history = new RecordingHistory();
            CallService calls = new CallService(fixture.manager, history, 1);
            CountDownLatch ended = new CountDownLatch(1);
            CallDTO[] autoEnded = new CallDTO[1];
            calls.setAutoEndListener(call -> {
                autoEnded[0] = call;
                ended.countDown();
            });
            try {
                CallDTO call = calls.requestCall(CALLER, request("AUDIO"));
                assertEquals(CallService.RINGING, call.getStatus());
                assertTrue(ended.await(5, TimeUnit.SECONDS));
                assertEquals(CallService.MISSED, autoEnded[0].getStatus());
                assertEquals("NO_ANSWER", autoEnded[0].getEndReason());
                assertTrue(calls.getActiveCalls().isEmpty());
                history.await(2);
                assertEquals(List.of("insert:RINGING", "update:MISSED"), history.events);
            } finally {
                calls.close();
            }
        }
    }

    @Test
    void callerCancelWhileRingingFreesBothUsers() throws Exception {
        try (Fixture fixture = new Fixture()) {
            CallService calls = new CallService(fixture.manager);
            try {
                CallDTO call = calls.requestCall(CALLER, request("VIDEO"));
                assertThrows(SecurityException.class, () -> calls.acceptCall(CALLER, call.getCallId()));
                CallDTO ended = calls.endCall(CALLER, call.getCallId());
                assertEquals(CallService.ENDED, ended.getStatus());
                assertEquals("CANCELLED", ended.getEndReason());
                assertTrue(ended.getEndedAt() >= ended.getCreatedAt());

                CallDTO next = calls.requestCall(CALLER, request("AUDIO"));
                CallDTO accepted = calls.acceptCall(CALLEE, next.getCallId());
                assertTrue(accepted.getAnsweredAt() > 0);
                CallDTO byAdmin = calls.endCallByAdmin(next.getCallId());
                assertEquals("ADMIN", byAdmin.getEndReason());
                assertThrows(java.util.NoSuchElementException.class,
                        () -> calls.endCall(CALLEE, next.getCallId()));
            } finally {
                calls.close();
            }
        }
    }

    private static CallRequestDTO request(String type) {
        CallRequestDTO request = new CallRequestDTO();
        request.setCalleeId(CALLEE);
        request.setType(type);
        return request;
    }

    private static final class RecordingHistory extends CallHistoryDAO {
        private final List<String> events = new CopyOnWriteArrayList<>();

        @Override
        public void insert(CallDTO call) {
            events.add("insert:" + call.getStatus());
        }

        @Override
        public void update(CallDTO call) {
            events.add("update:" + call.getStatus());
        }

        void await(int count) throws InterruptedException {
            long deadline = System.currentTimeMillis() + 3000;
            while (events.size() < count && System.currentTimeMillis() < deadline) Thread.sleep(10);
        }
    }

    /** Hai user online thật qua socket loopback, không gọi DB/presence. */
    private static final class Fixture implements AutoCloseable {
        private final SessionManager sessions = SessionManager.getInstance();
        private final ClientConnectionManager manager = new ClientConnectionManager();
        private final AudioRelayServer relay = new AudioRelayServer(0);
        private final ServerSocket listener = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        private final RequestRouter router = new RequestRouter(manager, null, relay);
        private final List<Socket> sockets = new ArrayList<>();

        Fixture() throws Exception {
            manager.setPresenceChangedListener(null);
            manager.setUserDisconnectedListener(null);
            connect(CALLER);
            connect(CALLEE);
        }

        private void connect(long userId) throws Exception {
            Socket peer = new Socket(listener.getInetAddress(), listener.getLocalPort());
            sockets.add(peer);
            Socket socket = listener.accept();
            sockets.add(socket);
            ClientHandler handler = new ClientHandler(socket, router, manager, null, null);
            manager.register(handler);
            manager.authenticate(handler, userId, sessions.createSession(userId));
        }

        @Override
        public void close() throws Exception {
            manager.closeAll();
            relay.close();
            for (Socket socket : sockets) socket.close();
            listener.close();
            sessions.removeUserSessions(CALLER);
            sessions.removeUserSessions(CALLEE);
        }
    }
}
