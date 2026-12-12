package com.studyconnect.server.network.udp;

import java.net.InetAddress;


public class VideoRelayServer extends UDPServer {

    public VideoRelayServer(int port) {
        this(port, null);
    }

    public VideoRelayServer(int port, InetAddress bindAddress) {
        super(port, bindAddress, 65_507, "video-relay-server");
    }
}
