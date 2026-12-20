
package com.studyconnect.client.service;

import com.studyconnect.client.network.udp.MediaEncryption;
import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.protocol.MediaPacket;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;


public class AudioCallService implements AutoCloseable {

    private static final AudioFormat FORMAT =
            new AudioFormat(16000, 16, 1, true, false);
    private static final int FRAME_BYTES = 640; // 20 ms
    private static final long KEEP_ALIVE_MILLIS = 1000;

    private DatagramSocket socket;
    private TargetDataLine microphone;
    private SourceDataLine speaker;

    private Thread senderThread;
    private Thread receiverThread;

    private volatile boolean running;
    private volatile boolean micEnabled = true;
    private volatile boolean encrypted;
    private boolean closed;

    
    public synchronized void start(
            String serverHost,
            int serverPort,
            String callId
    ) throws IOException {
        start(serverHost, serverPort, callId, null);
    }

    /** @param mediaKey khóa mã hóa media do Server cấp; {@code null} khi cuộc gọi không mã hóa */
    public synchronized void start(String serverHost, int serverPort, String callId, String mediaKey)
            throws IOException {
        if (closed || running) return;
        MediaCrypto crypto = MediaCrypto.fromKey(mediaKey);
        if (serverPort <= 0 || serverPort > 65535) {
            throw new IllegalArgumentException("Cổng âm thanh không hợp lệ");
        }

        byte[] callIdBytes = MediaPacket.callIdBytes(callId);
        InetAddress serverAddress = InetAddress.getByName(serverHost);

        socket = new DatagramSocket();
        microphone = openMicrophone();
        speaker = openSpeaker();
        if (microphone == null && speaker == null) {
            close();
            throw new IOException("Không tìm thấy micro hoặc loa");
        }

        running = true;
        encrypted = crypto != null;
        senderThread = new Thread(() -> sendLoop(callIdBytes, serverAddress, serverPort, crypto), "audio-sender");
        receiverThread = new Thread(() -> receiveLoop(callIdBytes, serverAddress, serverPort, crypto),
                "audio-receiver");
        senderThread.setDaemon(true);
        receiverThread.setDaemon(true);
        senderThread.start();
        receiverThread.start();
    }

    public synchronized boolean hasMicrophone() {
        return microphone != null;
    }

    public synchronized boolean hasSpeaker() {
        return speaker != null;
    }

    public boolean isEncrypted() {
        return encrypted;
    }

    public void setMicEnabled(boolean enabled) {
        micEnabled = enabled;
    }

    private void sendLoop(byte[] callIdBytes, InetAddress serverAddress, int serverPort, MediaCrypto crypto) {
        TargetDataLine mic = microphone;
        DatagramSocket currentSocket = socket;
        byte[] packetData = new byte[MediaPacket.CALL_ID_LENGTH + FRAME_BYTES];
        System.arraycopy(callIdBytes, 0, packetData, 0, MediaPacket.CALL_ID_LENGTH);

        while (running) {
            try {
                int length;
                if (mic != null) {
                    length = mic.read(packetData, MediaPacket.CALL_ID_LENGTH, FRAME_BYTES);
                    if (length <= 0) {
                        Thread.sleep(20);
                        continue;
                    }
                    if (!micEnabled) {
                        Arrays.fill(packetData, MediaPacket.CALL_ID_LENGTH,
                                MediaPacket.CALL_ID_LENGTH + length, (byte) 0);
                    }
                } else {
                    Thread.sleep(KEEP_ALIVE_MILLIS);
                    length = FORMAT.getFrameSize();
                    Arrays.fill(packetData, MediaPacket.CALL_ID_LENGTH,
                            MediaPacket.CALL_ID_LENGTH + length, (byte) 0);
                }
                byte[] outgoing = MediaEncryption.sealDirect(crypto, packetData, MediaPacket.CALL_ID_LENGTH + length,
                        MediaCrypto.CHANNEL_AUDIO);
                currentSocket.send(new DatagramPacket(outgoing, outgoing.length, serverAddress, serverPort));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không gửi được âm thanh: " + exception.getMessage());
            }
        }
    }

    private void receiveLoop(byte[] callIdBytes, InetAddress serverAddress, int serverPort, MediaCrypto crypto) {
        SourceDataLine output = speaker;
        DatagramSocket currentSocket = socket;
        byte[] buffer = new byte[4096];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        int frameSize = FORMAT.getFrameSize();

        while (running) {
            try {
                packet.setLength(buffer.length);
                currentSocket.receive(packet);

                if (!serverAddress.equals(packet.getAddress())
                        || packet.getPort() != serverPort
                        || !MediaPacket.hasCallId(packet.getData(), packet.getOffset(),
                        packet.getLength(), callIdBytes)) {
                    continue;
                }

                byte[] data = packet.getData();
                int offset = packet.getOffset();
                int length = packet.getLength();
                if (crypto != null) {
                    byte[] plain = MediaEncryption.openDirect(crypto, data, offset, length, MediaCrypto.CHANNEL_AUDIO);
                    if (plain == null) continue;
                    data = plain;
                    offset = 0;
                    length = plain.length;
                }
                int audioLength = length - MediaPacket.CALL_ID_LENGTH;
                audioLength -= audioLength % frameSize; // SourceDataLine chỉ nhận số mẫu nguyên
                if (output != null && audioLength > 0) {
                    output.write(data, offset + MediaPacket.CALL_ID_LENGTH, audioLength);
                }
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không nhận được âm thanh: " + exception.getMessage());
            }
        }
    }

    private static TargetDataLine openMicrophone() {
        TargetDataLine line = null;
        try {
            line = AudioSystem.getTargetDataLine(FORMAT);
            line.open(FORMAT);
            line.start();
            return line;
        } catch (Exception exception) {
            System.err.println("Không mở được micro: " + exception.getMessage());
            if (line != null) line.close();
            return null;
        }
    }

    private static SourceDataLine openSpeaker() {
        SourceDataLine line = null;
        try {
            line = AudioSystem.getSourceDataLine(FORMAT);
            line.open(FORMAT);
            line.start();
            return line;
        } catch (Exception exception) {
            System.err.println("Không mở được loa: " + exception.getMessage());
            if (line != null) line.close();
            return null;
        }
    }

    
    @Override
    public synchronized void close() {
        closed = true;
        running = false;

        if (socket != null) socket.close();

        if (microphone != null) {
            try {
                microphone.stop();
                microphone.close();
            } catch (RuntimeException exception) {
                System.err.println("Không đóng được micro: " + exception.getMessage());
            }
        }

        if (speaker != null) {
            try {
                speaker.stop();
                speaker.close();
            } catch (RuntimeException exception) {
                System.err.println("Không đóng được loa: " + exception.getMessage());
            }
        }

        if (senderThread != null) senderThread.interrupt();

        socket = null;
        microphone = null;
        speaker = null;
    }
}
