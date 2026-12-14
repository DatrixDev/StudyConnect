package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;


class GroupMediaClientTest {
    private static final long SELF = 1;

    private static byte[] pcm(int sample) {
        byte[] frame = new byte[640];
        for (int index = 0; index < frame.length; index += 2) {
            frame[index] = (byte) sample;
            frame[index + 1] = (byte) (sample >> 8);
        }
        return frame;
    }

    private static int sampleAt(byte[] frame, int index) {
        return (short) ((frame[index * 2] & 0xFF) | (frame[index * 2 + 1] << 8));
    }

    @Test
    void mixesMultipleSpeakersWithClippingAndIgnoresOwnAudio() {
        GroupAudioMixer mixer = new GroupAudioMixer(SELF, 640, 5);
        assertFalse(mixer.offer(SELF, pcm(1000), 0, 640, 0), "Không phát lại tiếng của chính mình");
        for (int frame = 0; frame < 2; frame++) {
            assertTrue(mixer.offer(2, pcm(20_000), 0, 640, 0));
            assertTrue(mixer.offer(3, pcm(-300), 0, 640, 0));
            assertTrue(mixer.offer(4, pcm(20_000), 0, 640, 0));
        }
        byte[] mixed = mixer.mixNext(10);
        assertNotNull(mixed);
        assertEquals(Short.MAX_VALUE, sampleAt(mixed, 0), "20000 - 300 + 20000 bị chặn ở biên trên");
        assertEquals(3, mixer.activeSpeakers(10).size());
        assertFalse(mixer.activeSpeakers(10).contains(SELF));

        GroupAudioMixer quiet = new GroupAudioMixer(SELF, 640, 5);
        quiet.offer(2, pcm(100), 0, 640, 0);
        quiet.offer(2, pcm(100), 0, 640, 0);
        quiet.offer(3, pcm(-250), 0, 640, 0);
        quiet.offer(3, pcm(-250), 0, 640, 0);
        assertEquals(-150, sampleAt(quiet.mixNext(5), 5));
    }

    @Test
    void jitterBufferWaitsForStartFramesLimitsMemoryAndSenders() {
        GroupAudioMixer mixer = new GroupAudioMixer(SELF, 640, 2);
        mixer.offer(2, pcm(10), 0, 640, 1000);
        assertNull(mixer.mixNext(1010), "Chờ đủ 2 khung đệm trước khi phát");
        mixer.offer(2, pcm(10), 0, 640, 1020);
        assertNotNull(mixer.mixNext(1030));
        for (int index = 0; index < 30; index++) mixer.offer(3, pcm(5), 0, 640, 1040);
        assertEquals(GroupAudioMixer.MAX_BUFFERED_FRAMES, mixer.bufferedFrames(3), "Bộ đệm mỗi người có giới hạn");
        assertFalse(mixer.offer(4, pcm(5), 0, 640, 1040), "Quá số người nói tối đa");
        assertFalse(mixer.offer(2, new byte[100], 0, 100, 1040), "Sai kích thước khung");
        mixer.removeSender(3);
        assertEquals(0, mixer.bufferedFrames(3));
    }

    @Test
    void voiceActivityDetectionSkipsSilence() {
        assertFalse(GroupAudioMixer.isVoice(pcm(0), 0, 640, 450));
        assertFalse(GroupAudioMixer.isVoice(pcm(100), 0, 640, 450));
        assertTrue(GroupAudioMixer.isVoice(pcm(2000), 0, 640, 450));
    }

    private static byte[] relayed(long senderId, byte[] clientPacket) {
        GroupMediaPacket.writeId(clientPacket, 0, senderId); // Server thay mã bằng userId
        return clientPacket;
    }

    @Test
    void assemblesInterleavedFramesPerSenderIndependently() {
        GroupVideoAssembler assembler = new GroupVideoAssembler(SELF, 4);
        byte[] frameB = new byte[2000];
        byte[] frameC = new byte[1500];
        frameB[1999] = 2;
        frameC[0] = 3;
        List<byte[]> fromB = GroupVideoSession.fragment(77L, 0, 1, frameB);
        List<byte[]> fromC = GroupVideoSession.fragment(88L, 0, 1, frameC);
        assertEquals(2, fromB.size());
        assertNull(assembler.accept(relayed(2, fromB.get(0)), 0, fromB.get(0).length, 0));
        assertNull(assembler.accept(relayed(3, fromC.get(1)), 0, fromC.get(1).length, 0));
        GroupVideoAssembler.Frame b = assembler.accept(relayed(2, fromB.get(1)), 0, fromB.get(1).length, 0);
        assertNotNull(b);
        assertEquals(2, b.senderId());
        assertArrayEquals(frameB, b.jpeg());
        GroupVideoAssembler.Frame c = assembler.accept(relayed(3, fromC.get(0)), 0, fromC.get(0).length, 0);
        assertNotNull(c, "Frame cùng frameId của người khác không bị lẫn");
        assertEquals(3, c.senderId());
        assertArrayEquals(frameC, c.jpeg());
    }

    @Test
    void dropsOwnStaleTimedOutAndExcessFrames() {
        GroupVideoAssembler assembler = new GroupVideoAssembler(SELF, 1);
        byte[] frame = new byte[3000];
        List<byte[]> own = GroupVideoSession.fragment(1L, 0, 1, new byte[10]);
        assertNull(assembler.accept(relayed(SELF, own.get(0)), 0, own.get(0).length, 0), "Bỏ hình của chính mình");

        List<byte[]> first = GroupVideoSession.fragment(5L, 0, 1, frame);
        assembler.accept(relayed(2, first.get(0)), 0, first.get(0).length, 0);
        assertNull(assembler.accept(relayed(2, first.get(1)), 0, first.get(1).length,
                GroupVideoAssembler.FRAME_TIMEOUT_MILLIS + 1), "Frame thiếu mảnh quá lâu bị bỏ");
        for (int id = 2; id < 6; id++) {
            byte[] chunk = relayed(2, GroupVideoSession.fragment(5L, 0, id, frame).get(0));
            assembler.accept(chunk, 0, chunk.length, 1000);
        }
        assertTrue(assembler.pendingFrames(2) <= GroupVideoAssembler.MAX_PENDING_PER_SENDER);
        byte[] other = relayed(3, GroupVideoSession.fragment(6L, 0, 1, new byte[10]).get(0));
        assertNull(assembler.accept(other, 0, other.length, 1000), "Quá số người gửi tối đa");

        GroupVideoAssembler fresh = new GroupVideoAssembler(SELF, 4);
        byte[] newer = relayed(2, GroupVideoSession.fragment(5L, 0, 9, new byte[10]).get(0));
        assertNotNull(fresh.accept(newer, 0, newer.length, 0));
        byte[] older = relayed(2, GroupVideoSession.fragment(5L, 0, 8, new byte[10]).get(0));
        assertNull(fresh.accept(older, 0, older.length, 0), "Frame cũ hơn frame đã hiển thị bị bỏ");
        assertTrue(GroupVideoSession.fragment(5L, 0, 1, new byte[GroupMediaPacket.MAX_VIDEO_CHUNK
                * GroupMediaPacket.MAX_VIDEO_CHUNKS + 1]).isEmpty(), "Frame quá lớn không gửi");
    }
}
