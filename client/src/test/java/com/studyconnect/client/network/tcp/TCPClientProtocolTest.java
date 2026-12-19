package com.studyconnect.client.network.tcp;

import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.FrameData;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEventType;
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

import static org.junit.jupiter.api.Assertions.*;


class TCPClientProtocolTest {
    private FakeServer server;
    private TCPClient client;

    @AfterEach
    void tearDown() throws IOException {
        if (client != null) client.close();
        if (server != null) server.close();
    }

    @Test
    void legacyServerRejectsHelloAndClientFallsBackToVersionOne() throws Exception {
        server = new FakeServer(false);
        client = new TCPClient("127.0.0.1", server.port());
        client.connect();
        assertEquals(ProtocolInfo.VERSION_LEGACY, client.getServerInfo().getProtocolVersion());
        assertFalse(client.supportsFeature(ProtocolInfo.FEATURE_GROUP_CHAT));
        assertTrue(client.isConnected());
        assertEquals(List.of("CLIENT_HELLO"), server.actions);
    }

    @Test
    void modernServerAdvertisesGroupChat() throws Exception {
        server = new FakeServer(true);
        client = new TCPClient("127.0.0.1", server.port());
        client.connect();
        assertEquals(ProtocolInfo.VERSION_GROUPS, client.getServerInfo().getProtocolVersion());
        assertTrue(client.supportsFeature(ProtocolInfo.FEATURE_GROUP_CHAT));
        assertEquals(50, client.getServerInfo().getMaxGroupMembers());
    }

    @Test
    void legacyModeClientDoesNotSendHello() throws Exception {
        server = new FakeServer(true);
        client = new TCPClient("127.0.0.1", server.port(), ProtocolInfo.VERSION_LEGACY);
        client.connect();
        assertTrue(server.actions.isEmpty());
        assertFalse(client.supportsFeature(ProtocolInfo.FEATURE_GROUP_CHAT));
    }

    @Test
    void unknownEventTypeIsIgnoredWithoutDroppingConnection() throws Exception {
        server = new FakeServer(true);
        client = new TCPClient("127.0.0.1", server.port());
        CountDownLatch received = new CountDownLatch(1);
        client.addServerEventListener(ServerEventType.SESSION_REVOKED, event -> received.countDown());
        client.connect();
        server.sendEvent("SOME_FUTURE_EVENT", "{}");
        server.sendEvent("SESSION_REVOKED", JsonUtils.toJson("test"));
        assertTrue(received.await(5, TimeUnit.SECONDS), "Sự kiện đã biết sau sự kiện lạ vẫn phải tới");
        assertTrue(client.isConnected());
        Response<String> pong = client.sendRequest(new Request<>(ActionType.PING, ""));
        assertTrue(pong.isSuccess());
    }

    private static final class FakeServer implements AutoCloseable {
        private final ServerSocket serverSocket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        private final boolean supportsHello;
        private final List<String> actions = new CopyOnWriteArrayList<>();
        private volatile DataOutputStream output;
        private volatile Socket socket;

        FakeServer(boolean supportsHello) throws IOException {
            this.supportsHello = supportsHello;
            Thread acceptor = new Thread(this::serve, "fake-protocol-server");
            acceptor.setDaemon(true);
            acceptor.start();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        private void serve() {
            try {
                socket = serverSocket.accept();
                DataInputStream input = new DataInputStream(socket.getInputStream());
                output = new DataOutputStream(socket.getOutputStream());
                while (true) {
                    String requestId = input.readUTF();
                    String action = input.readUTF();
                    if (input.readBoolean()) input.readUTF();
                    FrameData.read(input);
                    input.readLong();
                    if (!"PING".equals(action)) actions.add(action);
                    boolean hello = "CLIENT_HELLO".equals(action);
                    String data = "";
                    String status = "SUCCESS";
                    String message = "OK";
                    if (hello && !supportsHello) {
                        status = "BAD_REQUEST";
                        message = "Action không hợp lệ: CLIENT_HELLO";
                    } else if (hello) {
                        ProtocolHelloDTO info = new ProtocolHelloDTO(ProtocolInfo.VERSION_GROUPS, "fake");
                        info.setFeatures(List.of(ProtocolInfo.FEATURE_GROUP_CHAT));
                        info.setMaxGroupMembers(50);
                        data = JsonUtils.toJson(info);
                    } else if ("PING".equals(action)) {
                        data = JsonUtils.toJson("PONG");
                    }
                    synchronized (this) {
                        output.writeUTF("RESPONSE");
                        output.writeUTF(requestId);
                        output.writeUTF(status);
                        output.writeUTF(message);
                        FrameData.write(output, data);
                        output.writeLong(System.currentTimeMillis());
                        output.flush();
                    }
                }
            } catch (IOException ignored) {

            }
        }

        synchronized void sendEvent(String type, String data) throws IOException {
            output.writeUTF("EVENT");
            output.writeUTF(type);
            FrameData.write(output, data);
            output.writeLong(System.currentTimeMillis());
            output.flush();
        }

        @Override
        public void close() throws IOException {
            if (socket != null) socket.close();
            serverSocket.close();
        }
    }
}
