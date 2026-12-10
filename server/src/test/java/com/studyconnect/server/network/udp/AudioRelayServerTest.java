package com.studyconnect.server.network.udp;

import org.junit.jupiter.api.Test;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class AudioRelayServerTest {
    @Test
    void forwardsRealDatagramsAndCountsApplicationBytes() throws Exception {
        try (AudioRelayServer relay = new AudioRelayServer(0);
             DatagramSocket first = new DatagramSocket();
             DatagramSocket second = new DatagramSocket()) {
            relay.start();
            String callId = UUID.randomUUID().toString();
            relay.registerCall(callId);
            byte[] payload = (callId + "audio").getBytes(StandardCharsets.UTF_8);
            InetAddress localhost = InetAddress.getByName("127.0.0.1");
            int port = relay.getSnapshot().port();
            first.send(new DatagramPacket(payload, payload.length, localhost, port));
            // Đợi relay đăng ký peer đầu trước khi gửi peer thứ hai.
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (relay.getSnapshot().receivedPackets() < 1 && System.nanoTime() < deadline) Thread.sleep(10);
            second.send(new DatagramPacket(payload, payload.length, localhost, port));
            first.setSoTimeout(2000);
            DatagramPacket received = new DatagramPacket(new byte[4096], 4096);
            first.receive(received);
            assertEquals(new String(payload, StandardCharsets.UTF_8),
                    new String(received.getData(), received.getOffset(), received.getLength(), StandardCharsets.UTF_8));
            // Đăng ký lặp phải giữ nguyên địa chỉ hai peer.
            relay.registerCall(callId);
            first.send(new DatagramPacket(payload, payload.length, localhost, port));
            second.setSoTimeout(2000);
            second.receive(received);
            deadline = System.nanoTime() + 2_000_000_000L;
            while (relay.getSnapshot().sentPackets() < 2 && System.nanoTime() < deadline) Thread.sleep(10);
            AudioRelayServer.Snapshot snapshot = relay.getSnapshot();
            assertEquals(3, snapshot.receivedPackets());
            assertEquals(2, snapshot.sentPackets());
            assertEquals(3L * payload.length, snapshot.receivedBytes());
            assertEquals(2L * payload.length, snapshot.sentBytes());
            assertEquals(0, snapshot.errors());
            relay.removeCall(callId);
            assertEquals(0, relay.getSnapshot().sessions());
        }
    }

    @Test
    void constructionDoesNotReserveUdpPort() throws Exception {
        try (DatagramSocket occupied = new DatagramSocket(0);
             AudioRelayServer relay = new AudioRelayServer(occupied.getLocalPort())) {
            assertFalse(relay.getSnapshot().running());
            assertThrows(SocketException.class, relay::start);
        }
    }
}
