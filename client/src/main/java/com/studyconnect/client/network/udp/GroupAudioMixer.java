package com.studyconnect.client.network.udp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;


public final class GroupAudioMixer {
    static final int MAX_BUFFERED_FRAMES = 10;
    static final int START_FRAMES = 2;

    static final long IDLE_MILLIS = 10_000;
    static final long SPEAKING_MILLIS = 400;

    private final long selfUserId;
    private final int frameBytes;
    private final int maxSenders;
    private final Map<Long, SenderBuffer> buffers = new LinkedHashMap<>();

    public GroupAudioMixer(long selfUserId, int frameBytes, int maxSenders) {
        if (frameBytes <= 0 || frameBytes % 2 != 0) throw new IllegalArgumentException("Kích thước khung không hợp lệ");
        this.selfUserId = selfUserId;
        this.frameBytes = frameBytes;
        this.maxSenders = Math.max(1, maxSenders);
    }


    public synchronized boolean offer(long senderId, byte[] data, int offset, int length, long now) {
        if (senderId <= 0 || senderId == selfUserId || length != frameBytes) return false;
        SenderBuffer buffer = buffers.get(senderId);
        if (buffer == null) {
            if (buffers.size() >= maxSenders) return false;
            buffer = new SenderBuffer();
            buffers.put(senderId, buffer);
        }
        byte[] frame = new byte[length];
        System.arraycopy(data, offset, frame, 0, length);
        if (buffer.frames.size() >= MAX_BUFFERED_FRAMES) buffer.frames.removeFirst();
        buffer.frames.addLast(frame);
        buffer.lastReceivedAt = now;
        return true;
    }


    public synchronized byte[] mixNext(long now) {
        List<byte[]> frames = new ArrayList<>();
        Iterator<Map.Entry<Long, SenderBuffer>> iterator = buffers.entrySet().iterator();
        while (iterator.hasNext()) {
            SenderBuffer buffer = iterator.next().getValue();
            if (buffer.frames.isEmpty()) {
                buffer.playing = false;
                if (now - buffer.lastReceivedAt > IDLE_MILLIS) iterator.remove();
                continue;
            }
            if (!buffer.playing && buffer.frames.size() < START_FRAMES
                    && now - buffer.lastReceivedAt < 60) {
                continue; // chờ đủ khung đệm, trừ khi người đó đã ngừng gửi
            }
            buffer.playing = true;
            frames.add(buffer.frames.removeFirst());
        }
        return frames.isEmpty() ? null : mix(frames, frameBytes);
    }

    public synchronized void removeSender(long senderId) {
        buffers.remove(senderId);
    }

    public synchronized Set<Long> activeSpeakers(long now) {
        Set<Long> speakers = new HashSet<>();
        for (Map.Entry<Long, SenderBuffer> entry : buffers.entrySet()) {
            if (now - entry.getValue().lastReceivedAt <= SPEAKING_MILLIS) speakers.add(entry.getKey());
        }
        return speakers;
    }

    public synchronized int senderCount() {
        return buffers.size();
    }

    public synchronized int bufferedFrames(long senderId) {
        SenderBuffer buffer = buffers.get(senderId);
        return buffer == null ? 0 : buffer.frames.size();
    }


    static byte[] mix(List<byte[]> frames, int frameBytes) {
        byte[] output = new byte[frameBytes];
        for (int index = 0; index + 1 < frameBytes; index += 2) {
            int sum = 0;
            for (byte[] frame : frames) {
                sum += (short) ((frame[index] & 0xFF) | (frame[index + 1] << 8));
            }
            if (sum > Short.MAX_VALUE) sum = Short.MAX_VALUE;
            if (sum < Short.MIN_VALUE) sum = Short.MIN_VALUE;
            output[index] = (byte) sum;
            output[index + 1] = (byte) (sum >> 8);
        }
        return output;
    }


    static boolean isVoice(byte[] pcm, int offset, int length, int threshold) {
        long energy = 0;
        int samples = length / 2;
        if (samples == 0) return false;
        for (int index = 0; index < samples; index++) {
            int position = offset + index * 2;
            int sample = (short) ((pcm[position] & 0xFF) | (pcm[position + 1] << 8));
            energy += (long) sample * sample;
        }
        return Math.sqrt(energy / (double) samples) >= threshold;
    }

    private static final class SenderBuffer {
        private final Deque<byte[]> frames = new ArrayDeque<>();
        private long lastReceivedAt;
        private boolean playing;
    }
}
