package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.*;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.network.file.FileTransferServer;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.util.ServerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;


@EnabledIfSystemProperty(named = "studyconnect.test.e2e", matches = "true")
class MySqlWorkflowTest {
    @Test
    void twoClientsExerciseSocialContentMessagingCallsAndSessionRecovery() throws Exception {
        TCPServer server = new TCPServer(0, 0, 8, null);
        ServerConfig fileConfig = ServerConfig.current().copy();
        fileConfig.set("server.file.port", 0);
        Path qaStorage = Path.of(".integration-backups", "qa-files", UUID.randomUUID().toString()).toAbsolutePath();
        fileConfig.set("storage.upload.dir", qaStorage.resolve("posts"));
        fileConfig.set("storage.avatar.dir", qaStorage.resolve("avatars"));
        FileTransferServer files = new FileTransferServer(fileConfig);
        Thread fileWorker = new Thread(files::run, "mysql-workflow-files");
        fileWorker.start();
        Thread worker = new Thread(server::run, "mysql-workflow-server");
        worker.start();
        try {
            long deadline = System.currentTimeMillis() + 5000;
            while ((!server.isRunning() || !files.isRunning()) && System.currentTimeMillis() < deadline) Thread.sleep(10);
            assertTrue(server.isRunning());
            assertTrue(files.isRunning());
            try (Peer alice = new Peer(server.getPort()); Peer bob = new Peer(server.getPort())) {
                String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                String password = UUID.randomUUID().toString();
                AuthResponseDTO a = alice.register("qa_a_" + suffix, password);
                AuthResponseDTO b = bob.register("qa_b_" + suffix, password);
                long aid = a.getUser().getId(), bid = b.getUser().getId();
                System.out.println("QA accounts retained: " + a.getUser().getUsername() + ", " + b.getUser().getUsername());

                alice.ok(ActionType.UPDATE_PROFILE, new UpdateProfileDTO("StudyConnect QA A", "qa_a_" + suffix + "@example.invalid"));
                alice.ok(ActionType.FOLLOW_USER, bid);
                alice.ok(ActionType.FOLLOW_USER, bid); // idempotent retry
                bob.ok(ActionType.GET_FOLLOWERS, bid);
                bob.ok(ActionType.GET_NOTIFICATIONS, null);
                UserProfileDTO profile = JsonUtils.fromJson(alice.ok(ActionType.GET_PROFILE, bid), UserProfileDTO.class);
                assertTrue(profile.isFollowedByCurrentUser());

                byte[] document = ("StudyConnect real file transfer " + suffix).getBytes(StandardCharsets.UTF_8);
                PostAttachmentDTO attachment = JsonUtils.fromJson(upload(files.getPort(), alice.token,
                        "UPLOAD_POST_ATTACHMENT", "qa.txt", "text/plain", document), PostAttachmentDTO.class);
                CreatePostDTO createPost = new CreatePostDTO("QA integration " + suffix, "Real TCP and MySQL verification", "Tin học");
                createPost.setAttachmentIds(List.of(attachment.getId()));
                PostDTO post = JsonUtils.fromJson(alice.ok(ActionType.CREATE_POST, createPost), PostDTO.class);
                assertArrayEquals(document, download(files.getPort(), bob.token, "DOWNLOAD_POST_ATTACHMENT", attachment.getId()));
                byte[] avatar = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
                UserDTO updated = JsonUtils.fromJson(upload(files.getPort(), alice.token, "UPLOAD_AVATAR", "qa.png", "image/png", avatar), UserDTO.class);
                assertTrue(updated.getAvatarUrl().startsWith("avatar:"));
                assertArrayEquals(avatar, download(files.getPort(), bob.token, "DOWNLOAD_AVATAR", aid));
                bob.ok(ActionType.LIKE_POST, post.getId());
                bob.ok(ActionType.LIKE_POST, post.getId());
                CommentDTO comment = JsonUtils.fromJson(bob.ok(ActionType.CREATE_COMMENT,
                        new CreateCommentDTO(post.getId(), "QA integration comment")), CommentDTO.class);
                bob.ok(ActionType.GET_COMMENTS, post.getId());
                alice.ok(ActionType.UPDATE_POST, new UpdatePostDTO(post.getId(), "QA updated " + suffix, "Updated", "Tin học"));
                assertEquals(StatusCode.FORBIDDEN, bob.request(ActionType.UPDATE_POST,
                        new UpdatePostDTO(post.getId(), "Unauthorized", "Unauthorized", "Tin học")).status());
                server.getRequestRouter().moderatePost(post.getId(), "HIDDEN");
                assertEquals(StatusCode.NOT_FOUND, bob.request(ActionType.GET_POST_DETAIL, post.getId()).status());
                server.getRequestRouter().moderatePost(post.getId(), "VISIBLE");
                bob.ok(ActionType.GET_POST_DETAIL, post.getId());

                SendMessageDTO message = new SendMessageDTO();
                message.setClientMessageId(UUID.randomUUID().toString());
                message.setReceiverId(bid);
                message.setContent("QA message " + suffix);
                message.setDeliveryMode(MessageDeliveryMode.SERVER_RELAY);
                String sent = alice.ok(ActionType.SEND_MESSAGE, message);
                String retried = alice.ok(ActionType.SEND_MESSAGE, message);
                MessageDTO first = JsonUtils.fromJson(sent, MessageDTO.class);
                MessageDTO second = JsonUtils.fromJson(retried, MessageDTO.class);
                assertEquals(first.getId(), second.getId());
                bob.ok(ActionType.GET_MESSAGES, new GetMessagesDTO(aid, null, 20));

                for (String type : new String[]{"AUDIO", "VIDEO"}) {
                    CallDTO call = JsonUtils.fromJson(alice.ok(ActionType.REQUEST_CALL, new CallRequestDTO(bid, type)), CallDTO.class);
                    bob.ok(ActionType.ACCEPT_CALL, new CallDecisionDTO(call.getCallId()));
                    alice.ok(ActionType.END_CALL, new CallDecisionDTO(call.getCallId()));
                }
                alice.ok(ActionType.GET_CALL_HISTORY, null);
                bob.ok(ActionType.GET_CALL_HISTORY, null);
                bob.ok(ActionType.DELETE_COMMENT, comment.getId());
                alice.ok(ActionType.DELETE_POST, post.getId()); // soft deletion of this test's own post
                assertEquals(StatusCode.NOT_FOUND, bob.request(ActionType.GET_POST_DETAIL, post.getId()).status());
                alice.ok(ActionType.UNFOLLOW_USER, bid);
                bob.ok(ActionType.MARK_NOTIFICATIONS_READ, new MarkNotificationsReadDTO());

                try (Peer resumed = new Peer(server.getPort())) {
                    resumed.token = alice.token;
                    resumed.ok(ActionType.RESUME_SESSION, null);
                    resumed.ok(ActionType.GET_POSTS, null);
                }
                alice.ok(ActionType.CHANGE_PASSWORD, new ChangePasswordDTO(password, password + "-changed"));
                alice.ok(ActionType.LOGOUT, null);
                alice.token = null;
                AuthResponseDTO loggedIn = JsonUtils.fromJson(alice.ok(ActionType.LOGIN,
                        new LoginDTO(a.getUser().getUsername(), password + "-changed")), AuthResponseDTO.class);
                assertEquals(aid, loggedIn.getUser().getId());
                alice.token = loggedIn.getToken();
                alice.ok(ActionType.LOGOUT, null);
                bob.ok(ActionType.LOGOUT, null);
                UserDAO users = new UserDAO();
                assertTrue(users.updateRole(bid, "ADMIN"));
                assertTrue(users.isAdmin(bid));
                assertTrue(users.updateRole(bid, "USER"));
                AuthService auth = new AuthService();
                assertTrue(auth.updateAccountStatus(aid, "LOCKED"));
                alice.token = null;
                assertEquals(StatusCode.FORBIDDEN, alice.request(ActionType.LOGIN,
                        new LoginDTO(a.getUser().getUsername(), password + "-changed")).status());
                assertTrue(auth.updateAccountStatus(bid, "LOCKED"));
            }
        } finally {
            server.stop();
            files.stop();
            worker.join(5000);
            fileWorker.join(5000);
            assertFalse(worker.isAlive());
            assertFalse(fileWorker.isAlive());
        }
    }

    private record Reply(StatusCode status, String message, String data) { }

    private static String upload(int port, String token, String operation, String name, String mime, byte[] data) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10000);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(operation);
            output.writeUTF(token);
            output.writeUTF(name);
            output.writeUTF(mime);
            output.writeLong(data.length);
            output.write(data);
            output.flush();
            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            String message = input.readUTF();
            assertTrue(success, message);
            return input.readUTF();
        }
    }

    private static byte[] download(int port, String token, String operation, long id) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10000);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(operation);
            output.writeUTF(token);
            output.writeLong(id);
            output.flush();
            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            String message = input.readUTF();
            assertTrue(success, message);
            int length = Math.toIntExact(input.readLong());
            byte[] data = input.readNBytes(length);
            assertEquals(length, data.length);
            return data;
        }
    }

    private static final class Peer implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream input;
        private final DataOutputStream output;
        private String token;

        Peer(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(10000);
            input = new DataInputStream(socket.getInputStream());
            output = new DataOutputStream(socket.getOutputStream());
        }

        AuthResponseDTO register(String username, String password) throws Exception {
            AuthResponseDTO auth = JsonUtils.fromJson(ok(ActionType.REGISTER,
                    new RegisterDTO(username, password, "StudyConnect QA", username + "@example.invalid")), AuthResponseDTO.class);
            token = auth.getToken();
            return auth;
        }

        String ok(ActionType action, Object payload) throws Exception {
            Reply reply = request(action, payload);
            assertEquals(StatusCode.SUCCESS, reply.status(), action + ": " + reply.message());
            return reply.data();
        }

        Reply request(ActionType action, Object payload) throws IOException {
            String id = UUID.randomUUID().toString();
            output.writeUTF(id);
            output.writeUTF(action.name());
            output.writeBoolean(token != null);
            if (token != null) output.writeUTF(token);
            FrameData.write(output, payload == null ? "" : JsonUtils.toJson(payload));
            output.writeLong(System.currentTimeMillis());
            output.flush();
            while (true) {
                String kind = input.readUTF();
                if ("EVENT".equals(kind)) {
                    input.readUTF();
                    FrameData.read(input);
                    input.readLong();
                    continue;
                }
                assertEquals("RESPONSE", kind);
                assertEquals(id, input.readUTF());
                StatusCode status = StatusCode.valueOf(input.readUTF());
                String message = input.readUTF();
                String data = FrameData.read(input);
                input.readLong();
                return new Reply(status, message, data);
            }
        }

        @Override public void close() throws IOException { socket.close(); }
    }
}
