package com.studyconnect.server.network.udp;

import java.net.InetAddress;


public class AudioRelayServer extends UDPServer {

    public AudioRelayServer(int port) {
        this(port, null);
    }

    public AudioRelayServer(int port, InetAddress bindAddress) {
        super(port, bindAddress, 4096, "audio-relay-server");
    }
}
