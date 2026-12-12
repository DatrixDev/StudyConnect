package com.studyconnect.server.network.udp;

import java.net.InetAddress;

/**
 * Relay UDP cho các mảnh khung hình video (JPEG).
 * Client tự chia/ghép frame theo MediaPacket; buffer đủ cho datagram UDP lớn nhất.
 */
public class VideoRelayServer extends UDPServer {

    public VideoRelayServer(int port) {
        this(port, null);
    }

    public VideoRelayServer(int port, InetAddress bindAddress) {
        super(port, bindAddress, 65_507, "video-relay-server");
    }
}
