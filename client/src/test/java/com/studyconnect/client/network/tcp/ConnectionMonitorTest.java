package com.studyconnect.client.network.tcp;

import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.util.JsonUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionMonitorTest {
    private FakeServer server;
    private TCPClient client;
    private ConnectionMonitor monitor;

    @AfterEach
    void tearDown() throws IOException {
        if (monitor != null) monitor.close();
        if (client != null) client.close();
        if (server != null) server.close();
    }

    @Test
    void reconnectsAndResumesSessionAfterServerDropsConnection() throws Exception {
        server = new FakeServer(true);
        client = new TCPClient("127.0.0.1", server.port());
        client.connect();
        CountDownLatch disconnected = new CountDownLatch(1);
        CountDownLatch reconnected = new CountDownLatch(1);
        AtomicReference<AuthResponseDTO> resumed = new AtomicReference<>();
        monitor = new ConnectionMonitor(client, () -> "token-1", new ConnectionMonitor.Listener() {
            public void onDisconnected() { disconnected.countDown(); }

            public void onReconnected(AuthResponseDTO session) {
                resumed.set(session);
                reconnected.countDown();
            }

            public void onSessionExpired(String message) { }
        }, 1);
        monitor.start();

        server.dropAllConnections();

        assertTrue(disconnected.await(5, TimeUnit.SECONDS), "Phải phát hiện mất kết nối");
        assertTrue(reconnected.await(10, TimeUnit.SECONDS), "Phải kết nối lại và khôi phục phiên");
        assertEquals("token-1", resumed.get().getToken());
        assertTrue(server.actions.contains("RESUME_SESSION|token-1"));
        assertTrue(client.isConnected());
        assertEquals(2, server.connections.get());
    }

    @Test
    void reportsExpiredSessionWhenServerRejectsResume() throws Exception {
        server = new FakeServer(false);
        client = new TCPClient("127.0.0.1", server.port());
        client.connect();
        CountDownLatch expired = new CountDownLatch(1);
        AtomicReference<String> message = new AtomicReference<>();
        monitor = new ConnectionMonitor(client, () -> "token-2", new ConnectionMonitor.Listener() {
            public void onDisconnected() { }

            public void onReconnected(AuthResponseDTO session) { }

            public void onSessionExpired(String reason) {
                message.set(reason);
                expired.countDown();
            }
        }, 1);
        monitor.start();

        server.dropAllConnections();

        assertTrue(expired.await(10, TimeUnit.SECONDS), "Phải báo phiên hết hạn");
        assertEquals("Phiên đăng nhập đã hết hạn", message.get());
    }

    
    private static final class FakeServer implements AutoCloseable {
        private final ServerSocket serverSocket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        private final boolean acceptResume;
        private final List<Socket> sockets = new CopyOnWriteArrayList<>();
        private final List<String> actions = new CopyOnWriteArrayList<>();
        private final AtomicInteger connections = new AtomicInteger();

        FakeServer(boolean acceptResume) throws IOException {
            this.acceptResume = acceptResume;
            Thread acceptor = new Thread(this::acceptLoop, "fake-server");
            acceptor.setDaemon(true);
            acceptor.start();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        void dropAllConnections() throws IOException {
            for (Socket socket : sockets) socket.close();
            sockets.clear();
        }

        private void acceptLoop() {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    connections.incrementAndGet();
                    sockets.add(socket);
                    Thread handler = new Thread(() -> serve(socket), "fake-connection");
                    handler.setDaemon(true);
                    handler.start();
                } catch (IOException exception) {
                    return;
                }
            }
        }

        private void serve(Socket socket) {
            try (DataInputStream input = new DataInputStream(socket.getInputStream());
                 DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
                while (true) {
                    String requestId = input.readUTF();
                    String action = input.readUTF();
                    String token = input.readBoolean() ? input.readUTF() : null;
                    input.readUTF();
                    input.readLong();
                    actions.add(action + "|" + token);
                    boolean resume = "RESUME_SESSION".equals(action);
                    boolean success = !resume || acceptResume;
                    UserDTO user = new UserDTO();
                    user.setId(7);
                    output.writeUTF("RESPONSE");
                    output.writeUTF(requestId);
                    output.writeUTF(success ? "SUCCESS" : "UNAUTHORIZED");
                    output.writeUTF(success ? "OK" : "Phiên đăng nhập đã hết hạn");
                    output.writeUTF(resume && success ? JsonUtils.toJson(new AuthResponseDTO(token, user)) : "");
                    output.writeLong(System.currentTimeMillis());
                    output.flush();
                }
            } catch (IOException ignored) {
            }
        }

        @Override
        public void close() throws IOException {
            dropAllConnections();
            serverSocket.close();
        }
    }
}
