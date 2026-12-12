package com.studyconnect.client.network.udp;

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

/**
 * Gửi/nhận video qua relay UDP của Server.
 * Mỗi frame được nén JPEG, chia thành các mảnh theo MediaPacket
 * (callId 36 byte, frameId int, chunkIndex short, chunkCount short, dữ liệu ≤ 1200 byte).
 * Khi không có hình để gửi (camera tắt/lỗi) vẫn gửi gói giữ kết nối để relay biết địa chỉ UDP của mình.
 */
public class VideoTransport implements AutoCloseable {
    static final int MAX_WIDTH = 320;
    static final int MAX_HEIGHT = 240;
    static final float JPEG_QUALITY = 0.6f;
    /** Tối đa 15 frame/giây; camera chụp khoảng 12 frame/giây. */
    static final long FRAME_INTERVAL_MILLIS = 1000 / 15;
    static final long KEEP_ALIVE_MILLIS = 1000;
    private static final long POLL_MILLIS = 15;
    /** Frame nhận về lớn hơn mức này bị bỏ để tránh giải nén ảnh khổng lồ. */
    private static final int MAX_DECODE_WIDTH = 1280;
    private static final int MAX_DECODE_HEIGHT = 960;

    private final String relayHost;
    private final int relayPort;
    private final byte[] callIdBytes;
    private final Supplier<BufferedImage> frameSource;
    private final Consumer<BufferedImage> frameListener;

    private DatagramSocket socket;
    private InetAddress relayAddress;
    private Thread senderThread;
    private Thread receiverThread;
    private volatile boolean running;
    private boolean closed;
    private int nextFrameId;

    /**
     * @param frameSource   trả về ảnh cần gửi, null nếu hiện không có (gọi trên luồng gửi)
     * @param frameListener nhận ảnh của đối phương (gọi trên luồng nhận, không phải EDT)
     */
    public VideoTransport(String relayHost, int relayPort, String callId,
                          Supplier<BufferedImage> frameSource, Consumer<BufferedImage> frameListener) {
        if (relayHost == null || relayHost.isBlank()) throw new IllegalArgumentException("Địa chỉ Server không hợp lệ");
        if (relayPort <= 0 || relayPort > 65535) throw new IllegalArgumentException("Cổng video không hợp lệ");
        this.relayHost = relayHost;
        this.relayPort = relayPort;
        this.callIdBytes = MediaPacket.callIdBytes(callId);
        this.frameSource = frameSource;
        this.frameListener = frameListener;
    }

    /** Mở socket và chạy luồng gửi/nhận. Có thể phân giải DNS nên không gọi trên EDT. */
    public synchronized void start() throws IOException {
        if (closed || running) return;
        relayAddress = InetAddress.getByName(relayHost);
        socket = new DatagramSocket();
        try {
            socket.setReceiveBufferSize(256 * 1024);
        } catch (IOException ignored) {
            // Chỉ là gợi ý cho hệ điều hành.
        }
        running = true;

        senderThread = new Thread(this::sendLoop, "video-sender");
        receiverThread = new Thread(this::receiveLoop, "video-receiver");
        senderThread.setDaemon(true);
        receiverThread.setDaemon(true);
        senderThread.start();
        receiverThread.start();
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
                // Chỉ lấy ảnh khi đã đủ khoảng cách giữa hai frame để giới hạn tốc độ gửi.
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
            send(packet);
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

                byte[] jpeg = assembler.accept(packet.getData(), packet.getOffset(), packet.getLength(),
                        System.currentTimeMillis());
                if (jpeg == null) continue;

                BufferedImage image = decodeJpeg(jpeg);
                if (image != null && frameListener != null && running) frameListener.accept(image);
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không nhận được video: " + exception.getMessage());
            }
        }
    }

    /** Gói giữ kết nối: callId + 1 byte, relay chuyển tiếp nhưng bên nhận bỏ qua vì không đủ header video. */
    static byte[] keepAlivePacket(byte[] callIdBytes) {
        byte[] packet = new byte[MediaPacket.CALL_ID_LENGTH + 1];
        System.arraycopy(callIdBytes, 0, packet, 0, MediaPacket.CALL_ID_LENGTH);
        return packet;
    }

    /** Chia frame thành các gói ≤ MAX_VIDEO_CHUNK byte dữ liệu; frame rỗng hoặc quá 256 mảnh trả về danh sách rỗng. */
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

    /** Thu nhỏ (giữ tỉ lệ) để vừa khung maxWidth x maxHeight rồi nén JPEG. */
    static byte[] encodeJpeg(BufferedImage source, int maxWidth, int maxHeight, float quality) throws IOException {
        double scale = Math.min(1.0, Math.min(maxWidth / (double) source.getWidth(),
                maxHeight / (double) source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));

        // JPEG không có kênh alpha nên luôn vẽ lại sang ảnh RGB.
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

    /** Giải nén JPEG; dữ liệu hỏng hoặc ảnh quá lớn trả về null. */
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
