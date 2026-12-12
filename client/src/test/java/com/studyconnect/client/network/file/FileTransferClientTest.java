package com.studyconnect.client.network.file;

import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.util.JsonUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileTransferClientTest {
    private static final String TOKEN = "test-token";
    private static final Duration LIMIT = Duration.ofSeconds(20);

    @TempDir
    Path tempDir;

    private ServerSocket serverSocket;
    private Thread serverThread;

    @AfterEach
    void tearDown() throws Exception {
        if (serverSocket != null) {
            serverSocket.close();
        }
        if (serverThread != null) {
            serverThread.join(5000);
        }
    }

    /** Máy chủ giả: nhận một kết nối và xử lý theo kịch bản của từng test. */
    private FileTransferClient startServer(ServerScript script) throws IOException {
        serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        serverThread = new Thread(() -> {
            try (Socket socket = serverSocket.accept()) {
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                script.handle(input, output);
                output.flush();
            } catch (IOException ignored) {
                // Kết nối bị đóng theo kịch bản.
            }
        }, "fake-file-server");
        serverThread.setDaemon(true);
        serverThread.start();
        return new FileTransferClient("127.0.0.1", serverSocket.getLocalPort());
    }

    private File tempFile(String name, int size) throws IOException {
        byte[] bytes = new byte[size];
        for (int index = 0; index < size; index++) {
            bytes[index] = (byte) index;
        }
        Path path = tempDir.resolve(name);
        Files.write(path, bytes);
        return path.toFile();
    }

    @Test
    void percentStaysWithinBoundsAndOnlyReachesHundredWhenComplete() {
        assertEquals(0, FileTransferClient.percent(0, 100));
        assertEquals(0, FileTransferClient.percent(50, 0));
        assertEquals(0, FileTransferClient.percent(-5, 100));
        assertEquals(50, FileTransferClient.percent(50, 100));
        assertEquals(99, FileTransferClient.percent(999, 1000));
        assertEquals(99, FileTransferClient.percent(Long.MAX_VALUE - 1, Long.MAX_VALUE));
        assertEquals(100, FileTransferClient.percent(100, 100));
        assertEquals(100, FileTransferClient.percent(150, 100));
        assertEquals(33, FileTransferClient.percent(1, 3));
    }

    @Test
    void transferFailureDescribesTheProblem() {
        assertEquals(
                "Không thể tải tệp đính kèm: File Server không phản hồi (hết thời gian chờ).",
                FileTransferClient.transferFailure("tải tệp đính kèm", new SocketTimeoutException()).getMessage()
        );
        assertTrue(FileTransferClient.transferFailure("x", new ConnectException())
                .getMessage().contains("không kết nối được tới File Server"));
        assertTrue(FileTransferClient.transferFailure("x", new SocketException("reset"))
                .getMessage().contains("mất kết nối tới File Server"));
    }

    @Test
    void downloadReportsProgressAndReturnsBytes() throws Exception {
        byte[] content = new byte[50_000];
        for (int index = 0; index < content.length; index++) {
            content[index] = (byte) (index * 7);
        }
        FileTransferClient client = startServer((input, output) -> {
            assertEquals("DOWNLOAD_POST_ATTACHMENT", input.readUTF());
            assertEquals(TOKEN, input.readUTF());
            assertEquals(12L, input.readLong());
            output.writeBoolean(true);
            output.writeUTF("OK");
            output.writeLong(content.length);
            output.write(content);
        });

        List<Integer> percents = Collections.synchronizedList(new ArrayList<>());
        byte[] received = assertTimeoutPreemptively(LIMIT, () -> client.download(
                12L, TOKEN, (done, total) -> percents.add(FileTransferClient.percent(done, total))));

        assertArrayEquals(content, received);
        assertEquals(0, percents.get(0));
        assertEquals(100, percents.get(percents.size() - 1));
        for (int index = 1; index < percents.size(); index++) {
            assertTrue(percents.get(index) > percents.get(index - 1), "tiến độ phải tăng dần");
        }
    }

    @Test
    void disconnectDuringDownloadFailsWithClearMessageInsteadOfHanging() throws Exception {
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readLong();
            output.writeBoolean(true);
            output.writeUTF("OK");
            output.writeLong(100_000);
            output.write(new byte[1000]);
            output.flush();
            // Đóng kết nối khi mới gửi được một phần tệp.
        });

        IOException error = assertThrows(IOException.class,
                () -> assertTimeoutPreemptively(LIMIT, () -> client.download(5L, TOKEN)));
        assertTrue(error.getMessage().contains("mất kết nối tới File Server"), error.getMessage());
    }

    @Test
    void downloadRejectedByServerShowsServerMessage() throws Exception {
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readLong();
            output.writeBoolean(false);
            output.writeUTF("Tệp đính kèm không tồn tại");
        });

        IOException error = assertThrows(IOException.class,
                () -> assertTimeoutPreemptively(LIMIT, () -> client.download(5L, TOKEN)));
        assertEquals("Tệp đính kèm không tồn tại", error.getMessage());
    }

    @Test
    void uploadSendsHeaderAndContentAndParsesAttachment() throws Exception {
        File file = tempFile("notes.txt", 20_000);
        byte[] expected = Files.readAllBytes(file.toPath());
        FileTransferClient client = startServer((input, output) -> {
            assertEquals("UPLOAD_POST_ATTACHMENT", input.readUTF());
            assertEquals(TOKEN, input.readUTF());
            assertEquals("notes.txt", input.readUTF());
            input.readUTF();
            long size = input.readLong();
            byte[] bytes = new byte[(int) size];
            input.readFully(bytes);
            assertArrayEquals(expected, bytes);
            output.writeBoolean(true);
            output.writeUTF("OK");
            output.writeUTF(JsonUtils.toJson(new PostAttachmentDTO(77, "notes.txt", "text/plain", "FILE", size)));
        });

        List<Integer> percents = Collections.synchronizedList(new ArrayList<>());
        PostAttachmentDTO attachment = assertTimeoutPreemptively(LIMIT, () -> client.upload(
                file, TOKEN, (done, total) -> percents.add(FileTransferClient.percent(done, total))));

        assertEquals(77, attachment.getId());
        assertEquals(100, percents.get(percents.size() - 1));
    }

    @Test
    void uploadRejectedByServerShowsServerMessage() throws Exception {
        File file = tempFile("big.png", 4096);
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readUTF();
            input.readUTF();
            long size = input.readLong();
            // Từ chối ngay khi đọc xong phần đầu, trước khi nhận nội dung tệp.
            output.writeBoolean(false);
            output.writeUTF("Ảnh đại diện không được vượt quá 5 MB");
            output.writeUTF("");
            output.flush();
            // Bỏ qua phần còn lại để đóng kết nối êm (tránh RST xóa phản hồi trên Windows).
            input.skipNBytes(size);
        });

        IOException error = assertThrows(IOException.class,
                () -> assertTimeoutPreemptively(LIMIT, () -> client.uploadAvatar(file, TOKEN, null)));
        assertEquals("Ảnh đại diện không được vượt quá 5 MB", error.getMessage());
    }

    @Test
    void serverClosingBeforeUploadResponseFailsWithClearMessage() throws Exception {
        File file = tempFile("notes.txt", 8000);
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readUTF();
            input.readUTF();
            long size = input.readLong();
            input.readFully(new byte[(int) size]);
            // Đóng kết nối mà không trả lời.
        });

        IOException error = assertThrows(IOException.class,
                () -> assertTimeoutPreemptively(LIMIT, () -> client.upload(file, TOKEN)));
        assertTrue(error.getMessage().startsWith("Không thể tải lên tệp notes.txt"), error.getMessage());
        assertTrue(error.getMessage().contains("File Server"), error.getMessage());
    }

    @Test
    void unreachableServerFailsWithClearMessage() throws Exception {
        ServerSocket probe = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        int freePort = probe.getLocalPort();
        probe.close();
        FileTransferClient client = new FileTransferClient("127.0.0.1", freePort);

        IOException error = assertThrows(IOException.class,
                () -> assertTimeoutPreemptively(LIMIT, () -> client.download(1L, TOKEN)));
        assertTrue(error.getMessage().contains("không kết nối được tới File Server"), error.getMessage());
    }

    @Test
    void avatarValidationRejectsWrongTypeAndEmptyFile() throws Exception {
        File text = tempFile("avatar.txt", 10);
        File empty = tempFile("avatar.png", 0);
        File ok = tempFile("avatar.JPG", 10);

        assertEquals("Ảnh đại diện phải là PNG, JPG hoặc GIF", assertThrows(
                IllegalArgumentException.class, () -> FileTransferClient.validateAvatarFile(text)).getMessage());
        assertEquals("Tệp ảnh không có dữ liệu", assertThrows(
                IllegalArgumentException.class, () -> FileTransferClient.validateAvatarFile(empty)).getMessage());
        FileTransferClient.validateAvatarFile(ok);
    }

    @FunctionalInterface
    private interface ServerScript {
        void handle(DataInputStream input, DataOutputStream output) throws IOException;
    }
}
