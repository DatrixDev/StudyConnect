package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.protocol.MediaPacket;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;


public class VideoTransport implements AutoCloseable {
    static final int MAX_WIDTH = 320;
    static final int MAX_HEIGHT = 240;
    static final float JPEG_QUALITY = 0.6f;
    
    static final long FRAME_INTERVAL_MILLIS = 1000 / 15;
    static final long KEEP_ALIVE_MILLIS = 1000;
    private static final long POLL_MILLIS = 15;
    
    private static final int MAX_DECODE_WIDTH = 1280;
    private static final int MAX_DECODE_HEIGHT = 960;

    private final String relayHost;
    private final int relayPort;
    private final byte[] callIdBytes;
    private final MediaCrypto crypto;
    private final Supplier<BufferedImage> frameSource;
    private final Consumer<BufferedImage> frameListener;

    private DatagramSocket socket;
    private InetAddress relayAddress;
    private Thread senderThread;
    private Thread receiverThread;
    private volatile boolean running;
    private boolean closed;
    private int nextFrameId;

    
    public VideoTransport(String relayHost, int relayPort, String callId,
                          Supplier<BufferedImage> frameSource, Consumer<BufferedImage> frameListener) {
        this(relayHost, relayPort, callId, frameSource, frameListener, null);
    }

    /** @param mediaKey khóa mã hóa media do Server cấp; {@code null} khi cuộc gọi không mã hóa */
    public VideoTransport(String relayHost, int relayPort, String callId,
                          Supplier<BufferedImage> frameSource, Consumer<BufferedImage> frameListener,
                          String mediaKey) {
        if (relayHost == null || relayHost.isBlank()) throw new IllegalArgumentException("Địa chỉ Server không hợp lệ");
        if (relayPort <= 0 || relayPort > 65535) throw new IllegalArgumentException("Cổng video không hợp lệ");
        this.relayHost = relayHost;
        this.relayPort = relayPort;
        this.callIdBytes = MediaPacket.callIdBytes(callId);
        this.crypto = MediaCrypto.fromKey(mediaKey);
        this.frameSource = frameSource;
        this.frameListener = frameListener;
    }

    
    public synchronized void start() throws IOException {
        if (closed || running) return;
        relayAddress = InetAddress.getByName(relayHost);
        socket = new DatagramSocket();
        try {
            socket.setReceiveBufferSize(256 * 1024);
        } catch (IOException ignored) {
        }
        running = true;

        senderThread = new Thread(this::sendLoop, "video-sender");
        receiverThread = new Thread(this::receiveLoop, "video-receiver");
        senderThread.setDaemon(true);
        receiverThread.setDaemon(true);
        senderThread.start();
        receiverThread.start();
    }

    public boolean isEncrypted() {
        return crypto != null;
    }

    public synchronized int getLocalPort() {
        return socket == null ? -1 : socket.getLocalPort();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        running = false;
        if (socket != null) socket.close();
        if (senderThread != null) senderThread.interrupt();
    }

    private void sendLoop() {
        long lastFrameAt = 0;
        long lastSentAt = 0;
        while (running) {
            long now = System.currentTimeMillis();
            try {
                BufferedImage image = frameSource != null && now - lastFrameAt >= FRAME_INTERVAL_MILLIS
                        ? frameSource.get()
                        : null;
                if (image != null) {
                    sendFrame(image);
                    lastFrameAt = now;
                    lastSentAt = now;
                } else if (now - lastSentAt >= KEEP_ALIVE_MILLIS) {
                    send(keepAlivePacket(callIdBytes));
                    lastSentAt = now;
                }
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không gửi được video: " + exception.getMessage());
            }

            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void sendFrame(BufferedImage image) throws IOException {
        byte[] jpeg = encodeJpeg(image, MAX_WIDTH, MAX_HEIGHT, JPEG_QUALITY);
        for (byte[] packet : fragment(callIdBytes, nextFrameId++, jpeg)) {
            send(MediaEncryption.sealDirect(crypto, packet, packet.length, MediaCrypto.CHANNEL_VIDEO));
        }
    }

    private void send(byte[] data) throws IOException {
        socket.send(new DatagramPacket(data, data.length, relayAddress, relayPort));
    }

    private void receiveLoop() {
        VideoFrameAssembler assembler = new VideoFrameAssembler(callIdBytes);
        byte[] buffer = new byte[2048];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);

        while (running) {
            try {
                packet.setLength(buffer.length);
                socket.receive(packet);
                if (!relayAddress.equals(packet.getAddress()) || packet.getPort() != relayPort) continue;
                byte[] data = packet.getData();
                int offset = packet.getOffset();
                int length = packet.getLength();
                if (crypto != null) {
                    // Gói giữ kết nối và gói dạng rõ không mở được: bỏ.
                    if (!MediaPacket.hasCallId(data, offset, length, callIdBytes)) continue;
                    byte[] plain = MediaEncryption.openDirect(crypto, data, offset, length, MediaCrypto.CHANNEL_VIDEO);
                    if (plain == null) continue;
                    data = plain;
                    offset = 0;
                    length = plain.length;
                }

                byte[] jpeg = assembler.accept(data, offset, length, System.currentTimeMillis());
                if (jpeg == null) continue;

                BufferedImage image = decodeJpeg(jpeg);
                if (image != null && frameListener != null && running) frameListener.accept(image);
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không nhận được video: " + exception.getMessage());
            }
        }
    }

    
    static byte[] keepAlivePacket(byte[] callIdBytes) {
        byte[] packet = new byte[MediaPacket.CALL_ID_LENGTH + 1];
        System.arraycopy(callIdBytes, 0, packet, 0, MediaPacket.CALL_ID_LENGTH);
        return packet;
    }

    
    static List<byte[]> fragment(byte[] callIdBytes, int frameId, byte[] frame) {
        List<byte[]> packets = new ArrayList<>();
        if (frame == null || frame.length == 0) return packets;
        int chunkCount = (frame.length + MediaPacket.MAX_VIDEO_CHUNK - 1) / MediaPacket.MAX_VIDEO_CHUNK;
        if (chunkCount > MediaPacket.MAX_VIDEO_CHUNKS) return packets;

        for (int index = 0; index < chunkCount; index++) {
            int offset = index * MediaPacket.MAX_VIDEO_CHUNK;
            int length = Math.min(MediaPacket.MAX_VIDEO_CHUNK, frame.length - offset);
            packets.add(MediaPacket.videoChunk(callIdBytes, frameId, index, chunkCount, frame, offset, length));
        }
        return packets;
    }

    
    static byte[] encodeJpeg(BufferedImage source, int maxWidth, int maxHeight, float quality) throws IOException {
        double scale = Math.min(1.0, Math.min(maxWidth / (double) source.getWidth(),
                maxHeight / (double) source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));

        BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(source, 0, 0, width, height, null);
        graphics.dispose();

        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024);
        try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(output);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    
    static BufferedImage decodeJpeg(byte[] jpeg) {
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                if (reader.getWidth(0) > MAX_DECODE_WIDTH || reader.getHeight(0) > MAX_DECODE_HEIGHT) return null;
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }
}
