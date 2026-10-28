
package com.studyconnect.client.service;

import javax.sound.sampled.*;
import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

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
            String serverIp,
            int serverPort,
            String callId
    ) throws Exception {
        if (running) return;

        byte[] callIdBytes = uuidBytes(callId);
        InetAddress serverAddress = InetAddress.getByName(serverIp);

        socket = new DatagramSocket();

        try {
            microphone = AudioSystem.getTargetDataLine(FORMAT);
            speaker = AudioSystem.getSourceDataLine(FORMAT);

            microphone.open(FORMAT);
            speaker.open(FORMAT);

            microphone.start();
            speaker.start();

            running = true;

            senderThread = new Thread(() -> {
                byte[] audio = new byte[640];
                byte[] packetData = new byte[36 + audio.length];

                System.arraycopy(callIdBytes, 0, packetData, 0, 36);

                while (running) {
                    int length = microphone.read(
                            audio, 0, audio.length
                    );

                    if (length <= 0) continue;

                    if (!micEnabled) {
                        java.util.Arrays.fill(audio, 0, length, (byte) 0);
                    }

                    System.arraycopy(
                            audio, 0, packetData, 36, length
                    );

                    try {
                        socket.send(new DatagramPacket(
                                packetData,
                                36 + length,
                                serverAddress,
                                serverPort
                        ));
                    } catch (IOException e) {
                        if (running) {
                            System.err.println(e.getMessage());
                        }
                    }
                }
            }, "audio-sender");

            receiverThread = new Thread(() -> {
                byte[] buffer = new byte[4096];

                while (running) {
                    try {
                        DatagramPacket packet =
                                new DatagramPacket(buffer, buffer.length);

                        socket.receive(packet);

                        if (!packet.getAddress().equals(serverAddress)
                                || packet.getPort() != serverPort
                                || packet.getLength() <= 36) {
                            continue;
                        }

                        boolean matchingCall = true;

                        for (int i = 0; i < 36; i++) {
                            if (buffer[packet.getOffset() + i] != callIdBytes[i]) {
                                matchingCall = false;
                                break;
                            }
                        }

                        if (!matchingCall) continue;

                        speaker.write(
                                buffer,
                                packet.getOffset() + 36,
                                packet.getLength() - 36
                        );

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

    private byte[] uuidBytes(String callId) {
        UUID uuid = UUID.fromString(callId);
        return uuid.toString()
                .getBytes(StandardCharsets.UTF_8);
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
