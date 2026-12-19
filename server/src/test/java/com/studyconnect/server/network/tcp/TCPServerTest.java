package com.studyconnect.server.network.tcp;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.net.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import com.studyconnect.server.network.session.SessionManager;

import static org.junit.jupiter.api.Assertions.*;

class TCPServerTest {
    @Test
    void pingCountsExactWireBytesAndAdminDisconnectClosesSocket() throws Exception {
        TCPServer server = new TCPServer(0, 0, 4, null);
        Thread thread = new Thread(server::run);
        thread.start();
        try {
            await(server::isRunning);
            try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                socket.setSoTimeout(2000);
                DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                DataInputStream input = new DataInputStream(socket.getInputStream());
                ping(output, "ping-1");
                ByteArrayOutputStream responseBytes = new ByteArrayOutputStream();
                DataOutputStream copy = new DataOutputStream(responseBytes);
                for (int index = 0; index < 5; index++) {
                    String value = input.readUTF();
                    copy.writeUTF(value);
                    if (index == 0) assertEquals("RESPONSE", value);
                    if (index == 1) assertEquals("ping-1", value);
                    if (index == 2) assertEquals("SUCCESS", value);
                    if (index == 4) assertEquals("PONG", value);
                }
                copy.writeLong(input.readLong());
                await(() -> !server.getConnectionSnapshots().isEmpty()
                        && server.getConnectionSnapshots().get(0).responses() == 1);
                ClientConnectionManager.ConnectionSnapshot snapshot = server.getConnectionSnapshots().get(0);
                assertEquals(1, snapshot.requests());
                assertEquals(output.size(), snapshot.receivedBytes());
                assertEquals(responseBytes.size(), snapshot.sentBytes());
                assertTrue(server.disconnectClient(snapshot.connectionId()));
                assertEquals(-1, input.read());
                await(() -> server.getClientCount() == 0);
            }
        } finally {
            server.stop();
            thread.join(3000);
            assertFalse(thread.isAlive());
        }
    }

    @Test
    void concurrentClientsReceiveTheirOwnResponses() throws Exception {
        TCPServer server = new TCPServer(0, 0, 8, null);
        Thread thread = new Thread(server::run);
        ExecutorService clients = Executors.newFixedThreadPool(8);
        thread.start();
        try {
            await(server::isRunning);
            List<Future<String>> results = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                String id = "client-" + index;
                results.add(clients.submit(() -> {
                    try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                        socket.setSoTimeout(2000);
                        ping(new DataOutputStream(socket.getOutputStream()), id);
                        DataInputStream input = new DataInputStream(socket.getInputStream());
                        assertEquals("RESPONSE", input.readUTF());
                        String responseId = input.readUTF();
                        assertEquals("SUCCESS", input.readUTF());
                        input.readUTF();
                        assertEquals("PONG", input.readUTF());
                        assertTrue(input.readLong() > 0);
                        return responseId;
                    }
                }));
            }
            for (int index = 0; index < results.size(); index++) {
                assertEquals("client-" + index, results.get(index).get(5, TimeUnit.SECONDS));
            }
        } finally {
            clients.shutdownNow();
            server.stop();
            thread.join(3000);
            assertFalse(thread.isAlive());
        }
    }

    @Test
    void excessClientIsClosedAndStopReleasesPorts() throws Exception {
        TCPServer server = new TCPServer(0, 0, 1, null);
        Thread thread = new Thread(server::run);
        thread.start();
        try {
            await(server::isRunning);
            try (Socket first = new Socket("127.0.0.1", server.getPort())) {
                await(() -> server.getClientCount() == 1);
                try (Socket excess = new Socket("127.0.0.1", server.getPort())) {
                    excess.setSoTimeout(2000);
                    assertEquals(-1, excess.getInputStream().read());
                }
                int tcpPort = server.getPort();
                int udpPort = server.getUdpSnapshot().port();
                server.stop();
                thread.join(3000);
                assertFalse(thread.isAlive());
                first.setSoTimeout(2000);
                assertEquals(-1, first.getInputStream().read());
                try (ServerSocket tcp = new ServerSocket(tcpPort);
                     DatagramSocket udp = new DatagramSocket(udpPort)) {
                    assertTrue(tcp.isBound());
                    assertTrue(udp.isBound());
                }
            }
        } finally {
            server.stop();
            thread.join(3000);
        }
    }

    @Test
    void stopBeforeRunCannotReopenServer() throws Exception {
        TCPServer server = new TCPServer(0, 0, 1, null);
        server.stop();
        server.run();
        assertFalse(server.isRunning());
        assertFalse(server.getUdpSnapshot().running());
    }

    @Test
    void udpBindFailureReleasesTcpListener() throws Exception {
        try (DatagramSocket occupied = new DatagramSocket(0)) {
            TCPServer server = new TCPServer(0, occupied.getLocalPort(), 1, null);
            Thread thread = new Thread(server::run);
            thread.start();
            thread.join(3000);
            try {
                assertFalse(thread.isAlive());
                assertFalse(server.isRunning());
                try (ServerSocket replacement = new ServerSocket(server.getPort())) {
                    assertTrue(replacement.isBound());
                }
            } finally {
                server.stop();
            }
        }
    }

    @Test
    void revokedTokenCannotReadPostsThroughTcp() throws Exception {
        TCPServer server = new TCPServer(0, 0, 1, null);
        Thread thread = new Thread(server::run);
        SessionManager sessions = SessionManager.getInstance();
        String revoked = sessions.createSession(9_000_000_022L);
        sessions.removeSession(revoked);
        thread.start();
        try {
            await(server::isRunning);
            try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                socket.setSoTimeout(2000);
                DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                output.writeUTF("revoked-session");
                output.writeUTF("GET_POSTS");
                output.writeBoolean(true);
                output.writeUTF(revoked);
                output.writeUTF("");
                output.writeLong(System.currentTimeMillis());
                output.flush();
                DataInputStream input = new DataInputStream(socket.getInputStream());
                assertEquals("RESPONSE", input.readUTF());
                assertEquals("revoked-session", input.readUTF());
                assertEquals("UNAUTHORIZED", input.readUTF());
                assertTrue(input.readUTF().contains("Phiên đăng nhập"));
                assertEquals("", input.readUTF());
                input.readLong();
            }
        } finally {
            server.stop();
            thread.join(3000);
            assertFalse(thread.isAlive());
        }
    }

    private static void ping(DataOutputStream output, String id) throws IOException {
        output.writeUTF(id);
        output.writeUTF("PING");
        output.writeBoolean(false);
        output.writeUTF("");
        output.writeLong(System.currentTimeMillis());
        output.flush();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(10);
        assertTrue(condition.getAsBoolean(), "Điều kiện không đạt trong 3 giây");
    }
}
