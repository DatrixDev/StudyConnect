package com.studyconnect.client.network.udp;

import com.studyconnect.common.protocol.MediaPacket;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VideoFrameAssemblerTest {
    private final byte[] callId = MediaPacket.callIdBytes(UUID.randomUUID().toString());
    private final VideoFrameAssembler assembler = new VideoFrameAssembler(callId);

    @Test
    void reassemblesChunksInOrder() {
        byte[] frame = randomBytes(3000);
        List<byte[]> packets = VideoTransport.fragment(callId, 1, frame);
        assertEquals(3, packets.size());

        assertNull(accept(packets.get(0), 0));
        assertNull(accept(packets.get(1), 0));
        assertArrayEquals(frame, accept(packets.get(2), 0));
        assertEquals(0, assembler.pendingFrames());
    }

    @Test
    void reassemblesOutOfOrderChunks() {
        byte[] frame = randomBytes(10 * MediaPacket.MAX_VIDEO_CHUNK + 17);
        List<byte[]> packets = new ArrayList<>(VideoTransport.fragment(callId, 7, frame));
        Collections.shuffle(packets, new Random(42));

        byte[] result = null;
        for (int index = 0; index < packets.size(); index++) {
            result = accept(packets.get(index), 0);
            if (index < packets.size() - 1) assertNull(result);
        }
        assertArrayEquals(frame, result);
    }

    @Test
    void dropsFrameWithMissingChunkAfterTimeout() {
        List<byte[]> packets = VideoTransport.fragment(callId, 1, randomBytes(3000));
        assertNull(accept(packets.get(0), 0));
        assertNull(accept(packets.get(1), 0));
        assertEquals(1, assembler.pendingFrames());

        // Mảnh cuối đến quá muộn: frame cũ đã bị bỏ, mảnh lẻ không thể tạo thành frame.
        long late = VideoFrameAssembler.FRAME_TIMEOUT_MILLIS + 1;
        assertNull(accept(packets.get(2), late));
        assertEquals(1, assembler.pendingFrames());

        // Frame tiếp theo vẫn ghép bình thường.
        byte[] next = randomBytes(500);
        assertArrayEquals(next, accept(VideoTransport.fragment(callId, 2, next).get(0), late));
    }

    @Test
    void newerCompletedFrameDropsOlderIncompleteFrame() {
        List<byte[]> older = VideoTransport.fragment(callId, 5, randomBytes(2500));
        byte[] newer = randomBytes(800);

        assertNull(accept(older.get(0), 0));
        assertArrayEquals(newer, accept(VideoTransport.fragment(callId, 6, newer).get(0), 0));
        assertEquals(0, assembler.pendingFrames());

        assertNull(accept(older.get(1), 0));
        assertNull(accept(older.get(2), 0));
        assertEquals(0, assembler.pendingFrames());
    }

    @Test
    void ignoresDuplicateChunksAndRepeatedFrames() {
        byte[] frame = randomBytes(2000);
        List<byte[]> packets = VideoTransport.fragment(callId, 3, frame);

        assertNull(accept(packets.get(0), 0));
        assertNull(accept(packets.get(0), 0));
        assertArrayEquals(frame, accept(packets.get(1), 0));
        assertNull(accept(packets.get(0), 0));
        assertNull(accept(packets.get(1), 0));
        assertEquals(0, assembler.pendingFrames());
    }

    @Test
    void keepsOnlyAFewIncompleteFrames() {
        for (int frameId = 1; frameId <= 10; frameId++) {
            accept(VideoTransport.fragment(callId, frameId, randomBytes(2000)).get(0), frameId);
            assertTrue(assembler.pendingFrames() <= VideoFrameAssembler.MAX_PENDING_FRAMES);
        }
        assertEquals(VideoFrameAssembler.MAX_PENDING_FRAMES, assembler.pendingFrames());
    }

    @Test
    void dropsFrameWhenChunkCountDisagrees() {
        byte[] data = randomBytes(10);
        assertNull(accept(chunk(callId, 4, 0, 3, data), 0));
        assertNull(accept(chunk(callId, 4, 1, 2, data), 0));
        assertEquals(0, assembler.pendingFrames());
    }

    @Test
    void rejectsMalformedPackets() {
        byte[] data = randomBytes(10);
        byte[] otherCall = MediaPacket.callIdBytes(UUID.randomUUID().toString());

        assertNull(accept(chunk(otherCall, 1, 0, 1, data), 0), "callId khác");
        assertNull(accept(VideoTransport.keepAlivePacket(callId), 0), "gói giữ kết nối");
        assertNull(accept(new byte[MediaPacket.VIDEO_HEADER_LENGTH], 0), "chỉ có header");
        assertNull(accept(new byte[10], 0), "ngắn hơn callId");
        assertNull(accept(chunk(callId, 1, 5, 1, data), 0), "chunkIndex >= chunkCount");
        assertNull(accept(chunk(callId, 1, 0, 0, data), 0), "chunkCount = 0");
        assertNull(accept(chunk(callId, 1, 0, MediaPacket.MAX_VIDEO_CHUNKS + 1, data), 0), "chunkCount > 256");
        assertNull(accept(chunk(callId, 1, 0, 1, randomBytes(MediaPacket.MAX_VIDEO_CHUNK + 1)), 0),
                "mảnh lớn hơn 1200 byte");
        assertEquals(0, assembler.pendingFrames());
    }

    @Test
    void fragmentRejectsEmptyOrOversizedFrames() {
        assertTrue(VideoTransport.fragment(callId, 1, new byte[0]).isEmpty());
        int max = MediaPacket.MAX_VIDEO_CHUNK * MediaPacket.MAX_VIDEO_CHUNKS;
        assertEquals(MediaPacket.MAX_VIDEO_CHUNKS, VideoTransport.fragment(callId, 1, new byte[max]).size());
        assertTrue(VideoTransport.fragment(callId, 1, new byte[max + 1]).isEmpty());

        for (byte[] packet : VideoTransport.fragment(callId, 1, randomBytes(5000))) {
            assertTrue(packet.length <= MediaPacket.VIDEO_HEADER_LENGTH + MediaPacket.MAX_VIDEO_CHUNK);
        }
    }

    private byte[] accept(byte[] packet, long now) {
        return assembler.accept(packet, 0, packet.length, now);
    }

    /** Tự dựng header để tạo được cả gói sai mà MediaPacket.videoChunk không cho phép. */
    private static byte[] chunk(byte[] callId, int frameId, int index, int count, byte[] payload) {
        return ByteBuffer.allocate(MediaPacket.VIDEO_HEADER_LENGTH + payload.length)
                .put(callId)
                .putInt(frameId)
                .putShort((short) index)
                .putShort((short) count)
                .put(payload)
                .array();
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new Random(length).nextBytes(bytes);
        return bytes;
    }
}
