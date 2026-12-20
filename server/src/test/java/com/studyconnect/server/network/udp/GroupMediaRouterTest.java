package com.studyconnect.server.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.common.protocol.MediaCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;


class GroupMediaRouterTest {
    private static final String CALL = "11111111-2222-3333-4444-555555555555";
    private final Map<Long, Set<InetAddress>> hosts = new HashMap<>();
    private final List<Sent> sent = new ArrayList<>();
    private GroupMediaRouter router;
    private InetAddress hostA;
    private InetAddress hostB;
    private InetAddress hostC;

    @BeforeEach
    void setUp() throws Exception {
        hostA = InetAddress.getByName("10.0.0.1");
        hostB = InetAddress.getByName("10.0.0.2");
        hostC = InetAddress.getByName("10.0.0.3");
        hosts.put(1L, Set.of(hostA));
        hosts.put(2L, Set.of(hostB));
        hosts.put(3L, Set.of(hostC));
        router = new GroupMediaRouter(userId -> hosts.getOrDefault(userId, Set.of()));
        router.register(CALL, 1, 111L);
        router.register(CALL, 2, 222L);
        router.register(CALL, 3, 333L);
    }

    private int route(int channel, byte[] packet, InetAddress address, int port) throws Exception {
        return router.route(channel, packet, 0, packet.length, address, port,
                (data, offset, length, target) -> {
                    byte[] copy = new byte[length];
                    System.arraycopy(data, offset, copy, 0, length);
                    sent.add(new Sent(target, copy));
                });
    }

    private void bindAll(int channel) throws Exception {
        assertEquals(0, route(channel, GroupMediaPacket.keepAlive(111L, 0), hostA, 4001));
        assertEquals(0, route(channel, GroupMediaPacket.keepAlive(222L, 0), hostB, 4002));
        assertEquals(0, route(channel, GroupMediaPacket.keepAlive(333L, 0), hostC, 4003));
        sent.clear();
    }

    @Test
    void forwardsEncryptedAudioAndLargestEncryptedVideoChunkWithoutReadingContent() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        bindAll(GroupMediaRouter.CHANNEL_VIDEO);
        MediaCrypto crypto = MediaCrypto.fromKey(MediaCrypto.newKey());

        byte[] audio = GroupMediaPacket.audio(111L, 1, new byte[640], 0, 640);
        GroupMediaPacket.markEncrypted(audio, 0);
        byte[] sealedAudio = crypto.seal(audio, audio.length, GroupMediaPacket.HEADER_LENGTH, GroupMediaPacket.aad(
                audio, 0, GroupMediaPacket.HEADER_LENGTH, 1L, MediaCrypto.CHANNEL_AUDIO));
        assertEquals(2, route(GroupMediaRouter.CHANNEL_AUDIO, sealedAudio, hostA, 4001));

        int chunk = GroupMediaPacket.MAX_ENCRYPTED_VIDEO_CHUNK;
        byte[] video = GroupMediaPacket.videoChunk(111L, 2, 1, 0, 1, new byte[chunk], 0, chunk);
        GroupMediaPacket.markEncrypted(video, 0);
        byte[] sealedVideo = crypto.seal(video, video.length, GroupMediaPacket.VIDEO_HEADER_LENGTH,
                GroupMediaPacket.aad(video, 0, GroupMediaPacket.VIDEO_HEADER_LENGTH, 1L, MediaCrypto.CHANNEL_VIDEO));
        assertEquals(GroupMediaPacket.MAX_PACKET_LENGTH, sealedVideo.length);
        assertEquals(2, route(GroupMediaRouter.CHANNEL_VIDEO, sealedVideo, hostA, 4001));

        assertEquals(4, sent.size());
        for (Sent packet : sent) {
            assertTrue(GroupMediaPacket.encrypted(packet.data(), 0));
            assertEquals(1L, GroupMediaPacket.readId(packet.data(), 0));
            byte[] original = packet.data().length == sealedAudio.length ? sealedAudio : sealedVideo;
            assertArrayEquals(java.util.Arrays.copyOfRange(original, GroupMediaPacket.SEQ_OFFSET, original.length),
                    java.util.Arrays.copyOfRange(packet.data(), GroupMediaPacket.SEQ_OFFSET, packet.data().length),
                    "Relay chỉ đổi trường id, không chạm bản mã");
        }
    }

    @Test
    void forwardsAudioToOtherParticipantsWithSenderIdInsteadOfToken() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        byte[] pcm = new byte[640];
        pcm[0] = 42;
        assertEquals(2, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, 1, pcm, 0, 640), hostA, 4001));
        assertEquals(2, sent.size());
        for (Sent packet : sent) {
            assertNotEquals(4001, packet.target().getPort(), "Không gửi lại cho chính người nói");
            assertEquals(1L, GroupMediaPacket.readId(packet.data(), 0), "Bên nhận thấy userId, không thấy mã");
            assertEquals(42, packet.data()[GroupMediaPacket.HEADER_LENGTH]);
        }
    }

    @Test
    void dropsUnknownTokenWrongHostWrongKindAndOversizedPackets() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        byte[] pcm = new byte[640];
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(999L, 1, pcm, 0, 640), hostA, 4001),
                "Đoán callId/mã không được");
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, 1, pcm, 0, 640),
                InetAddress.getByName("10.9.9.9"), 5000), "Lộ mã nhưng IP không thuộc kết nối TCP của người đó");
        byte[] frame = new byte[100];
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO,
                GroupMediaPacket.videoChunk(111L, 1, 1, 0, 1, frame, 0, 100), hostA, 4001), "Video trên kênh thoại");
        byte[] tooBig = new byte[GroupMediaPacket.HEADER_LENGTH + GroupMediaPacket.MAX_AUDIO_PAYLOAD + 1];
        System.arraycopy(GroupMediaPacket.keepAlive(111L, 0), 0, tooBig, 0, GroupMediaPacket.HEADER_LENGTH);
        tooBig[2] = GroupMediaPacket.KIND_AUDIO;
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO, tooBig, hostA, 4001));
        assertTrue(sent.isEmpty());
        assertTrue(router.droppedPackets() >= 4);
    }

    @Test
    void unregisterAndRemoveCallRevokeAccessImmediately() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        byte[] pcm = new byte[640];
        router.unregister(CALL, 3);
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(333L, 1, pcm, 0, 640), hostC, 4003));
        assertEquals(1, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, 2, pcm, 0, 640), hostA, 4001),
                "Người bị thu hồi không còn nhận");
        router.removeCall(CALL);
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, 3, pcm, 0, 640), hostA, 4001));
        assertEquals(0, router.activeParticipants());
    }

    @Test
    void reRegisterIssuesNewTokenAndOldTokenStopsWorking() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        router.register(CALL, 1, 112L);
        byte[] pcm = new byte[640];
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, 1, pcm, 0, 640), hostA, 4001));
        assertEquals(2, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(112L, 1, pcm, 0, 640), hostA, 4005));
    }

    @Test
    void videoChunksAreValidatedAndForwardedPerChannel() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_VIDEO);
        byte[] frame = new byte[1500];
        assertEquals(2, route(GroupMediaRouter.CHANNEL_VIDEO,
                GroupMediaPacket.videoChunk(222L, 1, 7, 0, 2, frame, 0, 1200), hostB, 4002));
        assertEquals(2L, GroupMediaPacket.readVideoChunk(sent.get(0).data(), 0, sent.get(0).data().length).senderId());
        byte[] badCount = GroupMediaPacket.videoChunk(222L, 2, 8, 0, 1, frame, 0, 10);
        badCount[GroupMediaPacket.HEADER_LENGTH + 6] = 0x7F; // chunkCount quá lớn
        assertEquals(-1, route(GroupMediaRouter.CHANNEL_VIDEO, badCount, hostB, 4002));
        assertEquals(0, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.keepAlive(222L, 3), hostB, 4002),
                "Kênh thoại cần gắn địa chỉ riêng");
    }

    @Test
    void rateLimitDropsFloodFromOneParticipant() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        byte[] pcm = new byte[640];
        int forwarded = 0;
        int dropped = 0;
        for (int index = 0; index < GroupMediaRouter.AUDIO_PACKETS_PER_SECOND + 40; index++) {
            int result = route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, index, pcm, 0, 640), hostA, 4001);
            if (result > 0) forwarded++;
            else dropped++;
        }
        assertTrue(dropped >= 40, "Gói vượt giới hạn mỗi giây phải bị bỏ");
        assertTrue(forwarded <= GroupMediaRouter.AUDIO_PACKETS_PER_SECOND);
    }

    @Test
    void natRebindingIsAcceptedOnlyFromTheSameUsersHost() throws Exception {
        bindAll(GroupMediaRouter.CHANNEL_AUDIO);
        byte[] pcm = new byte[640];
        assertEquals(2, route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(111L, 1, pcm, 0, 640), hostA, 4999));
        sent.clear();
        route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(222L, 1, pcm, 0, 640), hostB, 4002);
        assertTrue(sent.stream().anyMatch(packet -> packet.target().getPort() == 4999), "Gửi tới cổng mới sau khi NAT đổi");
    }

    private record Sent(InetSocketAddress target, byte[] data) {
    }
}
