package com.studyconnect.server.network.udp;

import com.studyconnect.common.protocol.MediaPacket;
import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VideoRelayServerTest {
    @Test
    void relaysVideoChunksBetweenTwoPeersWithoutChangingPayload() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (VideoRelayServer relay = new VideoRelayServer(0, loopback);
             DatagramSocket first = new DatagramSocket(0, loopback);
             DatagramSocket second = new DatagramSocket(0, loopback)) {
            relay.start();
            String callId = UUID.randomUUID().toString();
            relay.registerCall(callId, Set.of(loopback));
            byte[] callIdBytes = MediaPacket.callIdBytes(callId);
            int port = relay.getSnapshot().port();
            second.setSoTimeout(2000);

            send(second, MediaPacket.videoChunk(callIdBytes, 0, 0, 1, new byte[1], 0, 1), loopback, port);
            byte[] frame = new byte[MediaPacket.MAX_VIDEO_CHUNK];
            Arrays.fill(frame, (byte) 7);
            byte[] chunk = MediaPacket.videoChunk(callIdBytes, 9, 1, 3, frame, 0, frame.length);
            send(first, chunk, loopback, port);

            byte[] buffer = new byte[2048];
            DatagramPacket received = new DatagramPacket(buffer, buffer.length);
            second.receive(received);
            MediaPacket.VideoChunk parsed = MediaPacket.readVideoChunk(
                    received.getData(), received.getOffset(), received.getLength());
            assertNotNull(parsed);
            assertEquals(9, parsed.frameId());
            assertEquals(1, parsed.chunkIndex());
            assertEquals(3, parsed.chunkCount());
            assertArrayEquals(frame, parsed.payload());
            assertTrue(relay.getLastPacketAt(callId) > 0);
        }
    }

    @Test
    void mediaActivityRequiresPacketsFromBothSides() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (VideoRelayServer relay = new VideoRelayServer(0, loopback);
             DatagramSocket talking = new DatagramSocket(0, loopback);
             DatagramSocket silent = new DatagramSocket(0, loopback)) {
            relay.start();
            String callId = UUID.randomUUID().toString();
            relay.registerCall(callId, Set.of(loopback));
            byte[] callIdBytes = MediaPacket.callIdBytes(callId);
            int port = relay.getSnapshot().port();

            send(silent, MediaPacket.videoChunk(callIdBytes, 0, 0, 1, new byte[1], 0, 1), loopback, port);
            long deadline = System.currentTimeMillis() + 2000;
            while (relay.getSnapshot().receivedPackets() < 1 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            long silentSince = System.currentTimeMillis();
            Thread.sleep(20);
            for (int i = 0; i < 3; i++) {
                send(talking, MediaPacket.videoChunk(callIdBytes, i, 0, 1, new byte[1], 0, 1), loopback, port);
            }
            while (relay.getSnapshot().receivedPackets() < 4 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }

            long last = relay.getLastPacketAt(callId);
            assertTrue(last > 0 && last <= silentSince, "last=" + last + ", silentSince=" + silentSince);
        }
    }

    @Test
    void dropsPacketsFromUnknownCallOrHost() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (VideoRelayServer relay = new VideoRelayServer(0, loopback);
             DatagramSocket peer = new DatagramSocket(0, loopback)) {
            relay.start();
            String allowedCall = UUID.randomUUID().toString();
            relay.registerCall(allowedCall, Set.of(InetAddress.getByName("192.0.2.10")));
            int port = relay.getSnapshot().port();
            peer.setSoTimeout(300);

            send(peer, MediaPacket.videoChunk(MediaPacket.callIdBytes(UUID.randomUUID().toString()),
                    1, 0, 1, new byte[4], 0, 4), loopback, port);
            send(peer, MediaPacket.videoChunk(MediaPacket.callIdBytes(allowedCall),
                    1, 0, 1, new byte[4], 0, 4), loopback, port);

            long deadline = System.currentTimeMillis() + 2000;
            while (relay.getSnapshot().droppedPackets() < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(2, relay.getSnapshot().droppedPackets());
            assertEquals(0, relay.getSnapshot().sentPackets());
            assertEquals(0, relay.getLastPacketAt(allowedCall));
            assertThrows(SocketTimeoutException.class,
                    () -> peer.receive(new DatagramPacket(new byte[64], 64)));
        }
    }

    @Test
    void rejectsMalformedVideoChunks() {
        byte[] callId = MediaPacket.callIdBytes(UUID.randomUUID().toString());
        byte[] chunk = MediaPacket.videoChunk(callId, 1, 0, 1, new byte[10], 0, 10);
        assertNull(MediaPacket.readVideoChunk(chunk, 0, MediaPacket.VIDEO_HEADER_LENGTH - 1));
        chunk[MediaPacket.CALL_ID_LENGTH + 4] = 0;
        chunk[MediaPacket.CALL_ID_LENGTH + 5] = 5; // chunkIndex 5 >= chunkCount 1
        assertNull(MediaPacket.readVideoChunk(chunk, 0, chunk.length));
    }

    private static void send(DatagramSocket socket, byte[] data, InetAddress host, int port) throws Exception {
        socket.send(new DatagramPacket(data, data.length, host, port));
    }
}
