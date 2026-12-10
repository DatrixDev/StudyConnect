
package com.studyconnect.server.network.udp;

import java.io.IOException;
import java.net.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

public class AudioRelayServer implements AutoCloseable {

    private final int port;
    private volatile DatagramSocket socket;
    private final LongAdder receivedPackets = new LongAdder();
    private final LongAdder sentPackets = new LongAdder();
    private final LongAdder receivedBytes = new LongAdder();
    private final LongAdder sentBytes = new LongAdder();
    private final LongAdder errors = new LongAdder();
    private boolean closed;
    private final Map<String, InetSocketAddress[]> sessions =
            new ConcurrentHashMap<>();

    private volatile boolean running;

    public AudioRelayServer(int port) throws SocketException {
        if (port < 0 || port > 65535) throw new IllegalArgumentException("UDP port không hợp lệ");
        this.port = port;
    }

    public void registerCall(String callId) {
        sessions.putIfAbsent(callId, new InetSocketAddress[2]);
    }

    public void removeCall(String callId) {
        sessions.remove(callId);
    }

    public synchronized void start() throws SocketException {
        if (running) return;
        if (closed) throw new SocketException("UDP Relay đã đóng");
        socket = new DatagramSocket(port);
        running = true;

        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[4096];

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
                        System.err.println(e.getMessage());
                    }
                }
            }
        }, "audio-relay-server");

        thread.setDaemon(true);
        thread.start();
    }

    private void processPacket(DatagramPacket packet)
            throws IOException {

        byte[] data = packet.getData();
        int length = packet.getLength();

        if (length < 37) return;

        String callId = new String(
                data,
                packet.getOffset(),
                36,
                java.nio.charset.StandardCharsets.UTF_8
        );

        InetSocketAddress[] peers = sessions.get(callId);
        if (peers == null) return;

        InetSocketAddress sender = new InetSocketAddress(
                packet.getAddress(),
                packet.getPort()
        );

        synchronized (peers) {
            if (peers[0] == null) {
                peers[0] = sender;
            } else if (!peers[0].equals(sender) && peers[1] == null) {
                peers[1] = sender;
            }

            InetSocketAddress target = null;

            if (sender.equals(peers[0])) {
                target = peers[1];
            } else if (sender.equals(peers[1])) {
                target = peers[0];
            }

            if (target != null) {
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
    }

    @Override
    public synchronized void close() {
        closed = true;
        running = false;
        if (socket != null) socket.close();
        sessions.clear();
    }

    public Snapshot getSnapshot() {
        DatagramSocket current = socket;
        return new Snapshot(running, current == null ? port : current.getLocalPort(),
                receivedPackets.sum(), sentPackets.sum(), receivedBytes.sum(), sentBytes.sum(),
                sessions.size(), errors.sum());
    }

    public record Snapshot(boolean running, int port, long receivedPackets, long sentPackets,
                           long receivedBytes, long sentBytes, int sessions, long errors) {
    }
}
