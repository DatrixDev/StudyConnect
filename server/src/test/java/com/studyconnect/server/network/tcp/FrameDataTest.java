package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.FrameData;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrameDataTest {

    @Test
    void shortDataKeepsTheExistingWriteUtfFormat() throws IOException {
        String value = "Xin chào 👋 \u0000 StudyConnect";
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        new DataOutputStream(expected).writeUTF(value);

        assertArrayEquals(expected.toByteArray(), FrameData.encode(value));
        assertEquals(value, read(FrameData.encode(value)));
        assertEquals("", read(FrameData.encode(null)));
    }

    @Test
    void dataLargerThanWriteUtfLimitRoundTripsAndKeepsStreamAligned() throws IOException {
        String large = "Bài viết tiếng Việt có dấu 📚 ".repeat(4000);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.write(FrameData.encode(large));
        output.writeLong(42L);

        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(large, FrameData.read(input));
        assertEquals(42L, input.readLong());
    }

    @Test
    void rejectsOversizedLengthWhenReading() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeShort(0xFFFF);
        output.writeInt(FrameData.MAX_DATA_BYTES + 1);

        assertThrows(IOException.class, () -> read(bytes.toByteArray()));
    }

    private static String read(byte[] encoded) throws IOException {
        return FrameData.read(new DataInputStream(new ByteArrayInputStream(encoded)));
    }
}
