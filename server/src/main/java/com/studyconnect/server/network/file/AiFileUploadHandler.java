
package com.studyconnect.server.network.file;

import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.network.session.SessionManager;

import java.io.*;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

public class AiFileUploadHandler {

    private static final long MAX_PDF_SIZE = 25L * 1024 * 1024;
    private final AiAttachmentDAO attachmentDAO = new AiAttachmentDAO();

    public void handleUpload(
            DataInputStream input,
            DataOutputStream output
    ) throws IOException {

        Path temporaryFile = null;
        Path destinationFile = null;
        boolean savedToDatabase = false;

        try {

            String token = input.readUTF();
            Long userId = SessionManager.getInstance().getUserId(token);

            if (userId == null || userId <= 0) {
                throw new SecurityException(
                        "Phiên đăng nhập không hợp lệ hoặc đã hết hạn"
                );
            }


            String receivedName = input.readUTF();
            String ignoredMimeType = input.readUTF();
            long fileSize = input.readLong();


            if (receivedName.isBlank() ||
                    receivedName.length() > 255 ||
                    receivedName.contains("/") ||
                    receivedName.contains("\\") ||
                    !receivedName.toLowerCase(Locale.ROOT)
                            .endsWith(".pdf")) {

                throw new IllegalArgumentException(
                        "Tên file PDF không hợp lệ"
                );
            }


            if (fileSize <= 0 || fileSize > MAX_PDF_SIZE) {
                throw new IllegalArgumentException(
                        "PDF phải có dung lượng tối đa 25 MB"
                );
            }

            Path uploadDirectory = Paths.get(
                    "server-data",
                    "uploads",
                    "ai"
            ).toAbsolutePath().normalize();

            Files.createDirectories(uploadDirectory);

            String storedName = UUID.randomUUID() + ".pdf";

            temporaryFile = uploadDirectory
                    .resolve(storedName + ".part").normalize();

            destinationFile = uploadDirectory
                    .resolve(storedName).normalize();

            try (OutputStream fileOutput =
                         new BufferedOutputStream(
                                 Files.newOutputStream(
                                         temporaryFile,
                                         StandardOpenOption.CREATE_NEW,
                                         StandardOpenOption.WRITE
                                 )
                         )) {

                byte[] buffer = new byte[8192];
                long remaining = fileSize;

                while (remaining > 0) {
                    int toRead = (int) Math.min(
                            buffer.length, remaining
                    );

                    int read = input.read(buffer, 0, toRead);

                    if (read < 0) {
                        throw new EOFException(
                                "Client ngắt kết nối khi đang upload"
                        );
                    }

                    if (read == 0) {
                        continue;
                    }

                    fileOutput.write(buffer, 0, read);
                    remaining -= read;
                }
            }

            byte[] signature;

            try (InputStream fileInput =
                         Files.newInputStream(temporaryFile)) {
                signature = fileInput.readNBytes(5);
            }

            byte[] expected = {'%', 'P', 'D', 'F', '-'};

            if (!Arrays.equals(signature, expected)) {
                throw new IOException(
                        "File không có chữ ký PDF hợp lệ"
                );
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

            long attachmentId = attachmentDAO.create(
                    userId,
                    receivedName,
                    "application/pdf",
                    fileSize,
                    destinationFile.toString()
            );

            savedToDatabase = true;

            output.writeBoolean(true);
            output.writeUTF("Upload PDF thành công");
            output.writeLong(attachmentId);
            output.flush();

            System.out.println(
                    "[NEXORA][UPLOAD] User=" + userId
                            + ", attachmentId=" + attachmentId
            );

        } catch (SecurityException |
                 IllegalArgumentException |
                 SQLException |
                 IOException exception) {

            System.err.println(
                    "[NEXORA][UPLOAD] ERROR: "
                            + exception.getMessage()
            );

            output.writeBoolean(false);
            output.writeUTF(
                    exception.getMessage() == null
                            ? "Upload PDF thất bại"
                            : exception.getMessage()
            );
            output.writeLong(0L);
            output.flush();

        } finally {
            if (!savedToDatabase) {
                deleteQuietly(temporaryFile);
                deleteQuietly(destinationFile);
            }
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null) return;

        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            System.err.println(
                    "[NEXORA] Không thể dọn file: " + path
            );
        }
    }
}
