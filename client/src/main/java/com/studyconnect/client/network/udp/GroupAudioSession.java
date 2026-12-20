package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.common.protocol.MediaCrypto;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Set;


public class GroupAudioSession implements AutoCloseable {
    static final AudioFormat FORMAT = new AudioFormat(16000, 16, 1, true, false);
    static final int FRAME_BYTES = 640;
    static final long KEEP_ALIVE_MILLIS = 2000;
    private static final int VOICE_THRESHOLD = 450;

    private static final int HANGOVER_FRAMES = 15;

    private final String serverHost;
    private final int serverPort;
    private final long mediaToken;
    private final GroupAudioMixer mixer;

    private DatagramSocket socket;
    private InetAddress serverAddress;
    private TargetDataLine microphone;
    private SourceDataLine speaker;
    private Thread senderThread;
    private Thread receiverThread;
    private Thread mixerThread;
    private volatile boolean running;
    private volatile boolean micEnabled = true;
    private volatile long localSpeakingAt;
    private boolean closed;
    private int seq;
    private final long selfUserId;
    private final MediaCrypto crypto;

    public GroupAudioSession(String serverHost, int serverPort, long mediaToken, long selfUserId, int maxSenders) {
        this(serverHost, serverPort, mediaToken, selfUserId, maxSenders, null);
    }

    /** @param mediaKey khóa mã hóa media do Server cấp; {@code null} khi cuộc gọi không mã hóa */
    public GroupAudioSession(String serverHost, int serverPort, long mediaToken, long selfUserId, int maxSenders,
                             String mediaKey) {
        if (serverHost == null || serverHost.isBlank()) throw new IllegalArgumentException("Địa chỉ Server không hợp lệ");
        if (serverPort <= 0 || serverPort > 65535) throw new IllegalArgumentException("Cổng âm thanh không hợp lệ");
        if (mediaToken == 0) throw new IllegalArgumentException("Thiếu mã media của cuộc gọi");
        this.serverHost = serverHost;
        this.serverPort = serverPort;
        this.mediaToken = mediaToken;
        this.selfUserId = selfUserId;
        this.crypto = MediaCrypto.fromKey(mediaKey);
        this.mixer = new GroupAudioMixer(selfUserId, FRAME_BYTES, maxSenders);
    }


    public synchronized void start() throws IOException {
        if (closed || running) return;
        serverAddress = InetAddress.getByName(serverHost);
        socket = new DatagramSocket();
        microphone = openMicrophone();
        speaker = openSpeaker();
        running = true;
        senderThread = daemon(this::sendLoop, "group-audio-sender");
        receiverThread = daemon(this::receiveLoop, "group-audio-receiver");
        mixerThread = daemon(this::mixLoop, "group-audio-mixer");
    }

    public synchronized boolean hasMicrophone() {
        return microphone != null;
    }

    public synchronized boolean hasSpeaker() {
        return speaker != null;
    }

    public void setMicEnabled(boolean enabled) {
        micEnabled = enabled;
    }


    public boolean isEncrypted() {
        return crypto != null;
    }

    public Set<Long> activeSpeakers() {
        return mixer.activeSpeakers(System.currentTimeMillis());
    }

    public boolean isLocalSpeaking() {
        return micEnabled && System.currentTimeMillis() - localSpeakingAt <= GroupAudioMixer.SPEAKING_MILLIS;
    }

    public void removeSender(long userId) {
        mixer.removeSender(userId);
    }

    private void sendLoop() {
        TargetDataLine mic = microphone;
        byte[] frame = new byte[FRAME_BYTES];
        long lastSentAt = 0;
        int hangover = 0;
        while (running) {
            try {
                long now = System.currentTimeMillis();
                if (mic == null || !micEnabled) {
                    if (mic != null) mic.read(frame, 0, FRAME_BYTES); // xả bộ đệm micro khi tắt mic
                    else Thread.sleep(20);
                    if (now - lastSentAt >= KEEP_ALIVE_MILLIS) {
                        send(GroupMediaPacket.keepAlive(mediaToken, seq++));
                        lastSentAt = now;
                    }
                    hangover = 0;
                    continue;
                }
                int length = mic.read(frame, 0, FRAME_BYTES);
                if (length != FRAME_BYTES) {
                    Thread.sleep(10);
                    continue;
                }
                if (GroupAudioMixer.isVoice(frame, 0, length, VOICE_THRESHOLD)) hangover = HANGOVER_FRAMES;
                if (hangover > 0) {
                    hangover--;
                    localSpeakingAt = now;
                    send(GroupMediaPacket.audio(mediaToken, seq++, frame, 0, length));
                    lastSentAt = now;
                } else if (now - lastSentAt >= KEEP_ALIVE_MILLIS) {
                    send(GroupMediaPacket.keepAlive(mediaToken, seq++));
                    lastSentAt = now;
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không gửi được âm thanh nhóm: " + exception.getMessage());
            }
        }
    }

    private void send(byte[] data) throws IOException {
        DatagramSocket current = socket;
        if (current == null) return;
        byte[] packet = MediaEncryption.sealGroup(crypto, data, selfUserId, MediaCrypto.CHANNEL_AUDIO);
        current.send(new DatagramPacket(packet, packet.length, serverAddress, serverPort));
    }

    private void receiveLoop() {
        DatagramSocket current = socket;
        byte[] buffer = new byte[GroupMediaPacket.HEADER_LENGTH + GroupMediaPacket.MAX_AUDIO_PAYLOAD + 64];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        while (running) {
            try {
                packet.setLength(buffer.length);
                current.receive(packet);
                if (!serverAddress.equals(packet.getAddress()) || packet.getPort() != serverPort) continue;
                byte[] data = packet.getData();
                int offset = packet.getOffset();
                int length = packet.getLength();
                if (!GroupMediaPacket.isGroupPacket(data, offset, length)
                        || GroupMediaPacket.kind(data, offset) != GroupMediaPacket.KIND_AUDIO) {
                    continue;
                }
                if (crypto != null || GroupMediaPacket.encrypted(data, offset)) {
                    byte[] plain = MediaEncryption.openGroup(crypto, data, offset, length, MediaCrypto.CHANNEL_AUDIO);
                    if (plain == null) continue;
                    data = plain;
                    offset = 0;
                    length = plain.length;
                }
                long senderId = GroupMediaPacket.readId(data, offset);
                mixer.offer(senderId, data, offset + GroupMediaPacket.HEADER_LENGTH,
                        length - GroupMediaPacket.HEADER_LENGTH, System.currentTimeMillis());
            } catch (IOException | RuntimeException exception) {
                if (running) System.err.println("Không nhận được âm thanh nhóm: " + exception.getMessage());
            }
        }
    }


    private void mixLoop() {
        SourceDataLine output = speaker;
        byte[] silence = new byte[FRAME_BYTES];
        while (running) {
            try {
                byte[] mixed = mixer.mixNext(System.currentTimeMillis());
                if (output != null) {
                    output.write(mixed == null ? silence : mixed, 0, FRAME_BYTES);
                } else {
                    Thread.sleep(20);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException exception) {
                if (running) System.err.println("Không phát được âm thanh nhóm: " + exception.getMessage());
            }
        }
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static TargetDataLine openMicrophone() {
        TargetDataLine line = null;
        try {
            line = AudioSystem.getTargetDataLine(FORMAT);
            line.open(FORMAT, FRAME_BYTES * 8);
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

            line.open(FORMAT, FRAME_BYTES * 8);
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
        if (closed) return;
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
                speaker.flush();
                speaker.close();
            } catch (RuntimeException exception) {
                System.err.println("Không đóng được loa: " + exception.getMessage());
            }
        }
        if (senderThread != null) senderThread.interrupt();
        if (mixerThread != null) mixerThread.interrupt();
        socket = null;
        microphone = null;
        speaker = null;
    }
}
