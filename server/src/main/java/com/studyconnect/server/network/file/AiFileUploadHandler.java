package com.studyconnect.server.network.file;

import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.network.session.SessionManager;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

public class AiFileUploadHandler {
    private final AiAttachmentDAO attachmentDAO = new AiAttachmentDAO();

    public void handleUpload(DataInputStream inputStream, DataOutputStream outputStream) throws IOException {
        String token = inputStream.readUTF();
        SessionManager sessionManager = SessionManager.getInstance();
        Long userId = sessionManager.getUserId(token);
        if (userId == null) {
            throw new SecurityException(
                    "Phiên đăng nhập không hợp lệ hoặc đã hết hạn"
            );
        }
        String fileName = inputStream.readUTF();
        String mimeType = inputStream.readUTF();
        long fileSize = inputStream.readLong();
        if (fileName == null || !fileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw new IllegalArgumentException(
                    "NEXORA AI hiện chỉ hỗ trợ file PDF"
            );
        }
        long maxSize = 25L * 1024 * 1024;
        if (fileSize <= 0 || fileSize > maxSize) {
            throw new IllegalArgumentException(
                    "PDF phải có dung lượng từ 1 byte đến 25 MB"
            );
        }
        Path uploadDirectory = Paths.get("server-data",
                "uploads",
                "ai").toAbsolutePath().normalize();
        Files.createDirectories(uploadDirectory);
        String storedName = UUID.randomUUID() + ".pdf";
        Path destinationFile = uploadDirectory.resolve(storedName).normalize();
        Path temporaryFile = uploadDirectory.resolve(storedName + ".part")
                .normalize();
        boolean uploadCompleted = false;
        try {


            try (OutputStream fileOutput = new BufferedOutputStream(
                    Files.newOutputStream(
                            temporaryFile,
                            StandardOpenOption.CREATE_NEW,
                            StandardOpenOption.WRITE
                    )
            )) {
                byte[] buffer = new byte[8192];
                long remaining = fileSize;

                while (remaining > 0) {
                    int bytesToRead = (int) Math.min(
                            buffer.length, remaining
                    );
                    int bytesRead = inputStream.read(
                            buffer, 0, bytesToRead
                    );

                    if (bytesRead == -1) {
                        throw new EOFException(
                                "Client ngắt kết nối trước khi upload hoàn tất"
                        );

                    }
                    fileOutput.write(buffer, 0, bytesRead);
                    remaining -= bytesRead;
                }
            }

            byte[] signature;
            try (
                    InputStream fileInput = Files.newInputStream(temporaryFile)) {
                signature = fileInput.readNBytes(5);
            }
            byte[] expected = {'%', 'P', 'D', 'F', '-'};

            if (!Arrays.equals(signature, expected)) {
                throw new IOException("File không có chữ ký PDF hợp lệ");
            }

            try {
                Files.move(
                        temporaryFile,
                        destinationFile,
                        StandardCopyOption.ATOMIC_MOVE
                );
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaryFile, destinationFile);
            }
            long attachmentId;
            try {
                attachmentId = attachmentDAO.create(
                        userId,
                        fileName,
                        "application/pdf",
                        fileSize,
                        destinationFile.toString()
                );
            } catch (
                    SQLException e
            ) {
                throw new IOException(
                        "Không thể lưu thông tin PDF vào MySQL",
                        e
                );
            }
            uploadCompleted = true;
            outputStream.writeBoolean(true);
            outputStream.writeUTF("Upload PDF thành công");
            outputStream.writeLong(attachmentId);
            outputStream.flush();
            System.out.println(
                    "[NEXORA][UPLOAD] Đã lưu PDF, ID: " + attachmentId
            );

        } finally {
            if (!uploadCompleted) {
                Files.deleteIfExists(temporaryFile);
                Files.deleteIfExists(destinationFile);
            }
        }

        System.out.println(
                "[NEXORA][UPLOAD] User ID: " + userId
        );
    }
}
