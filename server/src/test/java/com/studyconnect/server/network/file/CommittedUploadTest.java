package com.studyconnect.server.network.file;

import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.util.PasswordUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.*;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Real MySQL commits with a deterministic failed acknowledgement; no existing user is changed. */
@EnabledIfSystemProperty(named = "studyconnect.test.e2e", matches = "true")
class CommittedUploadTest {
    @Test
    void committedPostFileAndAvatarSurviveLostAcknowledgement() throws Exception {
        String username = "qa_file_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        UserDAO users = new UserDAO();
        var user = users.createUser(new RegisterDTO(username, "unused", "QA upload acknowledgement",
                username + "@example.invalid"), PasswordUtils.hash(UUID.randomUUID().toString()));
        String token = SessionManager.getInstance().createSession(user.getId());
        Path root = Path.of(".integration-backups", "qa-files", username).toAbsolutePath();
        var settings = new FileUploadHandler.Settings(root.resolve("posts"), root.resolve("avatars"), 1024, 1024);
        System.out.println("QA upload account retained: " + username);
        byte[] content = "Committed upload must survive response failure".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            var postTransfer = new FileTransferServer.Transfer("127.0.0.1");
            new FileUploadHandler(failedAcknowledgement("UPLOAD_POST_ATTACHMENT", token, "qa.txt", content), settings, postTransfer).run();
            assertEquals("FAILED", postTransfer.snapshot().status());
            var metadata = new PostAttachmentDAO().findAllForAdmin().stream()
                    .filter(file -> file.uploaderId() == user.getId()).findFirst().orElseThrow();
            assertArrayEquals(content, Files.readAllBytes(Path.of(metadata.storagePath())));

            byte[] avatarContent = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
            var avatarTransfer = new FileTransferServer.Transfer("127.0.0.1");
            new FileUploadHandler(failedAcknowledgement("UPLOAD_AVATAR", token, "qa.png", avatarContent), settings, avatarTransfer).run();
            assertEquals("FAILED", avatarTransfer.snapshot().status());
            String avatar = users.findAvatarUrl(user.getId()).orElseThrow();
            assertTrue(avatar.startsWith(FileUploadHandler.AVATAR_URL_PREFIX));
            assertArrayEquals(avatarContent, Files.readAllBytes(root.resolve("avatars").resolve(
                    avatar.substring(FileUploadHandler.AVATAR_URL_PREFIX.length()))));
        } finally {
            assertTrue(new AuthService().updateAccountStatus(user.getId(), "LOCKED"));
        }
    }

    private static Socket failedAcknowledgement(String operation, String token, String name, byte[] content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream header = new DataOutputStream(bytes);
        header.writeUTF(operation);
        header.writeUTF(token);
        header.writeUTF(name);
        header.writeUTF("application/octet-stream");
        header.writeLong(content.length);
        header.write(content);
        return new Socket() {
            @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes.toByteArray()); }
            @Override public OutputStream getOutputStream() {
                return new OutputStream() {
                    @Override public void write(int value) throws IOException { throw new IOException("QA: lost upload acknowledgement"); }
                };
            }
        };
    }
}
