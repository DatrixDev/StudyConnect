package com.studyconnect.server.network.file;

import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.service.AuthService;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class FileUploadHandler implements Runnable {
    private static final long MAX_DOWNLOAD_SIZE =
            50L * 1024 * 1024;

    private static final long MAX_AVATAR_SIZE =
            5L * 1024 * 1024;

    
    private static final Set<String> AVATAR_EXTENSIONS =
            Set.of("png", "jpg", "jpeg", "gif");

    
    public static final String AVATAR_URL_PREFIX = "avatar:";

    private static final Set<String> IMAGE_EXTENSIONS =
            Set.of(
                    "png",
                    "jpg",
                    "jpeg",
                    "gif",
                    "webp"
            );

    private static final Set<String> DOCUMENT_EXTENSIONS =
            Set.of(
                    "pdf",
                    "doc",
                    "docx",
                    "xls",
                    "xlsx",
                    "ppt",
                    "pptx",
                    "txt"
            );

    private final Socket socket;
    private final AuthService authService;
    private final PostAttachmentDAO attachmentDAO;
    private final Settings settings;
    private final Path uploadDirectory;
    private final FileTransferServer.Transfer transfer;
    private final DocumentTransferHandler.Context documents;
    private final com.studyconnect.server.network.guard.ServerTls tls;
    private Socket activeSocket;

    public FileUploadHandler(Socket socket, Settings settings, FileTransferServer.Transfer transfer) {
        this(socket, settings, transfer, null);
    }

    public FileUploadHandler(Socket socket, Settings settings, FileTransferServer.Transfer transfer,
                             DocumentTransferHandler.Context documents) {
        this(socket, settings, transfer, documents, com.studyconnect.server.network.guard.ServerTls.disabled());
    }

    public FileUploadHandler(Socket socket, Settings settings, FileTransferServer.Transfer transfer,
                             DocumentTransferHandler.Context documents,
                             com.studyconnect.server.network.guard.ServerTls tls) {
        this.tls = tls;
        this.documents = documents;
        this.socket = socket;
        this.authService = new AuthService();
        this.attachmentDAO =
                new PostAttachmentDAO();
        this.settings = settings;
        this.uploadDirectory = settings.uploadDirectory();
        this.transfer = transfer;
    }

    /** Nhận biết TLS trên cùng cổng File Server; ghi socket dùng để gửi vào {@link #activeSocket}. */
    private java.io.InputStream openTls(Socket raw) throws IOException {
        com.studyconnect.server.network.guard.ServerTls.Opened opened = tls.open(raw, 15_000);
        activeSocket = opened.socket();
        return opened.input();
    }

    @Override
    public void run() {
        Path temporaryFile = null;
        Path destinationFile = null;
        boolean metadataSaved = false;

        try (
                Socket currentSocket = socket;

                DataInputStream input =
                        new DataInputStream(
                                new BufferedInputStream(
                                        countReceived(openTls(currentSocket))
                                )
                        );

                DataOutputStream output =
                        new DataOutputStream(
                                new BufferedOutputStream(
                                        countSent(activeSocket.getOutputStream())
                                )
                        )
        ) {
            try {
                String operation = input.readUTF();
                transfer.setOperation(operation);
                var maintenance = com.studyconnect.server.backup.MaintenanceMode.getDefault().state();
                if (maintenance.enabled()) throw new IllegalArgumentException(maintenance.userMessage());
                if("UPLOAD_AI_ATTACHMENT".equals(operation) ) {
                    AiFileUploadHandler aiFileUploadHandler = new AiFileUploadHandler(authService);
                    aiFileUploadHandler.handleUpload(input,output);
                    transfer.close();
                    return;
                }

                if (DocumentTransferHandler.handles(operation)) {

                    if (documents == null) throw new IllegalArgumentException("File Server chưa bật thư viện tài liệu");
                    new DocumentTransferHandler(documents, transfer).handle(operation, input, output);
                    return;
                }

                if ("DOWNLOAD_POST_ATTACHMENT".equals(operation)) {
                    handleDownload(input, output);
                    transfer.complete();
                    return;
                }

                if ("UPLOAD_AVATAR".equals(operation)) {
                    handleAvatarUpload(input, output);
                    transfer.complete();
                    return;
                }

                if ("DOWNLOAD_AVATAR".equals(operation)) {
                    handleAvatarDownload(input, output);
                    transfer.complete();
                    return;
                }

                if (!"UPLOAD_POST_ATTACHMENT".equals(operation)) {
                    throw new IllegalArgumentException(
                            "Thao tác truyền file không hợp lệ"
                    );
                }

                String token = input.readUTF();

                long uploaderId =
                        authService.requireActiveUser(token);
                PermissionService.getDefault().require(uploaderId, Permission.POST_CREATE);
                transfer.setUserId(uploaderId);

                String receivedName = input.readUTF();
                String receivedMimeType = input.readUTF();
                long fileLength = input.readLong();
                transfer.describe(receivedName, fileLength);

                FileInformation information =
                        validateFile(
                                receivedName,
                                receivedMimeType,
                                fileLength
                        );

                Files.createDirectories(uploadDirectory);

                String storedName =
                        UUID.randomUUID()
                                + "."
                                + information.extension();

                temporaryFile = uploadDirectory.resolve(
                        storedName + ".part"
                ).normalize();

                destinationFile = uploadDirectory.resolve(
                        storedName
                ).normalize();

                ensureInsideUploadDirectory(temporaryFile);
                ensureInsideUploadDirectory(destinationFile);

                receiveFile(
                        input,
                        temporaryFile,
                        fileLength
                );
                // Không tin phần mở rộng/MIME do Client gửi: kiểm chữ ký và cấu trúc tệp thật (spec §32).
                DocumentTransferHandler.verifyContent(temporaryFile, information.extension(),
                        "txt".equals(information.extension()));

                moveCompletedFile(
                        temporaryFile,
                        destinationFile
                );

                temporaryFile = null;

                PostAttachmentDTO attachment =
                        attachmentDAO.createTemporary(
                                uploaderId,
                                information.originalName(),
                                storedName,
                                information.mimeType(),
                                information.attachmentType(),
                                fileLength,
                                destinationFile.toString()
                        );
                metadataSaved = true;

                sendSuccess(
                        output,
                        attachment
                );
                transfer.complete();

                System.out.println(
                        "[FILE] User "
                                + uploaderId
                                + " đã upload "
                                + information.originalName()
                                + " ("
                                + fileLength
                                + " bytes)"
                );

            } catch (SecurityException exception) {
                deleteQuietly(temporaryFile);
                if (!metadataSaved) deleteQuietly(destinationFile);
                transfer.fail(exception.getMessage());

                sendError(
                        output,
                        exception.getMessage()
                );

            } catch (
                    IllegalArgumentException
                    | java.util.NoSuchElementException
                    | IOException
                    | SQLException exception
            ) {
                deleteQuietly(temporaryFile);
                if (!metadataSaved) deleteQuietly(destinationFile);
                transfer.fail(exception.getMessage() == null
                        ? exception.getClass().getSimpleName() : exception.getMessage());

                sendError(
                        output,
                        exception.getMessage() == null
                                ? "Không thể upload tệp"
                                : exception.getMessage()
                );
            }

        } catch (IOException exception) {
            deleteQuietly(temporaryFile);
            if (!metadataSaved) deleteQuietly(destinationFile);
            transfer.fail(exception.getMessage());

            System.err.println(
                    "Lỗi kết nối File Server: "
                            + exception.getMessage()
            );
        }
    }

    private FileInformation validateFile(
            String receivedName,
            String receivedMimeType,
            long fileLength
    ) {
        if (receivedName == null
                || receivedName.isBlank()) {
            throw new IllegalArgumentException(
                    "Tên tệp không hợp lệ"
            );
        }

        if (fileLength <= 0) {
            throw new IllegalArgumentException(
                    "Tệp không có dữ liệu"
            );
        }

        
        String originalName;

        try {
            originalName = Paths.get(
                    receivedName
            ).getFileName().toString();
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException(
                    "Tên tệp không hợp lệ"
            );
        }

        if (originalName.isBlank()
                || originalName.length() > 255) {
            throw new IllegalArgumentException(
                    "Tên tệp không hợp lệ"
            );
        }

        String extension = getExtension(
                originalName
        );

        String attachmentType;
        long maximumSize;

        if (IMAGE_EXTENSIONS.contains(extension)) {
            attachmentType = "IMAGE";
            maximumSize = settings.maxImageBytes();

        } else if (
                DOCUMENT_EXTENSIONS.contains(extension)
        ) {
            attachmentType = "DOCUMENT";
            maximumSize = settings.maxDocumentBytes();

        } else {
            throw new IllegalArgumentException(
                    "Định dạng tệp không được hỗ trợ: "
                            + extension
            );
        }

        if (fileLength > maximumSize) {
            long maximumMb =
                    maximumSize / (1024 * 1024);

            throw new IllegalArgumentException(
                    "Tệp không được vượt quá "
                            + maximumMb
                            + " MB"
            );
        }

        String mimeType =
                receivedMimeType == null
                        || receivedMimeType.isBlank()
                        ? "application/octet-stream"
                        : receivedMimeType.trim();

        return new FileInformation(
                originalName,
                extension,
                mimeType,
                attachmentType
        );
    }

    private void receiveFile(
            DataInputStream input,
            Path destination,
            long fileLength
    ) throws IOException {
        try (
                OutputStream fileOutput =
                        new BufferedOutputStream(
                                Files.newOutputStream(
                                        destination,
                                        StandardOpenOption.CREATE_NEW,
                                        StandardOpenOption.WRITE
                                )
                        )
        ) {
            byte[] buffer = new byte[8192];
            long remaining = fileLength;

            while (remaining > 0) {
                int expectedLength =
                        (int) Math.min(
                                buffer.length,
                                remaining
                        );

                int read = input.read(
                        buffer,
                        0,
                        expectedLength
                );

                if (read < 0) {
                    throw new EOFException(
                            "Client đã ngắt kết nối "
                                    + "trước khi upload hoàn tất"
                    );
                }

                fileOutput.write(
                        buffer,
                        0,
                        read
                );

                remaining -= read;
            }

            fileOutput.flush();
        }
    }

    private void moveCompletedFile(
            Path temporaryFile,
            Path destinationFile
    ) throws IOException {
        try {
            Files.move(
                    temporaryFile,
                    destinationFile,
                    StandardCopyOption.ATOMIC_MOVE
            );
        } catch (
                AtomicMoveNotSupportedException exception
        ) {
            Files.move(
                    temporaryFile,
                    destinationFile
            );
        }
    }

    private void ensureInsideUploadDirectory(
            Path file
    ) {
        if (!file.startsWith(uploadDirectory)) {
            throw new SecurityException(
                    "Đường dẫn lưu tệp không hợp lệ"
            );
        }
    }

    private void handleDownload(
            DataInputStream input,
            DataOutputStream output
    ) throws IOException, SQLException {
        String token = input.readUTF();
        long userId = authService.requireActiveUser(token);

        long attachmentId = input.readLong();
        if (attachmentId <= 0) {
            throw new IllegalArgumentException(
                    "ID tệp đính kèm không hợp lệ"
            );
        }

        if(!attachmentDAO.canUserAccessAttachment(attachmentId,userId)) {
            throw new SecurityException(
                    "Bạn không có quyền truy cập tài liệu này"
            );
        }

        String storagePath = attachmentDAO
                .findActiveStoragePath(attachmentId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Không tìm thấy tệp đính kèm"
                ));

        Path file = resolveStoredFile(storagePath);
        transfer.setUserId(userId);
        transfer.describe(file.getFileName().toString(), Files.size(file));
        sendFile(output, file, "Tải tệp thành công");

        System.out.println(
                "[FILE] User "
                        + userId
                        + " đã tải attachment "
                        + attachmentId
        );
    }

    
    private Path resolveStoredFile(String storagePath) throws IOException {
        Path stored;
        try {
            stored = Paths.get(storagePath)
                    .toAbsolutePath()
                    .normalize();
        } catch (InvalidPathException exception) {
            throw new IOException(
                    "Đường dẫn tệp đính kèm không hợp lệ",
                    exception
            );
        }
        if (stored.startsWith(uploadDirectory) && Files.isRegularFile(stored)) return stored;
        Path moved = uploadDirectory.resolve(stored.getFileName().toString()).normalize();
        ensureInsideUploadDirectory(moved);
        if (Files.isRegularFile(moved)) return moved;
        throw new IOException("Tệp đính kèm không còn tồn tại trong thư mục lưu trữ hiện tại");
    }

    private void sendFile(DataOutputStream output, Path file, String message) throws IOException {
        long fileSize = Files.size(file);
        if (fileSize <= 0 || fileSize > MAX_DOWNLOAD_SIZE) {
            throw new IOException(
                    "Kích thước tệp tải xuống không hợp lệ"
            );
        }

        output.writeBoolean(true);
        output.writeUTF(message);
        output.writeLong(fileSize);

        try (InputStream fileInput = new BufferedInputStream(
                Files.newInputStream(file)
        )) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = fileInput.read(buffer)) >= 0) {
                if (read > 0) {
                    output.write(buffer, 0, read);
                }
            }
        }
        output.flush();
    }

    
    private void handleAvatarUpload(DataInputStream input, DataOutputStream output)
            throws IOException, SQLException {
        long userId = authService.requireActiveUser(input.readUTF());
        PermissionService.getDefault().require(userId, Permission.PROFILE_UPDATE);
        transfer.setUserId(userId);
        String receivedName = input.readUTF();
        input.readUTF(); // MIME do Client gửi: định dạng được kiểm tra theo phần mở rộng
        long fileLength = input.readLong();
        transfer.describe(receivedName, fileLength);

        String originalName;
        try {
            originalName = Paths.get(receivedName).getFileName().toString();
        } catch (InvalidPathException | NullPointerException exception) {
            throw new IllegalArgumentException("Tên tệp không hợp lệ");
        }
        String extension = getExtension(originalName);
        if (!AVATAR_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Ảnh đại diện phải là PNG, JPG hoặc GIF");
        }
        long maximumSize = Math.min(MAX_AVATAR_SIZE, settings.maxImageBytes());
        if (fileLength <= 0 || fileLength > maximumSize) {
            throw new IllegalArgumentException("Ảnh đại diện không được vượt quá "
                    + maximumSize / (1024 * 1024) + " MB");
        }

        Path avatarDirectory = settings.avatarDirectory();
        Files.createDirectories(avatarDirectory);
        String storedName = userId + "-" + UUID.randomUUID() + "." + extension;
        Path temporaryFile = avatarDirectory.resolve(storedName + ".part").normalize();
        Path destinationFile = avatarDirectory.resolve(storedName).normalize();
        if (!temporaryFile.startsWith(avatarDirectory) || !destinationFile.startsWith(avatarDirectory)) {
            throw new SecurityException("Đường dẫn lưu tệp không hợp lệ");
        }
        boolean avatarSaved = false;
        try {
            receiveFile(input, temporaryFile, fileLength);
            DocumentTransferHandler.verifyContent(temporaryFile, extension, false);
            moveCompletedFile(temporaryFile, destinationFile);
            UserDAO users = new UserDAO();
            if (!users.updateAvatar(userId, AVATAR_URL_PREFIX + storedName)) {
                throw new java.util.NoSuchElementException("Không tìm thấy tài khoản");
            }
            avatarSaved = true;
            UserDTO user = users.findById(userId)
                    .orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy tài khoản"));
            output.writeBoolean(true);
            output.writeUTF("Đã cập nhật ảnh đại diện");
            output.writeUTF(JsonUtils.toJson(user));
            output.flush();
        } catch (IOException | SQLException | RuntimeException exception) {
            deleteQuietly(temporaryFile);
            if (!avatarSaved) deleteQuietly(destinationFile);
            throw exception;
        }
        System.out.println("[FILE] User " + userId + " đã cập nhật ảnh đại diện (" + fileLength + " bytes)");
    }

    
    private void handleAvatarDownload(DataInputStream input, DataOutputStream output)
            throws IOException, SQLException {
        long viewerId = authService.requireActiveUser(input.readUTF());
        transfer.setUserId(viewerId);
        long userId = input.readLong();
        if (userId <= 0) throw new IllegalArgumentException("Mã người dùng không hợp lệ");
        String avatarUrl = new UserDAO().findAvatarUrl(userId).orElse(null);
        if (avatarUrl == null || !avatarUrl.startsWith(AVATAR_URL_PREFIX)) {
            throw new IllegalArgumentException("Người dùng chưa có ảnh đại diện");
        }
        Path avatarDirectory = settings.avatarDirectory();
        Path file;
        try {
            file = avatarDirectory.resolve(avatarUrl.substring(AVATAR_URL_PREFIX.length())).normalize();
        } catch (InvalidPathException exception) {
            throw new IOException("Đường dẫn ảnh đại diện không hợp lệ", exception);
        }
        if (!file.startsWith(avatarDirectory) || !Files.isRegularFile(file)) {
            throw new IOException("Ảnh đại diện không còn tồn tại");
        }
        transfer.describe(file.getFileName().toString(), Files.size(file));
        sendFile(output, file, "Tải ảnh đại diện thành công");
    }

    private InputStream countReceived(InputStream stream) {
        return new FilterInputStream(stream) {
            @Override
            public int read() throws IOException {
                int value = in.read();
                if (value >= 0) transfer.receivedBytes.incrementAndGet();
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                int count = in.read(buffer, offset, length);
                if (count > 0) transfer.receivedBytes.addAndGet(count);
                return count;
            }
        };
    }

    private OutputStream countSent(OutputStream stream) {
        return new FilterOutputStream(stream) {
            @Override
            public void write(int value) throws IOException {
                out.write(value);
                transfer.sentBytes.incrementAndGet();
            }

            @Override
            public void write(byte[] buffer, int offset, int length) throws IOException {
                out.write(buffer, offset, length);
                transfer.sentBytes.addAndGet(length);
            }
        };
    }

    private String getExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');

        if (dotIndex < 0
                || dotIndex == fileName.length() - 1) {
            throw new IllegalArgumentException(
                    "Tệp không có phần mở rộng"
            );
        }

        return fileName
                .substring(dotIndex + 1)
                .toLowerCase(Locale.ROOT);
    }

    private void sendSuccess(
            DataOutputStream output,
            PostAttachmentDTO attachment
    ) throws IOException {
        output.writeBoolean(true);
        output.writeUTF("Upload tệp thành công");
        output.writeUTF(
                JsonUtils.toJson(attachment)
        );
        output.flush();
    }

    private void sendError(
            DataOutputStream output,
            String message
    ) {
        try {
            output.writeBoolean(false);
            output.writeUTF(
                    message == null
                            || message.isBlank()
                            ? "Không thể upload tệp"
                            : message
            );
            output.writeUTF("");
            output.flush();

        } catch (IOException exception) {
            System.err.println(
                    "Không thể gửi lỗi upload: "
                            + exception.getMessage()
            );
        }
    }

    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }

    
    public record Settings(Path uploadDirectory, Path avatarDirectory, long maxImageBytes, long maxDocumentBytes) {
        public Settings {
            uploadDirectory = uploadDirectory.toAbsolutePath().normalize();
            avatarDirectory = avatarDirectory.toAbsolutePath().normalize();
            if (maxImageBytes <= 0 || maxDocumentBytes <= 0) {
                throw new IllegalArgumentException("Giới hạn dung lượng tệp không hợp lệ");
            }
        }

        public static Settings defaults() {
            return new Settings(
                    Paths.get("server-data", "uploads", "posts"),
                    Paths.get("server-data", "uploads", "avatars"),
                    10L * 1024 * 1024,
                    25L * 1024 * 1024
            );
        }
    }

    private record FileInformation(
            String originalName,
            String extension,
            String mimeType,
            String attachmentType
    ) {
    }
}
