package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;


final class GroupVideoAssembler {
    static final int MAX_PENDING_PER_SENDER = 2;
    static final long FRAME_TIMEOUT_MILLIS = 500;
    static final long SENDER_IDLE_MILLIS = 10_000;

    private final long selfUserId;
    private final int maxSenders;
    private final Map<Long, SenderState> senders = new LinkedHashMap<>();

    GroupVideoAssembler(long selfUserId, int maxSenders) {
        this.selfUserId = selfUserId;
        this.maxSenders = Math.max(1, maxSenders);
    }


    Frame accept(byte[] data, int offset, int length, long now) {
        GroupMediaPacket.VideoChunk chunk = GroupMediaPacket.readVideoChunk(data, offset, length);
        if (chunk == null || chunk.senderId() <= 0 || chunk.senderId() == selfUserId) return null;
        evictIdle(now);
        SenderState sender = senders.get(chunk.senderId());
        if (sender == null) {
            if (senders.size() >= maxSenders) return null;
            sender = new SenderState();
            senders.put(chunk.senderId(), sender);
        }
        sender.lastSeenAt = now;
        byte[] jpeg = sender.accept(chunk, now);
        return jpeg == null ? null : new Frame(chunk.senderId(), jpeg);
    }

    void removeSender(long senderId) {
        senders.remove(senderId);
    }

    int senderCount() {
        return senders.size();
    }

    int pendingFrames(long senderId) {
        SenderState sender = senders.get(senderId);
        return sender == null ? 0 : sender.pending.size();
    }

    private void evictIdle(long now) {
        Iterator<SenderState> iterator = senders.values().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().lastSeenAt > SENDER_IDLE_MILLIS) iterator.remove();
        }
    }

    record Frame(long senderId, byte[] jpeg) {
    }

    private static final class SenderState {
        private final Map<Integer, PendingFrame> pending = new HashMap<>();
        private boolean hasCompleted;
        private int lastCompletedId;
        private long lastSeenAt;

        byte[] accept(GroupMediaPacket.VideoChunk chunk, long now) {
            int frameId = chunk.frameId();
            if (hasCompleted && frameId - lastCompletedId <= 0) return null;
            pending.values().removeIf(frame -> now - frame.startedAt > FRAME_TIMEOUT_MILLIS);
            PendingFrame frame = pending.get(frameId);
            if (frame == null) {
                if (pending.size() >= MAX_PENDING_PER_SENDER) dropOldest();
                frame = new PendingFrame(chunk.chunkCount(), now);
                pending.put(frameId, frame);
            } else if (frame.chunks.length != chunk.chunkCount()) {
                pending.remove(frameId);
                return null;
            }
            if (!frame.add(chunk.chunkIndex(), chunk.payload()) || !frame.isComplete()) return null;
            hasCompleted = true;
            lastCompletedId = frameId;
            pending.keySet().removeIf(id -> id - frameId <= 0);
            return frame.join();
        }

        private void dropOldest() {
            Integer oldest = null;
            long oldestStart = Long.MAX_VALUE;
            for (Map.Entry<Integer, PendingFrame> entry : pending.entrySet()) {
                if (entry.getValue().startedAt < oldestStart) {
                    oldestStart = entry.getValue().startedAt;
                    oldest = entry.getKey();
                }
            }
            if (oldest != null) pending.remove(oldest);
        }
    }

    private static final class PendingFrame {
        private final byte[][] chunks;
        private final long startedAt;
        private int received;
        private int totalBytes;

        PendingFrame(int chunkCount, long startedAt) {
            this.chunks = new byte[chunkCount][];
            this.startedAt = startedAt;
        }

        boolean add(int index, byte[] payload) {
            if (chunks[index] != null) return false;
            chunks[index] = payload;
            received++;
            totalBytes += payload.length;
            return true;
        }

        boolean isComplete() {
            return received == chunks.length;
        }

        byte[] join() {
            ByteArrayOutputStream out = new ByteArrayOutputStream(totalBytes);
            for (byte[] chunk : chunks) out.write(chunk, 0, chunk.length);
            return out.toByteArray();
        }
    }
}
