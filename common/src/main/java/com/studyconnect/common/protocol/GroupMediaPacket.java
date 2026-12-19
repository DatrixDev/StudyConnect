package com.studyconnect.common.protocol;

import java.nio.ByteBuffer;


public final class GroupMediaPacket {
    public static final byte MAGIC = (byte) 0xA7;
    public static final byte VERSION = 1;
    public static final byte KIND_AUDIO = 1;
    public static final byte KIND_VIDEO = 2;
    public static final byte KIND_KEEPALIVE = 3;

    public static final int ID_OFFSET = 4;
    public static final int SEQ_OFFSET = 12;
    public static final int HEADER_LENGTH = 16;
    public static final int VIDEO_HEADER_LENGTH = HEADER_LENGTH + 8;

    public static final int MAX_AUDIO_PAYLOAD = 1280;
    public static final int MAX_VIDEO_CHUNK = MediaPacket.MAX_VIDEO_CHUNK;

    public static final int MAX_VIDEO_CHUNKS = 64;
    public static final int MAX_PACKET_LENGTH = VIDEO_HEADER_LENGTH + MAX_VIDEO_CHUNK;

    /** Byte thứ 4 của header: cờ. Bit 0 = phần sau tiền tố đã mã hóa bằng {@link MediaCrypto}. */
    public static final int FLAGS_OFFSET = 3;
    public static final byte FLAG_ENCRYPTED = 0x01;
    /** Mảnh video tối đa khi mã hóa, để gói vẫn không vượt {@link #MAX_PACKET_LENGTH} mà relay chấp nhận. */
    public static final int MAX_ENCRYPTED_VIDEO_CHUNK = MAX_VIDEO_CHUNK - MediaCrypto.OVERHEAD;

    private GroupMediaPacket() {
    }

    public static boolean isGroupPacket(byte[] data, int offset, int length) {
        return length >= HEADER_LENGTH && data[offset] == MAGIC && data[offset + 1] == VERSION;
    }

    public static int kind(byte[] data, int offset) {
        return data[offset + 2];
    }

    public static boolean encrypted(byte[] data, int offset) {
        return (data[offset + FLAGS_OFFSET] & FLAG_ENCRYPTED) != 0;
    }

    public static void markEncrypted(byte[] data, int offset) {
        data[offset + FLAGS_OFFSET] |= FLAG_ENCRYPTED;
    }

    /** Phần dạng rõ của gói: header, cộng phần đầu mảnh với gói video (relay kiểm tra số mảnh). */
    public static int plainPrefixLength(int kind) {
        return kind == KIND_VIDEO ? VIDEO_HEADER_LENGTH : HEADER_LENGTH;
    }

    /**
     * AAD của gói nhóm mã hóa: phần dạng rõ, với trường id là userId người gửi (người gửi ghi token, relay đổi thành
     * userId trước khi chuyển tiếp), cộng kênh. Nhờ vậy không thể gán gói của người này cho người khác.
     */
    public static byte[] aad(byte[] data, int offset, int prefixLength, long senderUserId, byte channel) {
        byte[] aad = MediaCrypto.aad(data, offset, prefixLength, channel);
        writeId(aad, 0, senderUserId);
        return aad;
    }

    public static long readId(byte[] data, int offset) {
        return ByteBuffer.wrap(data, offset + ID_OFFSET, 8).getLong();
    }

    public static void writeId(byte[] data, int offset, long id) {
        ByteBuffer.wrap(data, offset + ID_OFFSET, 8).putLong(id);
    }

    public static int readSeq(byte[] data, int offset) {
        return ByteBuffer.wrap(data, offset + SEQ_OFFSET, 4).getInt();
    }

    public static byte[] audio(long id, int seq, byte[] pcm, int pcmOffset, int length) {
        if (length < 0 || length > MAX_AUDIO_PAYLOAD) throw new IllegalArgumentException("Gói thoại quá lớn");
        ByteBuffer buffer = header(KIND_AUDIO, id, seq, HEADER_LENGTH + length);
        buffer.put(pcm, pcmOffset, length);
        return buffer.array();
    }

    public static byte[] keepAlive(long id, int seq) {
        return header(KIND_KEEPALIVE, id, seq, HEADER_LENGTH).array();
    }

    public static byte[] videoChunk(long id, int seq, int frameId, int chunkIndex, int chunkCount,
                                    byte[] frame, int frameOffset, int length) {
        if (length <= 0 || length > MAX_VIDEO_CHUNK) throw new IllegalArgumentException("Mảnh video không hợp lệ");
        ByteBuffer buffer = header(KIND_VIDEO, id, seq, VIDEO_HEADER_LENGTH + length);
        buffer.putInt(frameId);
        buffer.putShort((short) chunkIndex);
        buffer.putShort((short) chunkCount);
        buffer.put(frame, frameOffset, length);
        return buffer.array();
    }


    public static VideoChunk readVideoChunk(byte[] data, int offset, int length) {
        if (!isGroupPacket(data, offset, length) || kind(data, offset) != KIND_VIDEO
                || length <= VIDEO_HEADER_LENGTH || length > MAX_PACKET_LENGTH) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(data, offset + HEADER_LENGTH, length - HEADER_LENGTH);
        int frameId = buffer.getInt();
        int chunkIndex = buffer.getShort() & 0xFFFF;
        int chunkCount = buffer.getShort() & 0xFFFF;
        if (chunkCount <= 0 || chunkCount > MAX_VIDEO_CHUNKS || chunkIndex >= chunkCount) return null;
        byte[] payload = new byte[length - VIDEO_HEADER_LENGTH];
        buffer.get(payload);
        return new VideoChunk(readId(data, offset), frameId, chunkIndex, chunkCount, payload);
    }

    private static ByteBuffer header(byte kind, long id, int seq, int capacity) {
        ByteBuffer buffer = ByteBuffer.allocate(capacity);
        buffer.put(MAGIC).put(VERSION).put(kind).put((byte) 0);
        buffer.putLong(id);
        buffer.putInt(seq);
        return buffer;
    }

    public record VideoChunk(long senderId, int frameId, int chunkIndex, int chunkCount, byte[] payload) {
    }
}
