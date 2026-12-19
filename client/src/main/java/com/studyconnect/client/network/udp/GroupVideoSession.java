package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;


public class GroupVideoSession implements AutoCloseable {
    static final int MAX_WIDTH = 240;
    static final int MAX_HEIGHT = 180;
    static final float JPEG_QUALITY = 0.55f;
    static final long FRAME_INTERVAL_MILLIS = 125;
    static final long KEEP_ALIVE_MILLIS = 2000;
    private static final long POLL_MILLIS = 20;

    private final String relayHost;
    private final int relayPort;
    private final long mediaToken;
    private final Supplier<BufferedImage> frameSource;
    private final BiConsumer<Long, BufferedImage> frameListener;
    private final GroupVideoAssembler assembler;

    private DatagramSocket socket;
    private InetAddress relayAddress;
    private Thread senderThread;
    private Thread receiverThread;
    private volatile boolean running;
    private volatile boolean sendingEnabled = true;
    private boolean closed;
    private int seq;
    private int nextFrameId;


    public GroupVideoSession(String relayHost, int relayPort, long mediaToken, long selfUserId, int maxSenders,
                             Supplier<BufferedImage> frameSource, BiConsumer<Long, BufferedImage> frameListener) {
        if (relayHost == null || relayHost.isBlank()) throw new IllegalArgumentException("Địa chỉ Server không hợp lệ");
        if (relayPort <= 0 || relayPort > 65535) throw new IllegalArgumentException("Cổng video không hợp lệ");
        if (mediaToken == 0) throw new IllegalArgumentException("Thiếu mã media của cuộc gọi");
        this.relayHost = relayHost;
        this.relayPort = relayPort;
        this.mediaToken = mediaToken;
        this.frameSource = frameSource;
        this.frameListener = frameListener;
        this.assembler = new GroupVideoAssembler(selfUserId, maxSenders);
    }

    public synchronized void start() throws IOException {
        if (closed || running) return;
        relayAddress = InetAddress.getByName(relayHost);
        socket = new DatagramSocket();
        try {
            socket.setReceiveBufferSize(512 * 1024);
        } catch (IOException ignored) {

        }
        running = true;
        senderThread = new Thread(this::sendLoop, "group-video-sender");
        receiverThread = new Thread(this::receiveLoop, "group-video-receiver");
        senderThread.setDaemon(true);
        receiverThread.setDaemon(true);
        senderThread.start();
        receiverThread.start();
    }


    public void setSendingEnabled(boolean enabled) {
        sendingEnabled = enabled;
    }

    public synchronized void removeSender(long userId) {
        assembler.removeSender(userId);
    }

    private void sendLoop() {
        long lastFrameAt = 0;
        long lastSentAt = 0;
        while (running) {
            long now = System.currentTimeMillis();
            try {
                BufferedImage image = sendingEnabled && frameSource != null && now - lastFrameAt >= FRAME_INTERVAL_MILLIS
                        ? frameSource.get() : null;
                if (image != null) {
                    byte[] jpeg = VideoTransport.encodeJpeg(image, MAX_WIDTH, MAX_HEIGHT, JPEG_QUALITY);
                    for (byte[] packet : fragment(mediaToken, seq, nextFrameId++, jpeg)) {
                        send(packet);
                        seq++;
                    }
                    lastFrameAt = now;
                    lastSentAt = now;
                } else if (now - lastSentAt >= KEEP_ALIVE_MILLIS) {
                    send(GroupMediaPacket.keepAlive(mediaToken, seq++));
                    lastSentAt = now;
                }
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không gửi được video nhóm: " + exception.getMessage());
            }
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void send(byte[] data) throws IOException {
        DatagramSocket current = socket;
        if (current != null) current.send(new DatagramPacket(data, data.length, relayAddress, relayPort));
    }

    private void receiveLoop() {
        DatagramSocket current = socket;
        byte[] buffer = new byte[GroupMediaPacket.MAX_PACKET_LENGTH + 16];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        while (running) {
            try {
                packet.setLength(buffer.length);
                current.receive(packet);
                if (!relayAddress.equals(packet.getAddress()) || packet.getPort() != relayPort) continue;
                GroupVideoAssembler.Frame frame;
                synchronized (this) {
                    frame = assembler.accept(packet.getData(), packet.getOffset(), packet.getLength(),
                            System.currentTimeMillis());
                }
                if (frame == null) continue;
                BufferedImage image = VideoTransport.decodeJpeg(frame.jpeg());
                if (image != null && frameListener != null && running) frameListener.accept(frame.senderId(), image);
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không nhận được video nhóm: " + exception.getMessage());
            }
        }
    }


    static List<byte[]> fragment(long token, int firstSeq, int frameId, byte[] frame) {
        List<byte[]> packets = new ArrayList<>();
        if (frame == null || frame.length == 0) return packets;
        int chunkCount = (frame.length + GroupMediaPacket.MAX_VIDEO_CHUNK - 1) / GroupMediaPacket.MAX_VIDEO_CHUNK;
        if (chunkCount > GroupMediaPacket.MAX_VIDEO_CHUNKS) return packets;
        for (int index = 0; index < chunkCount; index++) {
            int offset = index * GroupMediaPacket.MAX_VIDEO_CHUNK;
            int length = Math.min(GroupMediaPacket.MAX_VIDEO_CHUNK, frame.length - offset);
            packets.add(GroupMediaPacket.videoChunk(token, firstSeq + index, frameId, index, chunkCount,
                    frame, offset, length));
        }
        return packets;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        running = false;
        if (socket != null) socket.close();
        if (senderThread != null) senderThread.interrupt();
        socket = null;
    }
}
