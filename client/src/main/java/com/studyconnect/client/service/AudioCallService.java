
package com.studyconnect.client.service;

import javax.sound.sampled.*;
import java.io.IOException;
import java.net.*;

public class AudioCallService implements AutoCloseable {

    private static final AudioFormat FORMAT =
            new AudioFormat(16000, 16, 1, true, false);

    private DatagramSocket socket;
    private TargetDataLine microphone;
    private SourceDataLine speaker;
    private Thread senderThread;
    private Thread receiverThread;

    private volatile boolean running;
    private volatile boolean micEnabled = true;

    public synchronized void start(
            int localPort,
            String remoteIp,
            int remotePort
    ) throws Exception {
        if (running) return;

        InetAddress remoteAddress = InetAddress.getByName(remoteIp);

        socket = new DatagramSocket(localPort);

        try {
            microphone = AudioSystem.getTargetDataLine(FORMAT);
            speaker = AudioSystem.getSourceDataLine(FORMAT);

            microphone.open(FORMAT);
            speaker.open(FORMAT);

            microphone.start();
            speaker.start();

            running = true;

            senderThread = new Thread(() -> {
                byte[] buffer = new byte[640];

                while (running) {
                    int length = microphone.read(buffer, 0, buffer.length);

                    if (length > 0 && micEnabled) {
                        try {
                            socket.send(new DatagramPacket(
                                    buffer,
                                    length,
                                    remoteAddress,
                                    remotePort
                            ));
                        } catch (IOException e) {
                            if (running) {
                                System.err.println(e.getMessage());
                            }
                        }
                    }
                }
            }, "audio-sender");

            receiverThread = new Thread(() -> {
                byte[] buffer = new byte[2048];

                while (running) {
                    try {
                        DatagramPacket packet =
                                new DatagramPacket(buffer, buffer.length);

                        socket.receive(packet);

                        if (packet.getAddress().equals(remoteAddress)
                                && packet.getPort() == remotePort) {
                            speaker.write(
                                    packet.getData(),
                                    packet.getOffset(),
                                    packet.getLength()
                            );
                        }
                    } catch (IOException e) {
                        if (running) {
                            System.err.println(e.getMessage());
                        }
                    }
                }
            }, "audio-receiver");

            senderThread.setDaemon(true);
            receiverThread.setDaemon(true);

            senderThread.start();
            receiverThread.start();

        } catch (Exception e) {
            close();
            throw e;
        }
    }

    public void setMicEnabled(boolean enabled) {
        micEnabled = enabled;
    }

    @Override
    public synchronized void close() {
        running = false;

        if (socket != null) socket.close();
        if (microphone != null) {
            microphone.stop();
            microphone.close();
        }
        if (speaker != null) {
            speaker.stop();
            speaker.close();
        }

        socket = null;
        microphone = null;
        speaker = null;
    }
}
