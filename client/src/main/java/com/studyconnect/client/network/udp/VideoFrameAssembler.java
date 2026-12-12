package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.MediaPacket;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Ghép các mảnh UDP thành một frame JPEG hoàn chỉnh.
 * Chỉ giữ vài frame dang dở, bỏ frame cũ hơn frame mới nhất đã ghép xong
 * và bỏ frame thiếu mảnh quá lâu. Không thread-safe: chỉ dùng trên luồng nhận.
 */
final class VideoFrameAssembler {
    static final int MAX_PENDING_FRAMES = 3;
    static final long FRAME_TIMEOUT_MILLIS = 500;

    private final byte[] callIdBytes;
    private final Map<Integer, PendingFrame> pending = new HashMap<>();
    private boolean hasCompleted;
    private int lastCompletedId;

    VideoFrameAssembler(byte[] callIdBytes) {
        this.callIdBytes = callIdBytes;
    }

    /** Trả về JPEG khi frame vừa đủ mảnh; gói sai định dạng, trùng hoặc cũ trả về null. */
    byte[] accept(byte[] data, int offset, int length, long now) {
        if (!MediaPacket.hasCallId(data, offset, length, callIdBytes)) return null;
        MediaPacket.VideoChunk chunk = MediaPacket.readVideoChunk(data, offset, length);
        if (chunk == null || chunk.payload().length > MediaPacket.MAX_VIDEO_CHUNK) return null;

        int frameId = chunk.frameId();
        // So sánh bằng hiệu để vẫn đúng khi frameId tràn số.
        if (hasCompleted && frameId - lastCompletedId <= 0) return null;

        pending.values().removeIf(frame -> now - frame.startedAt > FRAME_TIMEOUT_MILLIS);

        PendingFrame frame = pending.get(frameId);
        if (frame == null) {
            if (pending.size() >= MAX_PENDING_FRAMES) dropOldestFrame();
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

    int pendingFrames() {
        return pending.size();
    }

    private void dropOldestFrame() {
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
