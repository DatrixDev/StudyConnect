package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.protocol.MediaPacket;






public final class MediaEncryption {
    private MediaEncryption() {
    }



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


    public static byte[] openDirect(MediaCrypto crypto, byte[] data, int offset, int length, byte channel) {
        if (crypto == null || length < MediaPacket.CALL_ID_LENGTH) return null;
        return crypto.open(0, data, offset, length, MediaPacket.CALL_ID_LENGTH,
                MediaCrypto.aad(data, offset, MediaPacket.CALL_ID_LENGTH, channel));
    }




    public static byte[] sealGroup(MediaCrypto crypto, byte[] packet, long selfUserId, byte channel) {
        if (crypto == null) return packet;
        int kind = GroupMediaPacket.kind(packet, 0);
        if (kind == GroupMediaPacket.KIND_KEEPALIVE) return packet;
        int prefix = GroupMediaPacket.plainPrefixLength(kind);
        GroupMediaPacket.markEncrypted(packet, 0);
        return crypto.seal(packet, packet.length, prefix,
                GroupMediaPacket.aad(packet, 0, prefix, selfUserId, channel));
    }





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


    public static int groupVideoChunk(MediaCrypto crypto) {
        return crypto == null ? GroupMediaPacket.MAX_VIDEO_CHUNK : GroupMediaPacket.MAX_ENCRYPTED_VIDEO_CHUNK;
    }
}
