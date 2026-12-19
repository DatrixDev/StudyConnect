package com.studyconnect.server.network.file;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.util.AiFormats;
import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.util.ServerConfig;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.UUID;

/**
 * Nhận tệp người dùng gửi cho Nexora AI (thao tác UPLOAD_AI_ATTACHMENT trên File Server).
 *
 * <p>Chỉ nhận định dạng trong {@link AiFormats}. Kiểu tệp được xác định bằng phần mở rộng rồi kiểm tra
 * nội dung thật (chữ ký PDF/ZIP/OLE/ảnh, UTF-8 hợp lệ cho văn bản và mã nguồn); MIME do Server đặt, không tin
 * giá trị client gửi. Tệp được ghi vào tên ngẫu nhiên trong thư mục AI, không dùng tên gốc làm đường dẫn.
 */
public class AiFileUploadHandler {
    /** Kiểm tra phiên đăng nhập và quyền dùng AI, trả về userId. */
    interface UserCheck {
        long requireUser(String token) throws SQLException;
    }

    /** Ghi tệp đã nhận vào database, trả về mã tệp. */
    interface Recorder {
        long create(long userId, String originalName, String mimeType, long sizeBytes, String storagePath)
                throws SQLException;
    }

    private static final byte[] PDF = {'%', 'P', 'D', 'F', '-'};
    private static final byte[] ZIP = {'P', 'K', 3, 4};
    private static final byte[] OLE = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] BMP = {'B', 'M'};
    private static final byte[] TIFF_LE = {'I', 'I', '*', 0};
    private static final byte[] TIFF_BE = {'M', 'M', 0, '*'};
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};

    private final UserCheck users;
    private final Recorder recorder;
    private final Path uploadDirectory;
    private final long maxBytes;

    public AiFileUploadHandler(AuthService authService) {
        this(authService, Paths.get(ServerConfig.current().getAiUploadDirectory()),
                ServerConfig.current().getAiMaxPdfMb() * 1024L * 1024L);
    }

    public AiFileUploadHandler(AuthService authService, Path uploadDirectory, long maxBytes) {
        this(token -> {
            // Kiểm tra trạng thái tài khoản (bị khóa thì không được tải lên), quyền dùng AI và hạn chế đang có.
            long userId = authService.requireActiveUser(token);
            PermissionService.getDefault().require(userId, Permission.AI_CHAT);
            return userId;
        }, new AiAttachmentDAO()::create, uploadDirectory, maxBytes);
    }

    AiFileUploadHandler(UserCheck users, Recorder recorder, Path uploadDirectory, long maxBytes) {
        this.users = users;
        this.recorder = recorder;
        this.uploadDirectory = uploadDirectory.toAbsolutePath().normalize();
        this.maxBytes = maxBytes;
    }

    public void handleUpload(DataInputStream input, DataOutputStream output) throws IOException {
        Path temporaryFile = null;
        Path destinationFile = null;
        boolean savedToDatabase = false;
        try {
            String token = input.readUTF();
            long userId = users.requireUser(token);

            String receivedName = input.readUTF();
            input.readUTF(); // MIME client gửi: bỏ qua, Server tự xác định.
            long fileSize = input.readLong();

            AiFormats.Format format = validateName(receivedName);
            if (fileSize <= 0 || fileSize > maxBytes) {
                throw new IllegalArgumentException("Tệp gửi Nexora AI phải có dung lượng từ 1 byte đến "
                        + (maxBytes / (1024 * 1024)) + " MB");
            }

            Files.createDirectories(uploadDirectory);
            String storedName = UUID.randomUUID() + "." + format.extension();
            temporaryFile = uploadDirectory.resolve(storedName + ".part").normalize();
            destinationFile = uploadDirectory.resolve(storedName).normalize();

            receive(input, temporaryFile, fileSize);
            verifyContent(temporaryFile, format);
            try {
                Files.move(temporaryFile, destinationFile, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryFile, destinationFile);
            }

            long attachmentId = recorder.create(userId, receivedName, format.mimeType(), fileSize,
                    destinationFile.toString());
            savedToDatabase = true;

            output.writeBoolean(true);
            output.writeUTF("Đã tải tệp lên Nexora AI");
            output.writeLong(attachmentId);
            output.flush();
            System.out.println("[NEXORA][UPLOAD] User=" + userId + ", attachmentId=" + attachmentId
                    + ", type=" + format.extension() + ", bytes=" + fileSize);
        } catch (SecurityException | IllegalArgumentException | SQLException | IOException exception) {
            System.err.println("[NEXORA][UPLOAD] Từ chối: " + exception.getMessage());
            output.writeBoolean(false);
            output.writeUTF(exception.getMessage() == null ? "Tải tệp lên Nexora AI thất bại" : exception.getMessage());
            output.writeLong(0L);
            output.flush();
        } finally {
            if (!savedToDatabase) {
                deleteQuietly(temporaryFile);
                deleteQuietly(destinationFile);
            }
        }
    }

    static AiFormats.Format validateName(String name) {
        if (name == null || name.isBlank() || name.length() > 255 || name.contains("/") || name.contains("\\")
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Tên tệp không hợp lệ");
        }
        return AiFormats.forFileName(name).orElseThrow(() -> new IllegalArgumentException(
                "Nexora AI chưa hỗ trợ định dạng này. Định dạng hỗ trợ: " + String.join(", ", AiFormats.extensions())));
    }

    private static void receive(DataInputStream input, Path target, long size) throws IOException {
        try (OutputStream fileOutput = new BufferedOutputStream(Files.newOutputStream(target,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))) {
            byte[] buffer = new byte[8192];
            long remaining = size;
            while (remaining > 0) {
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) throw new EOFException("Client ngắt kết nối khi đang tải tệp lên");
                fileOutput.write(buffer, 0, read);
                remaining -= read;
            }
        }
    }

    /** Nội dung phải đúng với phần mở rộng: tệp đổi đuôi hoặc tệp nhị phân giả làm văn bản bị từ chối. */
    static void verifyContent(Path file, AiFormats.Format format) throws IOException {
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(16);
        }
        boolean valid = switch (format.extension()) {
            case "pdf" -> startsWith(head, PDF);
            case "docx", "xlsx", "pptx" -> startsWith(head, ZIP);
            case "doc", "xls", "ppt" -> startsWith(head, OLE);
            case "png" -> startsWith(head, PNG);
            case "jpg", "jpeg" -> startsWith(head, JPEG);
            case "bmp" -> startsWith(head, BMP);
            case "tif", "tiff" -> startsWith(head, TIFF_LE) || startsWith(head, TIFF_BE);
            case "webp" -> startsWith(head, RIFF) && head.length >= 12
                    && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P';
            default -> format.plainText() && isUtf8Text(file);
        };
        if (!valid) {
            throw new IOException(format.plainText()
                    ? "Tệp ." + format.extension() + " phải là văn bản UTF-8"
                    : "Nội dung tệp không đúng định dạng ." + format.extension());
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        return data.length >= prefix.length && Arrays.equals(Arrays.copyOf(data, prefix.length), prefix);
    }

    /** UTF-8 hợp lệ (có thể có BOM) và không chứa byte NUL. */
    static boolean isUtf8Text(Path file) throws IOException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer bytes = ByteBuffer.allocate(16 * 1024);
        CharBuffer chars = CharBuffer.allocate(32 * 1024);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) >= 0) {
                for (int i = 0; i < read; i++) {
                    if (chunk[i] == 0) return false;
                }
                bytes.put(chunk, 0, read);
                bytes.flip();
                if (decoder.decode(bytes, chars, false).isError()) return false;
                chars.clear();
                bytes.compact();
            }
            bytes.flip();
            if (decoder.decode(bytes, chars, true).isError()) return false;
            chars.clear();
            return !decoder.flush(chars).isError();
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            System.err.println("[NEXORA] Không thể dọn tệp tạm: " + path.getFileName());
        }
    }
}
