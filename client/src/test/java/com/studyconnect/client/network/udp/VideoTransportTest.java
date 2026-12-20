package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.MediaPacket;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VideoTransportTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    @Test
    void encodesJpegScaledToFitKeepingAspectRatio() throws Exception {
        BufferedImage vga = VideoTransport.decodeJpeg(VideoTransport.encodeJpeg(
                testImage(640, 480), VideoTransport.MAX_WIDTH, VideoTransport.MAX_HEIGHT, VideoTransport.JPEG_QUALITY));
        assertNotNull(vga);
        assertEquals(320, vga.getWidth());
        assertEquals(240, vga.getHeight());

        BufferedImage wide = VideoTransport.decodeJpeg(VideoTransport.encodeJpeg(
                testImage(1280, 720), VideoTransport.MAX_WIDTH, VideoTransport.MAX_HEIGHT, VideoTransport.JPEG_QUALITY));
        assertNotNull(wide);
        assertEquals(320, wide.getWidth());
        assertEquals(180, wide.getHeight());

        byte[] small = VideoTransport.encodeJpeg(testImage(160, 120), 320, 240, 0.6f);
        assertEquals(160, VideoTransport.decodeJpeg(small).getWidth(), "không phóng to ảnh nhỏ");
        assertTrue(VideoTransport.fragment(MediaPacket.callIdBytes(UUID.randomUUID().toString()), 0, small).size() > 0);
    }

    @Test
    void decodeRejectsCorruptData() {
        assertNull(VideoTransport.decodeJpeg(new byte[]{1, 2, 3, 4, 5}));
        assertNull(VideoTransport.decodeJpeg(new byte[0]));
    }

    @Test
    void sendsFramesThroughRelayAndReceiverDecodesThem() throws Exception {
        String callId = UUID.randomUUID().toString();
        BufferedImage source = testImage(640, 480);
        BlockingQueue<BufferedImage> receivedBySecond = new LinkedBlockingQueue<>();
        AtomicInteger receivedByFirst = new AtomicInteger();

        try (FakeRelay relay = new FakeRelay();
             VideoTransport first = new VideoTransport("127.0.0.1", relay.port(), callId,
                     () -> source, image -> receivedByFirst.incrementAndGet());
             VideoTransport second = new VideoTransport("127.0.0.1", relay.port(), callId,
                     () -> null, receivedBySecond::add)) {
            relay.start();
            second.start(); // chỉ gửi gói giữ kết nối để relay biết địa chỉ
            first.start();

            BufferedImage image = receivedBySecond.poll(5, TimeUnit.SECONDS);
            assertNotNull(image, "bên nhận phải nhận được frame qua relay");
            assertEquals(320, image.getWidth());
            assertEquals(240, image.getHeight());
            assertTrue(relay.forwarded() > 1);
            assertEquals(0, receivedByFirst.get(), "gói giữ kết nối không được hiện thành frame");
        }
    }

    @Test
    void encryptedCallDeliversFramesOnlyToHolderOfTheCallKey() throws Exception {
        String callId = UUID.randomUUID().toString();
        String key = com.studyconnect.common.protocol.MediaCrypto.newKey();
        BufferedImage source = testImage(640, 480);
        BlockingQueue<BufferedImage> withKey = new LinkedBlockingQueue<>();
        BlockingQueue<BufferedImage> wrongKey = new LinkedBlockingQueue<>();

        try (FakeRelay relay = new FakeRelay();
             VideoTransport sender = new VideoTransport("127.0.0.1", relay.port(), callId,
                     () -> source, image -> { }, key);
             VideoTransport receiver = new VideoTransport("127.0.0.1", relay.port(), callId,
                     () -> null, withKey::add, key)) {
            assertTrue(sender.isEncrypted());
            relay.start();
            receiver.start();
            sender.start();
            BufferedImage image = withKey.poll(5, TimeUnit.SECONDS);
            assertNotNull(image, "Bên có khóa giải mã và hiện được frame");
            assertEquals(320, image.getWidth());
        }

        try (FakeRelay relay = new FakeRelay();
             VideoTransport sender = new VideoTransport("127.0.0.1", relay.port(), callId,
                     () -> source, image -> { }, key);
             VideoTransport eavesdropper = new VideoTransport("127.0.0.1", relay.port(), callId,
                     () -> null, wrongKey::add, com.studyconnect.common.protocol.MediaCrypto.newKey())) {
            relay.start();
            eavesdropper.start();
            sender.start();
            assertNull(wrongKey.poll(1500, TimeUnit.MILLISECONDS), "Sai khóa thì không hiện được hình");
            assertTrue(relay.forwarded() > 1, "Gói vẫn đi qua relay, chỉ là không giải mã được");
        }
    }

    @Test
    void ignoresPacketsThatDoNotComeFromRelay() throws Exception {
        String callId = UUID.randomUUID().toString();
        BlockingQueue<BufferedImage> received = new LinkedBlockingQueue<>();

        try (DatagramSocket relay = new DatagramSocket(0, LOOPBACK);
             DatagramSocket stranger = new DatagramSocket(0, LOOPBACK);
             VideoTransport transport = new VideoTransport("127.0.0.1", relay.getLocalPort(), callId,
                     () -> null, received::add)) {
            transport.start();
            relay.setSoTimeout(2000);
            DatagramPacket keepAlive = new DatagramPacket(new byte[2048], 2048);
            relay.receive(keepAlive);
            assertEquals(MediaPacket.CALL_ID_LENGTH + 1, keepAlive.getLength());
            assertTrue(MediaPacket.hasCallId(keepAlive.getData(), 0, keepAlive.getLength(),
                    MediaPacket.callIdBytes(callId)));

            byte[] jpeg = VideoTransport.encodeJpeg(testImage(64, 48), 320, 240, 0.6f);
            byte[] packet = VideoTransport.fragment(MediaPacket.callIdBytes(callId), 1, jpeg).get(0);
            stranger.send(new DatagramPacket(packet, packet.length, LOOPBACK, transport.getLocalPort()));
            assertNull(received.poll(500, TimeUnit.MILLISECONDS), "gói không đến từ relay phải bị bỏ");

            relay.send(new DatagramPacket(packet, packet.length, keepAlive.getSocketAddress()));
            assertNotNull(received.poll(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void closeIsIdempotentAndStopsSending() throws Exception {
        try (DatagramSocket relay = new DatagramSocket(0, LOOPBACK)) {
            VideoTransport transport = new VideoTransport("127.0.0.1", relay.getLocalPort(),
                    UUID.randomUUID().toString(), () -> null, image -> { });
            transport.start();
            relay.setSoTimeout(2000);
            relay.receive(new DatagramPacket(new byte[2048], 2048));

            transport.close();
            transport.close();
            transport.start(); // không mở lại sau khi đã đóng

            relay.setSoTimeout((int) (VideoTransport.KEEP_ALIVE_MILLIS * 2));
            assertThrows(SocketTimeoutException.class,
                    () -> relay.receive(new DatagramPacket(new byte[2048], 2048)));
        }
    }

    @Test
    void rejectsInvalidSettings() {
        String callId = UUID.randomUUID().toString();
        assertThrows(IllegalArgumentException.class,
                () -> new VideoTransport("127.0.0.1", 0, callId, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new VideoTransport("127.0.0.1", 70000, callId, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new VideoTransport("127.0.0.1", 5000, "not-a-call-id", null, null));
    }

    private static BufferedImage testImage(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setPaint(new GradientPaint(0, 0, Color.BLUE, width, height, Color.ORANGE));
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        return image;
    }


    private static final class FakeRelay implements AutoCloseable {
        private final DatagramSocket socket = new DatagramSocket(0, LOOPBACK);
        private final InetSocketAddress[] peers = new InetSocketAddress[2];
        private final AtomicInteger forwarded = new AtomicInteger();
        private final Thread thread = new Thread(this::run, "fake-video-relay");

        FakeRelay() throws SocketException {
        }

        int port() {
            return socket.getLocalPort();
        }

        int forwarded() {
            return forwarded.get();
        }

        void start() {
            thread.setDaemon(true);
            thread.start();
        }

        private void run() {
            byte[] buffer = new byte[2048];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    InetSocketAddress sender = (InetSocketAddress) packet.getSocketAddress();
                    if (peers[0] == null) peers[0] = sender;
                    else if (!peers[0].equals(sender) && peers[1] == null) peers[1] = sender;

                    InetSocketAddress target = sender.equals(peers[0]) ? peers[1]
                            : sender.equals(peers[1]) ? peers[0] : null;
                    if (target == null) continue;
                    socket.send(new DatagramPacket(packet.getData(), packet.getOffset(), packet.getLength(), target));
                    forwarded.incrementAndGet();
                } catch (java.io.IOException exception) {
                }
            }
        }

        @Override
        public void close() {
            socket.close();
        }
    }
}
