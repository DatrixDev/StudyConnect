package com.studyconnect.server.network.udp;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class VideoRelayServer/* implements AutoCloseable*/ {
//
//    private final DatagramSocket socket;
//    private final Map<String, InetSocketAddress[]> session = new ConcurrentHashMap<>();
//    private volatile boolean running;
//
//    private VideoRelayServer(int port) throws SocketException {
//        socket = new DatagramSocket(port);
//    }
//
//    private void registerCall(String callId) {
//        session.putIfAbsent(callId, new InetSocketAddress[2]);
//    }
//
//    public void removeCall(String callId) {
//        session.remove(callId);
//    }
//
//    public void start() {
//        if (running) return;
//        running = true;
//
//        Thread thread = new Thread(() -> {
//            byte[] buffer = new byte[65507];
//            while (running) {
//                try {
//                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
//                    socket.receive(packet);
//                    forward(packet);
//                } catch (IOException e) {
//                    if (running) {
//                        System.err.println("Video UDP: " + e.getMessage());
//                    }
//                }
//            }
//        }, "Video-relay-server");
//        thread.setDaemon(true);
//        thread.start();
//
//
//    }
//
//    private void forward(DatagramPacket packet) throws IOException {
//        if (packet.getLength() <= 36) return;
//
//        String callId = new String(packet.getData(), packet.getOffset(), 36, StandardCharsets.UTF_8);
//
//        InetSocketAddress[] peers = sessions.get(callId);
//        if (peers == null) return;
//
//        InetSocketAddress sender = new InetSocketAddress(packet.getAddress(), packet.getPort());
//
//        synchronized (peers) {
//            if (peers[0] == null) {
//                peers[0] = sender;
//            } else if (!sender.equals(peers[0]) && peers[1] == null) {
//                peers[1] = sender;
//            }
//
//            InetSocketAddress target = null;
//
//            if (sender.equals(peers[0])) {
//                target = peers[1];
//            } else if (sender.equals(peers[1])) {
//                target = peers[0];
//            }
//
//            if (target != null) {
//                socket.send(new DatagramPacket(packet.getData(), packet.getOffset(), packet.getLength(), target.getAddress(), target.getPort()));
//            }
//        }
//    }
//
//    @Override
//    public void close() throws Exception {
//        running = false;
//        socket.close();
//        session.clear();
//
//    }
}
