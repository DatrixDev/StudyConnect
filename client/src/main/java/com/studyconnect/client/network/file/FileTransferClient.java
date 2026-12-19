package com.studyconnect.client.network.file;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.util.JsonUtils;

import java.io.*;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;

public class FileTransferClient {
    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int READ_TIMEOUT_MILLIS = 30_000;
    private static final int REJECTION_READ_TIMEOUT_MILLIS = 3_000;
    private static final long MAX_DOWNLOAD_SIZE = 50L * 1024 * 1024;

    private static final long MAX_DOCUMENT_SIZE = 200L * 1024 * 1024;

    private static final long MAX_PREVIEW_SIZE = 10L * 1024 * 1024;

    
    public static final long MAX_AVATAR_SIZE = 5L * 1024 * 1024;
    public static final Set<String> AVATAR_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif");

    private final String host;
    private final int port;

    
    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(long transferredBytes, long totalBytes);
    }

    public FileTransferClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    
    public static int percent(long transferredBytes, long totalBytes) {
        if (totalBytes <= 0 || transferredBytes <= 0) {
            return 0;
        }
        if (transferredBytes >= totalBytes) {
            return 100;
        }
        return (int) Math.min(99, (transferredBytes * 100.0) / totalBytes);
    }

    public PostAttachmentDTO upload(File file, String authToken) throws IOException {
        return upload(file, authToken, null);
    }

    public PostAttachmentDTO upload(
            File file,
            String authToken,
            ProgressListener listener
    ) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IllegalArgumentException("Tệp được chọn không hợp lệ");
        }
        requireToken(authToken);

        String mimeType = Files.probeContentType(file.toPath());
        if (mimeType == null) {
            mimeType = "application/octet-stream";
        }

        String json = sendFile(
                "UPLOAD_POST_ATTACHMENT",
                file,
                mimeType,
                authToken,
                listener,
                "tải lên tệp " + file.getName()
        );
        PostAttachmentDTO attachment = JsonUtils.fromJson(json, PostAttachmentDTO.class);
        if (attachment == null || attachment.getId() <= 0) {
            throw new IOException("Server không trả về thông tin tệp đính kèm");
        }
        return attachment;
    }

    
    public UserDTO uploadAvatar(
            File file,
            String authToken,
            ProgressListener listener
    ) throws IOException {
        validateAvatarFile(file);
        requireToken(authToken);

        String extension = extension(file.getName());
        String mimeType = "jpg".equals(extension) ? "image/jpeg" : "image/" + extension;

        String json = sendFile(
                "UPLOAD_AVATAR",
                file,
                mimeType,
                authToken,
                listener,
                "tải lên ảnh đại diện"
        );
        UserDTO user = JsonUtils.fromJson(json, UserDTO.class);
        if (user == null || user.getId() <= 0) {
            throw new IOException("Server không trả về thông tin người dùng");
        }
        return user;
    }

    
    public static void validateAvatarFile(File file) {
        if (file == null || !file.isFile()) {
            throw new IllegalArgumentException("Tệp ảnh được chọn không hợp lệ");
        }
        if (!AVATAR_EXTENSIONS.contains(extension(file.getName()))) {
            throw new IllegalArgumentException("Ảnh đại diện phải là PNG, JPG hoặc GIF");
        }
        long size = file.length();
        if (size <= 0) {
            throw new IllegalArgumentException("Tệp ảnh không có dữ liệu");
        }
        if (size > MAX_AVATAR_SIZE) {
            throw new IllegalArgumentException("Ảnh đại diện không được vượt quá 5 MB");
        }
    }

    public byte[] download(
            long attachmentId,
            String authToken
    ) throws IOException {
        return download(attachmentId, authToken, null);
    }

    public byte[] download(
            long attachmentId,
            String authToken,
            ProgressListener listener
    ) throws IOException {
        if (attachmentId <= 0) {
            throw new IllegalArgumentException(
                    "ID tệp đính kèm không hợp lệ"
            );
        }
        requireToken(authToken);

        return receiveFile(
                output -> {
                    output.writeUTF("DOWNLOAD_POST_ATTACHMENT");
                    output.writeUTF(authToken);
                    output.writeLong(attachmentId);
                },
                listener,
                "tải tệp đính kèm"
        );
    }

    
    public byte[] downloadAvatar(long userId, String authToken) throws IOException {
        if (userId <= 0) {
            throw new IllegalArgumentException("Mã người dùng không hợp lệ");
        }
        requireToken(authToken);

        return receiveFile(
                output -> {
                    output.writeUTF("DOWNLOAD_AVATAR");
                    output.writeUTF(authToken);
                    output.writeLong(userId);
                },
                null,
                "tải ảnh đại diện"
        );
    }

    private String sendFile(
            String operation,
            File file,
            String mimeType,
            String authToken,
            ProgressListener listener,
            String action
    ) throws IOException {
        return sendFile(operation, file, mimeType, authToken, listener, action, null);
    }

    private String sendFile(
            String operation,
            File file,
            String mimeType,
            String authToken,
            ProgressListener listener,
            String action,
            String extraHeader
    ) throws IOException {
        long fileSize = file.length();
        if (fileSize <= 0) {
            throw new IllegalArgumentException("Tệp " + file.getName() + " không có dữ liệu");
        }

        InputStream fileInput;
        try {
            fileInput = new BufferedInputStream(Files.newInputStream(file.toPath()));
        } catch (IOException exception) {
            throw new IOException("Không thể đọc tệp " + file.getName() + ": " + exception.getMessage(), exception);
        }

        try (
                InputStream localInput = fileInput;
                Socket socket = openSocket(action);
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()))
        ) {
            try {
                output.writeUTF(operation);
                output.writeUTF(authToken);
                if (extraHeader != null) output.writeUTF(extraHeader);
                output.writeUTF(file.getName());
                output.writeUTF(mimeType);
                output.writeLong(fileSize);

                byte[] buffer = new byte[8192];
                long sent = 0;
                int lastPercent = -1;
                lastPercent = report(listener, sent, fileSize, lastPercent);

                while (sent < fileSize) {
                    int read = readLocal(localInput, buffer, (int) Math.min(buffer.length, fileSize - sent), file);
                    output.write(buffer, 0, read);
                    sent += read;
                    lastPercent = report(listener, sent, fileSize, lastPercent);
                }
                output.flush();
            } catch (LocalFileException exception) {
                throw exception;
            } catch (IOException writeFailure) {
                String rejection = readServerRejection(socket, input);
                if (rejection != null) {
                    throw new IOException(rejection, writeFailure);
                }
                throw transferFailure(action, writeFailure);
            }

            boolean success;
            String message;
            String json;
            try {
                success = input.readBoolean();
                message = input.readUTF();
                json = input.readUTF();
            } catch (IOException exception) {
                throw transferFailure(action, exception);
            }

            if (!success) {
                throw new IOException(blankToDefault(message, "Server từ chối " + action));
            }
            return json;
        }
    }

    private byte[] receiveFile(
            RequestWriter requestWriter,
            ProgressListener listener,
            String action
    ) throws IOException {
        try (
                Socket socket = openSocket(action);
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()))
        ) {
            boolean success;
            String message;
            try {
                requestWriter.write(output);
                output.flush();
                success = input.readBoolean();
                message = input.readUTF();
            } catch (IOException exception) {
                throw transferFailure(action, exception);
            }

            if (!success) {
                throw new IOException(blankToDefault(message, "Server từ chối " + action));
            }

            long fileSize;
            try {
                fileSize = input.readLong();
            } catch (IOException exception) {
                throw transferFailure(action, exception);
            }
            if (fileSize <= 0 || fileSize > MAX_DOWNLOAD_SIZE) {
                throw new IOException("Kích thước tệp tải xuống không hợp lệ: " + fileSize);
            }

            ByteArrayOutputStream fileOutput = new ByteArrayOutputStream((int) fileSize);
            byte[] buffer = new byte[8192];
            long received = 0;
            int lastPercent = -1;
            lastPercent = report(listener, received, fileSize, lastPercent);

            try {
                while (received < fileSize) {
                    int read = input.read(buffer, 0, (int) Math.min(buffer.length, fileSize - received));
                    if (read < 0) {
                        throw new EOFException("Kết nối kết thúc khi chưa tải đủ tệp");
                    }
                    fileOutput.write(buffer, 0, read);
                    received += read;
                    lastPercent = report(listener, received, fileSize, lastPercent);
                }
            } catch (IOException exception) {
                throw transferFailure(action, exception);
            }
            return fileOutput.toByteArray();
        }
    }




    public record Preview(String mode, byte[] data) {
    }


    public DocumentDTO uploadDocument(File file, DocumentCommandDTO meta, String authToken, ProgressListener listener)
            throws IOException {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("Hãy chọn một tệp");
        if (meta == null || meta.getRequestId() == null) throw new IllegalArgumentException("Thiếu mã yêu cầu tải lên");
        requireToken(authToken);
        String mimeType = Files.probeContentType(file.toPath());
        String json = sendFile("UPLOAD_DOCUMENT", file, mimeType == null ? "application/octet-stream" : mimeType,
                authToken, listener, "tải tài liệu lên", JsonUtils.toJson(meta));
        DocumentDTO document = JsonUtils.fromJson(json, DocumentDTO.class);
        if (document == null || document.getId() <= 0) throw new IOException("Server không trả về thông tin tài liệu");
        return document;
    }


    public void downloadDocument(long documentId, String authToken, Path target, ProgressListener listener)
            throws IOException {
        if (documentId <= 0) throw new IllegalArgumentException("Mã tài liệu không hợp lệ");
        if (target == null) throw new IllegalArgumentException("Chưa chọn nơi lưu");
        requireToken(authToken);
        String action = "tải tài liệu";
        Path directory = target.toAbsolutePath().getParent();
        if (directory == null) throw new IOException("Thư mục lưu không hợp lệ");
        try (
                Socket socket = openSocket(action);
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()))
        ) {
            boolean success;
            String message;
            long fileSize;
            try {
                output.writeUTF("DOWNLOAD_DOCUMENT");
                output.writeUTF(authToken);
                output.writeLong(documentId);
                output.flush();
                success = input.readBoolean();
                message = input.readUTF();
                if (!success) throw new IOException(blankToDefault(message, "Server từ chối " + action));
                fileSize = input.readLong();
            } catch (EOFException | SocketTimeoutException | ConnectException exception) {
                throw transferFailure(action, exception);
            }
            if (fileSize <= 0 || fileSize > MAX_DOCUMENT_SIZE) {
                throw new IOException("Kích thước tài liệu không hợp lệ: " + fileSize);
            }

            Path partial = Files.createTempFile(directory, ".studyconnect-", ".part");
            boolean completed = false;
            try (OutputStream file = new BufferedOutputStream(Files.newOutputStream(partial))) {
                byte[] buffer = new byte[8192];
                long received = 0;
                int lastPercent = report(listener, 0, fileSize, -1);
                while (received < fileSize) {
                    int read;
                    try {
                        read = input.read(buffer, 0, (int) Math.min(buffer.length, fileSize - received));
                    } catch (IOException exception) {
                        throw transferFailure(action, exception);
                    }
                    if (read < 0) throw transferFailure(action, new EOFException("Kết nối kết thúc khi chưa tải đủ"));
                    file.write(buffer, 0, read);
                    received += read;
                    lastPercent = report(listener, received, fileSize, lastPercent);
                }
                completed = true;
            } finally {
                if (!completed) Files.deleteIfExists(partial);
            }
            try {
                try {
                    Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException exception) {
                    Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException exception) {
                Files.deleteIfExists(partial);
                throw new IOException("Không thể lưu vào " + target + ": " + exception.getMessage(), exception);
            }
        }
    }


    public Preview previewDocument(long documentId, String authToken) throws IOException {
        if (documentId <= 0) throw new IllegalArgumentException("Mã tài liệu không hợp lệ");
        requireToken(authToken);
        String action = "xem trước tài liệu";
        try (
                Socket socket = openSocket(action);
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()))
        ) {
            try {
                output.writeUTF("PREVIEW_DOCUMENT");
                output.writeUTF(authToken);
                output.writeLong(documentId);
                output.flush();
                boolean success = input.readBoolean();
                String mode = input.readUTF();
                if (!success) throw new IOException(blankToDefault(mode, "Server từ chối " + action));
                long size = input.readLong();
                if (size < 0 || size > MAX_PREVIEW_SIZE) throw new IOException("Dữ liệu xem trước không hợp lệ");
                byte[] data = new byte[(int) size];
                input.readFully(data);
                return new Preview(mode, data);
            } catch (EOFException | SocketTimeoutException | ConnectException exception) {
                throw transferFailure(action, exception);
            }
        }
    }

    private Socket openSocket(String action) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            return com.studyconnect.client.network.ClientTls.getDefault().wrap(socket, host, port);
        } catch (IOException exception) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            if (exception.getCause() instanceof javax.net.ssl.SSLException) throw exception;
            throw new IOException(
                    "Không thể " + action + ": không kết nối được tới File Server ("
                            + host + ":" + port + ").",
                    exception
            );
        }
    }

    
    private String readServerRejection(Socket socket, DataInputStream input) {
        try {
            socket.setSoTimeout(REJECTION_READ_TIMEOUT_MILLIS);
            boolean success = input.readBoolean();
            String message = input.readUTF();
            return success ? null : blankToDefault(message, null);
        } catch (IOException ignored) {
            return null;
        }
    }

    
    static IOException transferFailure(String action, IOException cause) {
        String reason;
        if (cause instanceof SocketTimeoutException) {
            reason = "File Server không phản hồi (hết thời gian chờ)";
        } else if (cause instanceof ConnectException) {
            reason = "không kết nối được tới File Server";
        } else {
            reason = "mất kết nối tới File Server trong khi truyền dữ liệu";
        }
        return new IOException("Không thể " + action + ": " + reason + ".", cause);
    }

    private static int report(
            ProgressListener listener,
            long transferred,
            long total,
            int lastPercent
    ) {
        if (listener == null) {
            return lastPercent;
        }
        int percent = percent(transferred, total);
        if (percent != lastPercent) {
            listener.onProgress(transferred, total);
        }
        return percent;
    }

    private static int readLocal(InputStream input, byte[] buffer, int length, File file) throws LocalFileException {
        try {
            int read;
            do {
                read = input.read(buffer, 0, length);
            } while (read == 0);
            if (read < 0) {
                throw new LocalFileException("Tệp " + file.getName() + " kết thúc bất thường", null);
            }
            return read;
        } catch (LocalFileException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new LocalFileException("Không thể đọc tệp " + file.getName() + ": " + exception.getMessage(), exception);
        }
    }

    private static void requireToken(String authToken) {
        if (authToken == null || authToken.isBlank()) {
            throw new IllegalArgumentException("Bạn chưa đăng nhập");
        }
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    @FunctionalInterface
    private interface RequestWriter {
        void write(DataOutputStream output) throws IOException;
    }

    
    private static final class LocalFileException extends IOException {
        private LocalFileException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Đường cũ (Server chưa có lịch sử Nexora AI): chỉ gửi PDF. */
    public long uploadAiPdf(File file, String authToken) throws IOException {
        if (file == null || !file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            throw new IllegalArgumentException("Vui lòng chọn file PDF hợp lệ");
        }
        return uploadAiAttachment(file, authToken, 25L * 1024 * 1024);
    }

    /**
     * Gửi một tệp cho Nexora AI (PDF, Office, ảnh, văn bản, mã nguồn theo {@link com.studyconnect.common.util.AiFormats}).
     * Server tự kiểm tra lại định dạng, nội dung và dung lượng; giới hạn ở đây chỉ để báo lỗi sớm.
     */
    public long uploadAiAttachment(File file, String authToken, long maxBytes) throws IOException {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("Hãy chọn một tệp");
        com.studyconnect.common.util.AiFormats.Format format = com.studyconnect.common.util.AiFormats
                .forFileName(file.getName())
                .orElseThrow(() -> new IllegalArgumentException("Nexora AI chưa hỗ trợ định dạng tệp này"));
        if (authToken == null || authToken.isBlank()) throw new IllegalArgumentException("Bạn chưa đăng nhập");
        long fileSize = file.length();
        if (fileSize <= 0) throw new IllegalArgumentException("Tệp không có dữ liệu");
        if (maxBytes > 0 && fileSize > maxBytes) {
            throw new IllegalArgumentException("Tệp gửi Nexora AI tối đa " + (maxBytes / (1024 * 1024)) + " MB");
        }

        Socket plain = new Socket();
        Socket socket;
        try {
            plain.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            socket = com.studyconnect.client.network.ClientTls.getDefault().wrap(plain, host, port);
        } catch (IOException exception) {
            plain.close();
            throw exception;
        }
        try (
                socket;
                DataOutputStream output = new DataOutputStream(
                        new BufferedOutputStream(socket.getOutputStream())
                );
                DataInputStream input = new DataInputStream(
                        new BufferedInputStream(socket.getInputStream())
                );
                InputStream fileInput = new BufferedInputStream(
                        Files.newInputStream(file.toPath())
                )
        ) {
            socket.setSoTimeout(60_000);

            output.writeUTF("UPLOAD_AI_ATTACHMENT");
            output.writeUTF(authToken);
            output.writeUTF(file.getName());
            output.writeUTF(format.mimeType());
            output.writeLong(fileSize);

            byte[] buffer = new byte[8192];
            long remaining = fileSize;

            while (remaining > 0) {
                int read = fileInput.read(
                        buffer,
                        0,
                        (int) Math.min(buffer.length, remaining)
                );

                if (read < 0) {
                    throw new EOFException(
                            "Không thể đọc đủ dữ liệu tệp"
                    );
                }

                if (read == 0) continue;

                output.write(buffer, 0, read);
                remaining -= read;
            }

            output.flush();

            boolean success = input.readBoolean();
            String message = input.readUTF();

            if (!success) {
                throw new IOException(message);
            }

            long attachmentId = input.readLong();

            if (attachmentId <= 0) {
                throw new IOException(
                        "Server không trả về ID hợp lệ"
                );
            }

            return attachmentId;
        }
    }

}
