package com.studyconnect.server.network.udp;

import com.studyconnect.common.protocol.MediaPacket;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Relay UDP chuyển tiếp gói giữa hai thành viên của một cuộc gọi.
 * Gói bắt đầu bằng callId 36 byte; Server không giải mã phần dữ liệu media.
 */
public class UDPServer implements AutoCloseable {
    private final int port;
    private final InetAddress bindAddress;
    private final int bufferSize;
    private final String threadName;
    private volatile DatagramSocket socket;
    private final LongAdder receivedPackets = new LongAdder();
    private final LongAdder sentPackets = new LongAdder();
    private final LongAdder receivedBytes = new LongAdder();
    private final LongAdder sentBytes = new LongAdder();
    private final LongAdder droppedPackets = new LongAdder();
    private final LongAdder errors = new LongAdder();
    private boolean closed;
    private final Map<String, RelaySession> sessions = new ConcurrentHashMap<>();

    private volatile boolean running;

    protected UDPServer(int port, InetAddress bindAddress, int bufferSize, String threadName) {
        if (port < 0 || port > 65535) throw new IllegalArgumentException("UDP port không hợp lệ");
        this.port = port;
        this.bindAddress = bindAddress;
        this.bufferSize = bufferSize;
        this.threadName = threadName;
    }

    public void registerCall(String callId) {
        registerCall(callId, Set.of());
    }

    /**
     * Đăng ký phiên relay. Nếu allowedHosts không rỗng, chỉ chấp nhận gói từ IP
     * của các kết nối TCP đã xác thực của hai người tham gia.
     */
    public void registerCall(String callId, Set<InetAddress> allowedHosts) {
        if (callId == null || callId.length() != MediaPacket.CALL_ID_LENGTH) return;
        sessions.putIfAbsent(callId, new RelaySession(Set.copyOf(allowedHosts == null ? Set.of() : allowedHosts)));
    }

    public void removeCall(String callId) {
        if (callId != null) sessions.remove(callId);
    }

    public synchronized void start() throws SocketException {
        if (running) return;
        if (closed) throw new SocketException("UDP Relay đã đóng");
        socket = bindAddress == null ? new DatagramSocket(port) : new DatagramSocket(port, bindAddress);
        running = true;

        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[bufferSize];

            while (running) {
                try {
                    DatagramPacket packet =
                            new DatagramPacket(buffer, buffer.length);

                    socket.receive(packet);
                    receivedPackets.increment();
                    receivedBytes.add(packet.getLength());

                    processPacket(packet);

                } catch (IOException e) {
                    if (running) {
                        errors.increment();
                        System.err.println(threadName + ": " + e.getMessage());
                    }
                }
            }
        }, threadName);

        thread.setDaemon(true);
        thread.start();
    }

    private void processPacket(DatagramPacket packet)
            throws IOException {

        byte[] data = packet.getData();
        int length = packet.getLength();

        if (length <= MediaPacket.CALL_ID_LENGTH) {
            droppedPackets.increment();
            return;
        }

        String callId = new String(
                data,
                packet.getOffset(),
                MediaPacket.CALL_ID_LENGTH,
                StandardCharsets.UTF_8
        );

        RelaySession session = sessions.get(callId);
        if (session == null) {
            droppedPackets.increment();
            return;
        }

        if (!session.allowedHosts().isEmpty()
                && !session.allowedHosts().contains(packet.getAddress())) {
            droppedPackets.increment();
            return;
        }

        InetSocketAddress sender = new InetSocketAddress(
                packet.getAddress(),
                packet.getPort()
        );

        InetSocketAddress[] peers = session.peers();
        synchronized (peers) {
            if (peers[0] == null) {
                peers[0] = sender;
            } else if (!peers[0].equals(sender) && peers[1] == null) {
                peers[1] = sender;
            }

            InetSocketAddress target = null;

            if (sender.equals(peers[0])) {
                target = peers[1];
                session.touch(0);
            } else if (sender.equals(peers[1])) {
                target = peers[0];
                session.touch(1);
            }

            if (target == null) {
                droppedPackets.increment();
                return;
            }
            socket.send(new DatagramPacket(
                    data,
                    packet.getOffset(),
                    length,
                    target.getAddress(),
                    target.getPort()
            ));
            sentPackets.increment();
            sentBytes.add(length);
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        running = false;
        if (socket != null) socket.close();
        sessions.clear();
    }

    /**
     * Thời điểm gần nhất mà CẢ HAI bên đều đã gửi gói (lấy bên im lặng lâu hơn);
     * 0 nếu một bên chưa gửi gói nào. Nhờ đó một bên mất kết nối media không bị
     * che bởi bên còn lại vẫn gửi đều.
     */
    public long getLastPacketAt(String callId) {
        RelaySession session = callId == null ? null : sessions.get(callId);
        return session == null ? 0L : session.lastBothSeenAt();
    }

    public Snapshot getSnapshot() {
        DatagramSocket current = socket;
        return new Snapshot(running, current == null ? port : current.getLocalPort(),
                receivedPackets.sum(), sentPackets.sum(), receivedBytes.sum(), sentBytes.sum(),
                sessions.size(), errors.sum(), droppedPackets.sum());
    }

    public record Snapshot(boolean running, int port, long receivedPackets, long sentPackets,
                           long receivedBytes, long sentBytes, int sessions, long errors,
                           long droppedPackets) {
    }

    private static final class RelaySession {
        private final InetSocketAddress[] peers = new InetSocketAddress[2];
        private final Set<InetAddress> allowedHosts;
        private final long[] lastSeen = new long[2];

        private RelaySession(Set<InetAddress> allowedHosts) {
            this.allowedHosts = allowedHosts;
        }

        InetSocketAddress[] peers() { return peers; }
        Set<InetAddress> allowedHosts() { return allowedHosts; }
        void touch(int peer) {
            synchronized (lastSeen) {
                lastSeen[peer] = System.currentTimeMillis();
            }
        }

        long lastBothSeenAt() {
            synchronized (lastSeen) {
                return Math.min(lastSeen[0], lastSeen[1]);
            }
        }
    }
}
