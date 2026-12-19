package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.protocol.MediaPacket;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MediaEncryptionTest {
    private static final String CALL_ID = UUID.randomUUID().toString();

    private static byte[] directPacket(int fill) {
        byte[] packet = new byte[MediaPacket.CALL_ID_LENGTH + 640];
        System.arraycopy(MediaPacket.callIdBytes(CALL_ID), 0, packet, 0, MediaPacket.CALL_ID_LENGTH);
        Arrays.fill(packet, MediaPacket.CALL_ID_LENGTH, packet.length, (byte) fill);
        return packet;
    }

    private static byte[] open(MediaCrypto crypto, byte[] sealed, byte channel) {
        return MediaEncryption.openDirect(crypto, sealed, 0, sealed.length, channel);
    }

    /** Relay nhóm thay token bằng userId người gửi trước khi chuyển tiếp. */
    private static byte[] relayed(long userId, byte[] packet) {
        byte[] copy = packet.clone();
        GroupMediaPacket.writeId(copy, 0, userId);
        return copy;
    }

    @Test
    void keysAreRandomAndValidated() {
        String key = MediaCrypto.newKey();
        assertEquals(MediaCrypto.KEY_BYTES, Base64.getDecoder().decode(key).length);
        assertNotEquals(key, MediaCrypto.newKey());
        assertNull(MediaCrypto.fromKey(null));
        assertNull(MediaCrypto.fromKey(" "));
        assertThrows(IllegalArgumentException.class, () -> MediaCrypto.fromKey("khong-phai-base64!"));
        assertThrows(IllegalArgumentException.class,
                () -> MediaCrypto.fromKey(Base64.getEncoder().encodeToString(new byte[16])));
    }

    @Test
    void directCallEncryptsAuthenticatesAndRejectsReplayTamperAndWrongChannel() {
        String key = MediaCrypto.newKey();
        MediaCrypto sender = MediaCrypto.fromKey(key);
        MediaCrypto receiver = MediaCrypto.fromKey(key);
        byte[] plain = directPacket(0x5A);

        byte[] sealed = MediaEncryption.sealDirect(sender, plain, plain.length, MediaCrypto.CHANNEL_AUDIO);
        assertEquals(plain.length + MediaCrypto.OVERHEAD, sealed.length);
        assertTrue(MediaPacket.hasCallId(sealed, 0, sealed.length, MediaPacket.callIdBytes(CALL_ID)),
                "Relay vẫn đọc được callId");
        byte[] body = Arrays.copyOfRange(sealed, MediaPacket.CALL_ID_LENGTH + MediaCrypto.NONCE_BYTES, sealed.length);
        byte[] pattern = new byte[16];
        Arrays.fill(pattern, (byte) 0x5A);
        assertFalse(contains(body, pattern), "Âm thanh không còn ở dạng rõ trên đường truyền");

        assertArrayEquals(plain, open(receiver, sealed, MediaCrypto.CHANNEL_AUDIO));
        assertNull(open(receiver, sealed, MediaCrypto.CHANNEL_AUDIO), "Gói phát lại bị bỏ");

        byte[] next = MediaEncryption.sealDirect(sender, plain, plain.length, MediaCrypto.CHANNEL_AUDIO);
        byte[] tampered = next.clone();
        tampered[tampered.length - 20] ^= 1;
        assertNull(open(receiver, tampered, MediaCrypto.CHANNEL_AUDIO), "Sửa nội dung bị phát hiện");
        byte[] otherCall = next.clone();
        otherCall[0] = (byte) (otherCall[0] == 'a' ? 'b' : 'a');
        assertNull(open(receiver, otherCall, MediaCrypto.CHANNEL_AUDIO), "Đổi callId (AAD) bị phát hiện");
        assertNull(open(receiver, next, MediaCrypto.CHANNEL_VIDEO), "Gói thoại không dùng được ở kênh video");
        assertArrayEquals(plain, open(receiver, next, MediaCrypto.CHANNEL_AUDIO),
                "Gói giả không làm hỏng cửa sổ chống replay");

        assertNull(open(receiver, plain, MediaCrypto.CHANNEL_AUDIO), "Gói dạng rõ bị bỏ khi cuộc gọi có khóa");
        assertNull(open(MediaCrypto.fromKey(MediaCrypto.newKey()),
                MediaEncryption.sealDirect(sender, plain, plain.length, MediaCrypto.CHANNEL_AUDIO),
                MediaCrypto.CHANNEL_AUDIO), "Sai khóa");
        assertNull(open(receiver, Arrays.copyOf(sealed, MediaPacket.CALL_ID_LENGTH + 1), MediaCrypto.CHANNEL_AUDIO),
                "Gói giữ kết nối/gói cụt bị bỏ");

        byte[] unencrypted = MediaEncryption.sealDirect(null, plain, 40, MediaCrypto.CHANNEL_AUDIO);
        assertArrayEquals(Arrays.copyOf(plain, 40), unencrypted, "Không có khóa thì gửi dạng rõ như trước");
    }

    @Test
    void replayWindowAcceptsReorderingRejectsDuplicatesAndTooOldAndSeparatesStreams() {
        String key = MediaCrypto.newKey();
        MediaCrypto sender = MediaCrypto.fromKey(key);
        MediaCrypto receiver = MediaCrypto.fromKey(key);
        byte[] plain = directPacket(1);
        List<byte[]> packets = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            packets.add(MediaEncryption.sealDirect(sender, plain, plain.length, MediaCrypto.CHANNEL_VIDEO));
        }
        assertNotNull(open(receiver, packets.get(2), MediaCrypto.CHANNEL_VIDEO));
        assertNotNull(open(receiver, packets.get(0), MediaCrypto.CHANNEL_VIDEO), "Gói đến trễ trong cửa sổ vẫn nhận");
        assertNotNull(open(receiver, packets.get(1), MediaCrypto.CHANNEL_VIDEO));
        assertNull(open(receiver, packets.get(0), MediaCrypto.CHANNEL_VIDEO));

        byte[] old = MediaEncryption.sealDirect(sender, plain, plain.length, MediaCrypto.CHANNEL_VIDEO);
        byte[] latest = null;
        for (int i = 0; i <= MediaCrypto.REPLAY_WINDOW; i++) {
            latest = MediaEncryption.sealDirect(sender, plain, plain.length, MediaCrypto.CHANNEL_VIDEO);
        }
        assertNotNull(open(receiver, latest, MediaCrypto.CHANNEL_VIDEO));
        assertNull(open(receiver, old, MediaCrypto.CHANNEL_VIDEO), "Gói cũ hơn cửa sổ bị bỏ");

        MediaCrypto rejoined = MediaCrypto.fromKey(key);
        assertNotNull(open(receiver, MediaEncryption.sealDirect(rejoined, plain, plain.length,
                MediaCrypto.CHANNEL_VIDEO), MediaCrypto.CHANNEL_VIDEO),
                "Người vào lại cuộc gọi (luồng mới, bộ đếm từ 0) vẫn được nhận");
    }

    @Test
    void groupAudioSurvivesRelayRewriteAndIsBoundToSender() {
        String key = MediaCrypto.newKey();
        MediaCrypto sender = MediaCrypto.fromKey(key);
        MediaCrypto receiver = MediaCrypto.fromKey(key);
        byte[] pcm = new byte[640];
        Arrays.fill(pcm, (byte) 7);

        byte[] sealed = MediaEncryption.sealGroup(sender, GroupMediaPacket.audio(777L, 5, pcm, 0, pcm.length), 2,
                MediaCrypto.CHANNEL_AUDIO);
        assertTrue(GroupMediaPacket.encrypted(sealed, 0));
        assertEquals(777L, GroupMediaPacket.readId(sealed, 0), "Relay vẫn đọc được token");
        assertTrue(sealed.length <= GroupMediaPacket.HEADER_LENGTH + GroupMediaPacket.MAX_AUDIO_PAYLOAD,
                "Vừa giới hạn gói thoại của relay");

        byte[] forged = relayed(3, sealed);
        assertNull(MediaEncryption.openGroup(receiver, forged, 0, forged.length, MediaCrypto.CHANNEL_AUDIO),
                "Không gán được gói của người này cho người khác");
        byte[] delivered = relayed(2, sealed);
        byte[] opened = MediaEncryption.openGroup(receiver, delivered, 0, delivered.length, MediaCrypto.CHANNEL_AUDIO);
        assertNotNull(opened);
        assertEquals(2L, GroupMediaPacket.readId(opened, 0));
        assertArrayEquals(pcm, Arrays.copyOfRange(opened, GroupMediaPacket.HEADER_LENGTH, opened.length));
        assertNull(MediaEncryption.openGroup(receiver, delivered, 0, delivered.length, MediaCrypto.CHANNEL_AUDIO),
                "Gói phát lại bị bỏ");

        byte[] keepAlive = GroupMediaPacket.keepAlive(777L, 6);
        assertSame(keepAlive, MediaEncryption.sealGroup(sender, keepAlive, 2, MediaCrypto.CHANNEL_AUDIO),
                "Gói giữ kết nối giữ đúng độ dài header relay yêu cầu");

        byte[] plainPacket = relayed(2, GroupMediaPacket.audio(777L, 9, pcm, 0, pcm.length));
        assertNull(MediaEncryption.openGroup(receiver, plainPacket, 0, plainPacket.length, MediaCrypto.CHANNEL_AUDIO),
                "Cuộc gọi có khóa bỏ gói dạng rõ (chống chèn âm thanh)");
        assertNull(MediaEncryption.openGroup(null, delivered, 0, delivered.length, MediaCrypto.CHANNEL_AUDIO),
                "Cuộc gọi không khóa bỏ gói mã hóa");
        assertSame(plainPacket, MediaEncryption.openGroup(null, plainPacket, 0, plainPacket.length,
                MediaCrypto.CHANNEL_AUDIO), "Không khóa: gói dạng rõ đi như trước");
    }

    @Test
    void groupVideoChunksStayWithinRelayLimitsAndReassemble() {
        String key = MediaCrypto.newKey();
        MediaCrypto sender = MediaCrypto.fromKey(key);
        MediaCrypto receiver = MediaCrypto.fromKey(key);
        byte[] frame = new byte[5000];
        for (int i = 0; i < frame.length; i++) frame[i] = (byte) i;

        List<byte[]> chunks = GroupVideoSession.fragment(777L, 0, 1, frame, MediaEncryption.groupVideoChunk(sender));
        GroupVideoAssembler assembler = new GroupVideoAssembler(1, 4);
        GroupVideoAssembler.Frame result = null;
        for (byte[] chunk : chunks) {
            byte[] sealed = MediaEncryption.sealGroup(sender, chunk, 2, MediaCrypto.CHANNEL_VIDEO);
            assertTrue(sealed.length <= GroupMediaPacket.MAX_PACKET_LENGTH, "Vừa giới hạn gói video của relay");
            assertNotNull(GroupMediaPacket.readVideoChunk(sealed, 0, sealed.length),
                    "Relay vẫn kiểm được số mảnh ở phần dạng rõ");
            byte[] delivered = relayed(2, sealed);
            byte[] opened = MediaEncryption.openGroup(receiver, delivered, 0, delivered.length,
                    MediaCrypto.CHANNEL_VIDEO);
            assertNotNull(opened);
            GroupVideoAssembler.Frame candidate = assembler.accept(opened, 0, opened.length, 0);
            if (candidate != null) result = candidate;
        }
        assertNotNull(result);
        assertEquals(2, result.senderId());
        assertArrayEquals(frame, result.jpeg());
    }

    private static boolean contains(byte[] data, byte[] pattern) {
        outer:
        for (int i = 0; i + pattern.length <= data.length; i++) {
            for (int j = 0; j < pattern.length; j++) if (data[i + j] != pattern[j]) continue outer;
            return true;
        }
        return false;
    }
}
