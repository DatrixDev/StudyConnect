package com.studyconnect.client.network.file;

import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.util.JsonUtils;

import java.io.*;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;

public class FileTransferClient {
    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int READ_TIMEOUT_MILLIS = 30_000;
    private static final int REJECTION_READ_TIMEOUT_MILLIS = 3_000;
    private static final long MAX_DOWNLOAD_SIZE = 50L * 1024 * 1024;

    /** Giới hạn của Server cho ảnh đại diện (FileUploadHandler.MAX_AVATAR_SIZE). */
    public static final long MAX_AVATAR_SIZE = 5L * 1024 * 1024;
    public static final Set<String> AVATAR_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif");

    private final String host;
    private final int port;

    /** Nhận tiến độ truyền tệp; được gọi trên luồng nền mỗi khi phần trăm thay đổi. */
    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(long transferredBytes, long totalBytes);
    }

    public FileTransferClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /** Phần trăm hoàn thành trong khoảng 0..100. */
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

    /** UPLOAD_AVATAR: trả về UserDTO đã cập nhật avatarUrl. */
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

    /** Kiểm tra trước khi gửi để không phải chờ Server từ chối giữa chừng. */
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

    /** DOWNLOAD_AVATAR: tải ảnh đại diện của userId (avatarUrl dạng "avatar:..."). */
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
                // Server có thể đã từ chối tệp rồi đóng kết nối: ưu tiên báo lỗi của Server.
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

    private Socket openSocket(String action) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            return socket;
        } catch (IOException exception) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            throw new IOException(
                    "Không thể " + action + ": không kết nối được tới File Server ("
                            + host + ":" + port + ").",
                    exception
            );
        }
    }

    /** Đọc phản hồi lỗi (nếu có) mà Server đã gửi trước khi đóng kết nối. */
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

    /** Lỗi mạng trong khi truyền: luôn kết thúc bằng thông báo rõ ràng thay vì treo. */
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

    /** Lỗi đọc tệp trên máy (không phải lỗi mạng). */
    private static final class LocalFileException extends IOException {
        private LocalFileException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public long uploadAiPdf(File file, String authToken)
            throws IOException {

        if (file == null || !file.isFile()
                || !file.getName().toLowerCase(
                java.util.Locale.ROOT
        ).endsWith(".pdf")) {
            throw new IllegalArgumentException(
                    "Vui lòng chọn file PDF hợp lệ"
            );
        }

        if (authToken == null || authToken.isBlank()) {
            throw new IllegalArgumentException(
                    "Bạn chưa đăng nhập"
            );
        }

        long fileSize = file.length();

        if (fileSize <= 0 || fileSize > 25L * 1024 * 1024) {
            throw new IllegalArgumentException(
                    "PDF phải có dung lượng tối đa 25 MB"
            );
        }

        try (
                Socket socket = new Socket(host, port);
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
            output.writeUTF("application/pdf");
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
                            "Không thể đọc đủ dữ liệu PDF"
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
