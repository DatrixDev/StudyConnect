package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.protocol.MediaPacket;

/**
 * Áp {@link MediaCrypto} lên gói media của Client. Khi cuộc gọi có khóa, mọi gói thoại/video đều được mã hóa và gói
 * dạng rõ nhận được bị bỏ (không cho chèn âm thanh/hình giả); khi không có khóa (Server hoặc người kia dùng bản cũ),
 * gói đi dạng rõ như trước và gói mã hóa bị bỏ.
 */
public final class MediaEncryption {
    private MediaEncryption() {
    }

    // ---------------- Cuộc gọi 1–1: tiền tố dạng rõ là callId ----------------

    public static byte[] sealDirect(MediaCrypto crypto, byte[] packet, int length, byte channel) {
        if (crypto == null) {
            if (length == packet.length) return packet;
            byte[] copy = new byte[length];
            System.arraycopy(packet, 0, copy, 0, length);
            return copy;
        }
        return crypto.seal(packet, length, MediaPacket.CALL_ID_LENGTH,
                MediaCrypto.aad(packet, 0, MediaPacket.CALL_ID_LENGTH, channel));
    }

    /** @return gói dạng rõ bắt đầu ở vị trí 0, hoặc {@code null} nếu phải bỏ gói. */
    public static byte[] openDirect(MediaCrypto crypto, byte[] data, int offset, int length, byte channel) {
        if (crypto == null || length < MediaPacket.CALL_ID_LENGTH) return null;
        return crypto.open(0, data, offset, length, MediaPacket.CALL_ID_LENGTH,
                MediaCrypto.aad(data, offset, MediaPacket.CALL_ID_LENGTH, channel));
    }

    // ---------------- Cuộc gọi nhóm: tiền tố dạng rõ là header (+ phần đầu mảnh video) ----------------

    /** Gói giữ kết nối không có nội dung và relay yêu cầu đúng độ dài header, nên không mã hóa. */
    public static byte[] sealGroup(MediaCrypto crypto, byte[] packet, long selfUserId, byte channel) {
        if (crypto == null) return packet;
        int kind = GroupMediaPacket.kind(packet, 0);
        if (kind == GroupMediaPacket.KIND_KEEPALIVE) return packet;
        int prefix = GroupMediaPacket.plainPrefixLength(kind);
        GroupMediaPacket.markEncrypted(packet, 0);
        return crypto.seal(packet, packet.length, prefix,
                GroupMediaPacket.aad(packet, 0, prefix, selfUserId, channel));
    }

    /**
     * @return gói dạng rõ bắt đầu ở vị trí 0; chính {@code data} nếu cuộc gọi không mã hóa và gói dạng rõ;
     *         {@code null} nếu phải bỏ gói
     */
    public static byte[] openGroup(MediaCrypto crypto, byte[] data, int offset, int length, byte channel) {
        if (!GroupMediaPacket.isGroupPacket(data, offset, length)) return null;
        boolean encrypted = GroupMediaPacket.encrypted(data, offset);
        if (crypto == null) {
            if (encrypted) return null;
            if (offset == 0 && length == data.length) return data;
            byte[] copy = new byte[length];
            System.arraycopy(data, offset, copy, 0, length);
            return copy;
        }
        if (!encrypted) return null;
        int prefix = GroupMediaPacket.plainPrefixLength(GroupMediaPacket.kind(data, offset));
        if (length < prefix) return null;
        long sender = GroupMediaPacket.readId(data, offset);
        return crypto.open(sender, data, offset, length, prefix,
                GroupMediaPacket.aad(data, offset, prefix, sender, channel));
    }

    /** Kích thước mảnh video nhóm theo chế độ mã hóa. */
    public static int groupVideoChunk(MediaCrypto crypto) {
        return crypto == null ? GroupMediaPacket.MAX_VIDEO_CHUNK : GroupMediaPacket.MAX_ENCRYPTED_VIDEO_CHUNK;
    }
}
