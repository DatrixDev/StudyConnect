package com.studyconnect.client.network.file;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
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
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;


class DocumentTransferClientTest {
    private static final String TOKEN = "test-token";
    private static final Duration LIMIT = Duration.ofSeconds(20);

    @TempDir
    Path tempDir;

    private ServerSocket serverSocket;
    private Thread serverThread;

    @AfterEach
    void tearDown() throws Exception {
        if (serverSocket != null) serverSocket.close();
        if (serverThread != null) serverThread.join(5000);
    }

    interface Script {
        void handle(DataInputStream input, DataOutputStream output) throws IOException;
    }

    private FileTransferClient startServer(Script script) throws IOException {
        serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        serverThread = new Thread(() -> {
            try (Socket socket = serverSocket.accept()) {
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                script.handle(input, output);
                output.flush();
            } catch (IOException ignored) {

            }
        }, "fake-document-server");
        serverThread.setDaemon(true);
        serverThread.start();
        return new FileTransferClient("127.0.0.1", serverSocket.getLocalPort());
    }

    @Test
    void uploadSendsMetadataBeforeBytesAndParsesDocument() throws Exception {
        byte[] content = "%PDF-1.4 bai giang".getBytes(StandardCharsets.US_ASCII);
        Path file = tempDir.resolve("bai-giang.pdf");
        Files.write(file, content);
        AtomicReference<String> seen = new AtomicReference<>();
        FileTransferClient client = startServer((input, output) -> {
            String operation = input.readUTF();
            String token = input.readUTF();
            DocumentCommandDTO meta = JsonUtils.fromJson(input.readUTF(), DocumentCommandDTO.class);
            String name = input.readUTF();
            input.readUTF(); // MIME (Server bỏ qua)
            long length = input.readLong();
            byte[] received = new byte[(int) length];
            input.readFully(received);
            seen.set(operation + "|" + token + "|" + meta.getTitle() + "|" + meta.getRequestId() + "|" + name
                    + "|" + new String(received, StandardCharsets.US_ASCII));
            DocumentDTO document = new DocumentDTO();
            document.setId(42);
            document.setTitle(meta.getTitle());
            output.writeBoolean(true);
            output.writeUTF("OK");
            output.writeUTF(JsonUtils.toJson(document));
        });
        DocumentCommandDTO meta = new DocumentCommandDTO();
        meta.setTitle("Bài giảng 1");
        meta.setSubject("Mạng máy tính");
        meta.setVisibility(DocumentDTO.PUBLIC);
        meta.setRequestId(UUID.randomUUID().toString());
        List<Integer> progress = new CopyOnWriteArrayList<>();

        DocumentDTO result = assertTimeoutPreemptively(LIMIT, () -> client.uploadDocument(file.toFile(), meta, TOKEN,
                (sent, total) -> progress.add(FileTransferClient.percent(sent, total))));

        assertEquals(42, result.getId());
        assertEquals("UPLOAD_DOCUMENT|" + TOKEN + "|Bài giảng 1|" + meta.getRequestId() + "|bai-giang.pdf|"
                + new String(content, StandardCharsets.US_ASCII), seen.get());
        assertEquals(100, progress.get(progress.size() - 1));
    }

    @Test
    void uploadSurfacesServerRejection() throws Exception {
        Path file = tempDir.resolve("a.txt");
        Files.writeString(file, "noi dung");
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readUTF();
            input.readUTF();
            input.readUTF();
            input.readFully(new byte[(int) input.readLong()]);

            output.writeBoolean(false);
            output.writeUTF("Bạn không còn là thành viên nhóm học tập này");
            output.writeUTF("");
        });
        DocumentCommandDTO meta = new DocumentCommandDTO();
        meta.setRequestId(UUID.randomUUID().toString());
        IOException error = assertThrows(IOException.class,
                () -> client.uploadDocument(file.toFile(), meta, TOKEN, null));
        assertTrue(error.getMessage().contains("không còn là thành viên"), error.getMessage());
    }

    @Test
    void downloadWritesTargetWithoutTouchingOtherFiles() throws Exception {
        byte[] content = new byte[50_000];
        for (int i = 0; i < content.length; i++) content[i] = (byte) (i * 7);
        Path neighbour = tempDir.resolve("tai-lieu.pdf.part");
        Files.writeString(neighbour, "tệp riêng của người dùng");
        FileTransferClient client = startServer((input, output) -> {
            assertEquals("DOWNLOAD_DOCUMENT", input.readUTF());
            input.readUTF();
            assertEquals(9L, input.readLong());
            output.writeBoolean(true);
            output.writeUTF("");
            output.writeLong(content.length);
            output.write(content);
        });
        Path target = tempDir.resolve("tai-lieu.pdf");
        List<Integer> progress = new CopyOnWriteArrayList<>();

        assertTimeoutPreemptively(LIMIT, () -> client.downloadDocument(9, TOKEN, target,
                (received, total) -> progress.add(FileTransferClient.percent(received, total))));

        assertArrayEquals(content, Files.readAllBytes(target));
        assertEquals("tệp riêng của người dùng", Files.readString(neighbour));
        assertEquals(100, progress.get(progress.size() - 1));
        assertNoTempFiles();
    }

    @Test
    void interruptedDownloadKeepsExistingTargetAndRemovesTempFile() throws Exception {
        Path target = tempDir.resolve("cu.docx");
        Files.writeString(target, "bản cũ");
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readLong();
            output.writeBoolean(true);
            output.writeUTF("");
            output.writeLong(10_000);
            output.write(new byte[100]);
            output.flush();

        });

        assertThrows(IOException.class, () -> client.downloadDocument(3, TOKEN, target, null));

        assertEquals("bản cũ", Files.readString(target));
        assertNoTempFiles();
    }

    @Test
    void cancelledDownloadStopsAndCleansUp() throws Exception {
        byte[] content = new byte[200_000];
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readLong();
            output.writeBoolean(true);
            output.writeUTF("");
            output.writeLong(content.length);
            try {
                output.write(content);
            } catch (IOException ignored) {

            }
        });
        Path target = tempDir.resolve("huy.pdf");

        assertThrows(CancellationException.class, () -> client.downloadDocument(5, TOKEN, target, (received, total) -> {
            if (received > 0) throw new CancellationException("Đã hủy");
        }));

        assertFalse(Files.exists(target));
        assertNoTempFiles();
    }

    @Test
    void downloadRejectionDoesNotCreateFiles() throws Exception {
        FileTransferClient client = startServer((input, output) -> {
            input.readUTF();
            input.readUTF();
            input.readLong();
            output.writeBoolean(false);
            output.writeUTF("Không tìm thấy tài liệu");
        });
        Path target = tempDir.resolve("doan.pdf");
        IOException error = assertThrows(IOException.class, () -> client.downloadDocument(77, TOKEN, target, null));
        assertEquals("Không tìm thấy tài liệu", error.getMessage());
        assertFalse(Files.exists(target));
        assertNoTempFiles();
    }

    @Test
    void previewReturnsModeAndBytes() throws Exception {
        byte[] text = "Chương 1\nGiới thiệu".getBytes(StandardCharsets.UTF_8);
        FileTransferClient client = startServer((input, output) -> {
            assertEquals("PREVIEW_DOCUMENT", input.readUTF());
            input.readUTF();
            input.readLong();
            output.writeBoolean(true);
            output.writeUTF("TEXT");
            output.writeLong(text.length);
            output.write(text);
        });
        FileTransferClient.Preview preview = assertTimeoutPreemptively(LIMIT, () -> client.previewDocument(4, TOKEN));
        assertEquals("TEXT", preview.mode());
        assertArrayEquals(text, preview.data());
    }

    @Test
    void rejectsInvalidArgumentsBeforeConnecting() {
        FileTransferClient client = new FileTransferClient("127.0.0.1", 1);
        assertThrows(IllegalArgumentException.class, () -> client.downloadDocument(0, TOKEN, tempDir.resolve("x"), null));
        assertThrows(IllegalArgumentException.class, () -> client.previewDocument(-1, TOKEN));
        File missing = tempDir.resolve("khong-co.pdf").toFile();
        DocumentCommandDTO meta = new DocumentCommandDTO();
        meta.setRequestId(UUID.randomUUID().toString());
        assertThrows(IllegalArgumentException.class, () -> client.uploadDocument(missing, meta, TOKEN, null));
    }

    private void assertNoTempFiles() throws IOException {
        try (Stream<Path> files = Files.list(tempDir)) {
            List<String> leftovers = files.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith(".studyconnect-")).toList();
            assertTrue(leftovers.isEmpty(), "Còn tệp tạm: " + leftovers);
        }
    }
}
