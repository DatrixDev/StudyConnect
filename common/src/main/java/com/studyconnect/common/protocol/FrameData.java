package com.studyconnect.common.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Ghi/đọc trường data của frame TCP.
 *
 * <p>Dữ liệu ngắn (mã hóa dưới 65535 byte) ghi đúng như {@code writeUTF} trước đây nên
 * frame không đổi. Dữ liệu dài hơn (danh sách bài viết lớn, câu trả lời dài...) trước đây
 * làm {@code writeUTF} ném lỗi giữa frame và lệch luồng; nay ghi dấu 0xFFFF, độ dài int
 * và các byte UTF-8.</p>
 */
public final class FrameData {
    /** Giới hạn khi đọc để một frame hỏng/độc hại không chiếm hết bộ nhớ. */
    public static final int MAX_DATA_BYTES = 16 * 1024 * 1024;
    private static final int LONG_MARKER = 0xFFFF;

    private FrameData() {
    }

    public static void write(DataOutputStream output, String value) throws IOException {
        String text = value == null ? "" : value;
        if (modifiedUtfLength(text) < LONG_MARKER) {
            output.writeUTF(text);
            return;
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_DATA_BYTES) {
            throw new IOException("Dữ liệu gửi đi quá lớn (" + bytes.length + " byte)");
        }
        output.writeShort(LONG_MARKER);
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    public static String read(DataInputStream input) throws IOException {
        int length = input.readUnsignedShort();
        if (length == LONG_MARKER) {
            int size = input.readInt();
            if (size < 0 || size > MAX_DATA_BYTES) {
                throw new IOException("Kích thước dữ liệu không hợp lệ: " + size);
            }
            byte[] bytes = new byte[size];
            input.readFully(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        }
        byte[] encoded = new byte[length + 2];
        encoded[0] = (byte) (length >>> 8);
        encoded[1] = (byte) length;
        input.readFully(encoded, 2, length);
        return new DataInputStream(new ByteArrayInputStream(encoded)).readUTF();
    }

    /** Số byte mà writeUTF dùng cho chuỗi (UTF-8 biến thể của Java). */
    static int modifiedUtfLength(String text) {
        int length = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0001 && c <= 0x007F) {
                length += 1;
            } else if (c <= 0x07FF) {
                length += 2;
            } else {
                length += 3;
            }
        }
        return length;
    }

    /** Mã hóa trước toàn bộ trường data để có thể từ chối dữ liệu quá lớn trước khi ghi frame. */
    public static byte[] encode(String value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        write(new DataOutputStream(bytes), value);
        return bytes.toByteArray();
    }
}
