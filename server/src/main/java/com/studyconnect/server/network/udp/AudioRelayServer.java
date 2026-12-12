package com.studyconnect.server.network.udp;

import java.net.InetAddress;

/** Relay UDP cho âm thanh PCM; gói nhỏ nên dùng buffer 4 KB. */
public class AudioRelayServer extends UDPServer {

    public AudioRelayServer(int port) {
        this(port, null);
    }

    public AudioRelayServer(int port, InetAddress bindAddress) {
        super(port, bindAddress, 4096, "audio-relay-server");
    }
}
