package com.studyconnect.common.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Định dạng gói UDP dùng chung cho thoại và video.
 * Mọi gói bắt đầu bằng callId (UUID dạng chuỗi, 36 byte) để relay nhận diện phiên.
 * Gói video có thêm header: frameId (int), chunkIndex (short), chunkCount (short).
 */
public final class MediaPacket {
    public static final int CALL_ID_LENGTH = 36;
    public static final int VIDEO_HEADER_LENGTH = CALL_ID_LENGTH + 8;
    /** Giữ gói nhỏ hơn MTU phổ biến để giảm phân mảnh IP. */
    public static final int MAX_VIDEO_CHUNK = 1200;
    public static final int MAX_VIDEO_CHUNKS = 256;

    private MediaPacket() {
    }

    public static byte[] callIdBytes(String callId) {
        return UUID.fromString(callId).toString().getBytes(StandardCharsets.UTF_8);
    }

    public static boolean hasCallId(byte[] data, int offset, int length, byte[] callIdBytes) {
        if (length < CALL_ID_LENGTH || callIdBytes == null || callIdBytes.length != CALL_ID_LENGTH) {
            return false;
        }
        for (int index = 0; index < CALL_ID_LENGTH; index++) {
            if (data[offset + index] != callIdBytes[index]) return false;
        }
        return true;
    }

    public static byte[] videoChunk(byte[] callIdBytes, int frameId, int chunkIndex, int chunkCount,
                                    byte[] frame, int frameOffset, int length) {
        ByteBuffer buffer = ByteBuffer.allocate(VIDEO_HEADER_LENGTH + length);
        buffer.put(callIdBytes, 0, CALL_ID_LENGTH);
        buffer.putInt(frameId);
        buffer.putShort((short) chunkIndex);
        buffer.putShort((short) chunkCount);
        buffer.put(frame, frameOffset, length);
        return buffer.array();
    }

    public static VideoChunk readVideoChunk(byte[] data, int offset, int length) {
        if (length <= VIDEO_HEADER_LENGTH) return null;
        ByteBuffer buffer = ByteBuffer.wrap(data, offset + CALL_ID_LENGTH, length - CALL_ID_LENGTH);
        int frameId = buffer.getInt();
        int chunkIndex = buffer.getShort() & 0xFFFF;
        int chunkCount = buffer.getShort() & 0xFFFF;
        if (chunkCount <= 0 || chunkCount > MAX_VIDEO_CHUNKS || chunkIndex >= chunkCount) return null;
        byte[] payload = new byte[length - VIDEO_HEADER_LENGTH];
        buffer.get(payload);
        return new VideoChunk(frameId, chunkIndex, chunkCount, payload);
    }

    public record VideoChunk(int frameId, int chunkIndex, int chunkCount, byte[] payload) {
    }
}
