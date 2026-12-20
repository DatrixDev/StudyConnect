package com.studyconnect.server.network.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiFileUploadHandlerTest {
    @TempDir
    Path directory;
    private final List<String[]> recorded = new ArrayList<>();

    private record Result(boolean ok, String message, long id) {
    }

    private Result upload(String token, String name, byte[] content) throws IOException {
        return upload(token, name, content, content.length);
    }

    private Result upload(String token, String name, byte[] content, long declaredSize) throws IOException {
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(request);
        out.writeUTF(token);
        out.writeUTF(name);
        out.writeUTF("application/x-client-claims-anything");
        out.writeLong(declaredSize);
        out.write(content);
        out.flush();
        AiFileUploadHandler handler = new AiFileUploadHandler(t -> {
            if (!"good".equals(t)) throw new SecurityException("Phiên đăng nhập không hợp lệ");
            return 7;
        }, (userId, original, mime, size, path) -> {
            recorded.add(new String[]{String.valueOf(userId), original, mime, String.valueOf(size), path});
            return recorded.size();
        }, directory, 1024 * 1024);
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        handler.handleUpload(new DataInputStream(new ByteArrayInputStream(request.toByteArray())),
                new DataOutputStream(response));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(response.toByteArray()));
        return new Result(in.readBoolean(), in.readUTF(), in.readLong());
    }

    private long filesOnDisk() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.count();
        }
    }

    @Test
    void acceptsEverySupportedKindWithMatchingContentAndSetsMimeItself() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
        byte[] webp = {'R', 'I', 'F', 'F', 1, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        byte[] ole = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0};
        Object[][] cases = {
                {"de-cuong.pdf", "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), "application/pdf"},
                {"bai-tap.PNG", png, "image/png"},
                {"anh.jpg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0}, "image/jpeg"},
                {"anh.webp", webp, "image/webp"},
                {"bang.xlsx", new byte[]{'P', 'K', 3, 4, 20, 0}, null},
                {"cu.doc", ole, "application/msword"},
                {"ghi-chu.md", "# Tiêu đề\n\n- Ngăn xếp".getBytes(StandardCharsets.UTF_8), null},
                {"Main.java", "\uFEFFclass Main { String s = \"Xin chào\"; }".getBytes(StandardCharsets.UTF_8), null},
        };
        for (Object[] c : cases) {
            Result result = upload("good", (String) c[0], (byte[]) c[1]);
            assertTrue(result.ok(), c[0] + ": " + result.message());
            String[] row = recorded.get(recorded.size() - 1);
            assertEquals(c[0], row[1], "Giữ tên gốc để hiển thị");
            if (c[2] != null) assertEquals(c[2], row[2]);
            Path stored = Path.of(row[4]);
            assertEquals(directory.toAbsolutePath().normalize(), stored.getParent(), "Lưu trong thư mục AI");
            assertFalse(stored.getFileName().toString().contains("bai-tap"), "Tên lưu là ngẫu nhiên");
        }
        assertEquals(cases.length, filesOnDisk(), "Không còn tệp .part");
    }

    @Test
    void rejectsDisguisedOrUnsupportedFilesAndCleansUp() throws Exception {
        Object[][] bad = {
                {"virus.exe", new byte[]{'M', 'Z', 0, 0}, "chưa hỗ trợ"},
                {"anh.png", "%PDF-1.4".getBytes(StandardCharsets.US_ASCII), "không đúng định dạng"},
                {"bao-cao.pdf", new byte[]{'P', 'K', 3, 4}, "không đúng định dạng"},
                {"notes.txt", new byte[]{'a', 0, 'b'}, "UTF-8"},
                {"latin1.csv", new byte[]{'c', (byte) 0xE9, ','}, "UTF-8"},
                {"../../etc/passwd.txt", "x".getBytes(StandardCharsets.UTF_8), "Tên tệp không hợp lệ"},
                {"..\\boot.ini.txt", "x".getBytes(StandardCharsets.UTF_8), "Tên tệp không hợp lệ"},
        };
        for (Object[] c : bad) {
            Result result = upload("good", (String) c[0], (byte[]) c[1]);
            assertFalse(result.ok(), (String) c[0]);
            assertTrue(result.message().contains((String) c[2]), c[0] + ": " + result.message());
        }
        Result tooBig = upload("good", "big.txt", new byte[0], 2L * 1024 * 1024);
        assertFalse(tooBig.ok());
        assertTrue(tooBig.message().contains("1 MB"), tooBig.message());
        Result truncated = upload("good", "cut.txt", "abc".getBytes(StandardCharsets.UTF_8), 10);
        assertFalse(truncated.ok(), "Client ngắt giữa chừng");
        Result stranger = upload("stolen", "a.txt", "x".getBytes(StandardCharsets.UTF_8));
        assertFalse(stranger.ok());
        assertTrue(recorded.isEmpty());
        assertEquals(0, filesOnDisk(), "Tệp bị từ chối không để lại gì");
    }
}
