package com.studyconnect.server.demo;

import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.*;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.backup.SqlScriptReader;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.dao.*;
import com.studyconnect.server.network.tcp.*;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.network.file.FileTransferServer;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.security.*;
import com.studyconnect.server.service.*;
import com.studyconnect.server.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import static com.studyconnect.server.demo.DemoSql.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="studyconnect.test.demo", matches="true")
class DemoMySqlTest {
    @Test void seedsRealSchemaExercisesTcpFilesEventsAndProtectsNonDemoDataOnCleanup() throws Exception {
        int port = Integer.getInteger("studyconnect.demo.test.port", 0);
        assertTrue(port > 1024 && port != 3306 && port != 3308, "Chỉ chạy trên MySQL container thử nghiệm riêng");
        Path fixtures = Path.of(System.getProperty("studyconnect.demo.test.fixture")).toAbsolutePath();
        Properties env = new Properties(); try (var reader = Files.newBufferedReader(fixtures)) { env.load(reader); }
        String password = env.getProperty("MYSQL_ROOT_PASSWORD"); assertNotNull(password);
        String database = "demo_test_" + UUID.randomUUID().toString().replace("-", "");
        String url = "jdbc:mysql://127.0.0.1:" + port + "/";
        Properties auth = new Properties(); auth.setProperty("user", "root"); auth.setProperty("password", password);
        try (Connection admin = DriverManager.getConnection(url, auth)) {
            update(admin, "CREATE DATABASE " + name(database) + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
        ServerConfig before = ServerConfig.current(); ServerConfig settings = before.copy();
        Path home = fixtures.getParent().resolve(database); Files.createDirectories(home);
        settings.set("db.url", url + database); settings.set("db.username", "root"); settings.setDbPassword(password.toCharArray(), false);
        settings.set("storage.upload.dir", home.resolve("posts")); settings.set("storage.avatar.dir", home.resolve("avatars"));
        settings.set("storage.library.dir", home.resolve("library")); settings.set("server.tls.mode", "off"); settings.set("server.file.port", 0);
        // This test never loads ServerApplication or starts its AI services.
        DatabaseConnection.configure(settings);
        try (Connection db = DriverManager.getConnection(url + database, auth)) {
            try (var stream = getClass().getResourceAsStream("/database.sql")) {
                assertNotNull(stream); executeScript(db, new InputStreamReader(stream, StandardCharsets.UTF_8), true);
            }
            String realHash = PasswordUtils.hash("Only-a-test-" + UUID.randomUUID());
            update(db, "INSERT INTO users(username,password_hash,full_name,email,role,status) VALUES ('fixture_real',?,'Fixture real user','fixture@example.invalid','USER','ACTIVE')", realHash);
            long real = scalar(db, "SELECT id FROM users WHERE username='fixture_real'");
            Path configuration = home.resolve("demo.properties"); Files.writeString(configuration, "assets.online=false\n");
            DemoConfig config = new DemoConfig(settings, configuration, home.resolve("state"));
            new DemoSeeder(db, config).seed();
            assertEquals(21, scalar(db, "SELECT COUNT(*) FROM users"));
            assertEquals(80, scalar(db, "SELECT COUNT(*) FROM posts")); assertEquals(250, scalar(db, "SELECT COUNT(*) FROM comments"));
            assertEquals(30, scalar(db, "SELECT COUNT(*) FROM post_attachments WHERE attachment_type='IMAGE'"));
            assertEquals(500, scalar(db, "SELECT COUNT(*) FROM post_likes")); assertEquals(100, scalar(db, "SELECT COUNT(*) FROM user_follows"));
            assertEquals(25, scalar(db, "SELECT COUNT(*) FROM documents")); assertEquals(5, scalar(db, "SELECT COUNT(*) FROM study_groups"));
            assertEquals(200, scalar(db, "SELECT COUNT(*) FROM messages")); assertEquals(100, scalar(db, "SELECT COUNT(*) FROM chat_group_messages"));
            assertEquals(30, scalar(db, "SELECT (SELECT COUNT(*) FROM call_history)+(SELECT COUNT(*) FROM group_calls)"));
            assertEquals(100, scalar(db, "SELECT COUNT(*) FROM notifications"));
            assertTrue(scalar(db, "SELECT COUNT(*) FROM comments WHERE parent_comment_id IS NOT NULL") > 0);
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM comments c JOIN posts p ON p.id=c.post_id WHERE c.created_at<p.created_at"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM comments c JOIN comments p ON p.id=c.parent_comment_id WHERE c.created_at<p.created_at"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM posts p JOIN users u ON u.id=p.author_id WHERE p.created_at<u.created_at OR p.created_at>NOW()"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE r.code<>'USER'"));
            new DemoSeeder(db, config).seed(); assertEquals(80, scalar(db, "SELECT COUNT(*) FROM posts"));
            for (var file : rows(db, "SELECT * FROM demo_files")) {
                Path path = Path.of(file.get("path").toString()); assertTrue(Files.size(path) > 0);
                assertEquals(file.get("sha256"), DemoAssets.sha(path));
            }
            for (var row : rows(db, "SELECT id FROM documents")) assertTrue(DemoRegistry.isDemoDocument(((Number) row.get("id")).longValue()));
            assertFalse(DemoRegistry.isDemoDocument(Long.MAX_VALUE));
            long demo = scalar(db, "SELECT MIN(id) FROM users WHERE username LIKE 'demo_%'");
            assertEquals(List.of(demo), DemoRegistry.groupRecipients(demo, List.of(demo, real)));
            assertThrows(SecurityException.class, () -> DemoRegistry.groupRecipients(real, List.of(demo, real)));
            assertBackupRestores(db, url, auth, home);
            exerciseTcp(config, db, configuration);
            long post = scalar(db, "SELECT MIN(id) FROM posts");
            update(db, "INSERT INTO comments(post_id,author_id,content,status) VALUES (?,?,'Genuine fixture comment','VISIBLE')", post, real);
            long realComment = scalar(db, "SELECT LAST_INSERT_ID()");
            assertThrows(IllegalStateException.class, () -> new DemoCleanup(db, config).cleanup(true));
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM comments WHERE id=?", realComment));
            assertEquals(realHash, rows(db, "SELECT password_hash FROM users WHERE id=?", real).get(0).get("password_hash"));
            update(db, "DELETE FROM comments WHERE id=?", realComment);
            Path ownedFile = Path.of(rows(db, "SELECT path FROM demo_files LIMIT 1").get(0).get("path").toString());
            byte[] originalFile = Files.readAllBytes(ownedFile);
            Files.write(ownedFile, new byte[]{0}, StandardOpenOption.APPEND);
            assertThrows(IllegalStateException.class, () -> new DemoCleanup(db, config).cleanup(true));
            assertTrue(Files.exists(ownedFile));
            Files.write(ownedFile, originalFile);
            new DemoCleanup(db, config).cleanup(true);
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM users")); assertEquals(0, scalar(db, "SELECT COUNT(*) FROM posts"));
            assertEquals(realHash, rows(db, "SELECT password_hash FROM users WHERE id=?", real).get(0).get("password_hash"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM demo_files"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM ai_jobs"));
            Files.writeString(configuration, "assets.online=false\nstorage.mb=1\n");
            DemoConfig tight = new DemoConfig(settings,configuration,config.home);
            assertThrows(IllegalStateException.class, () -> new DemoSeeder(db,tight).seed());
            assertEquals(1, scalar(db,"SELECT COUNT(*) FROM users"));
            assertEquals(0, scalar(db,"SELECT COUNT(*) FROM posts"));
            assertEquals(0, scalar(db,"SELECT COUNT(*) FROM demo_files"));
            Files.writeString(home.resolve("VERIFIED.txt"), "Full default seed, login/TCP/files/events, simulator, backup restore and protected cleanup passed.\n");
            System.out.println("Demo test evidence: " + home);
        } finally {
            DatabaseConnection.configure(before);
            PermissionService.getDefault().invalidateAll();
            com.studyconnect.server.model.database.SchemaFeatures.forget();
        }
    }
    private void exerciseTcp(DemoConfig config, Connection db, Path configuration) throws Exception {
        ClientConnectionManager connections = new ClientConnectionManager();
        AudioRelayServer audio = new AudioRelayServer(0, InetAddress.getLoopbackAddress());
        UserDAO users = new UserDAO(); GroupChatService chats = new GroupChatService();
        StudyGroupService study = new StudyGroupService(new StudyGroupDAO(chats.getGroupDAO()), chats, users);
        DocumentService library = new DocumentService(new DocumentDAO(), study.getDao(), 20L*1024*1024);
        DocumentStatsService stats = new DocumentStatsService(new DocumentStatsDAO(), DocumentStatsService.settingsFrom(config.server));
        library.useStats(stats);
        RequestRouter router = new RequestRouter(connections, audio, new AuthService(users, SessionManager.getInstance()), users, chats, study, library);
        router.usePermissionService(PermissionService.getDefault());
        try (ServerSocket listener = new ServerSocket(0, 20, InetAddress.getLoopbackAddress())) {
            FileTransferServer files = new FileTransferServer(config.server); files.setDocumentListener(router::publishDocumentChange);
            Thread fileThread = new Thread(files::run); fileThread.start();
            Thread accept = new Thread(() -> {
                while (!listener.isClosed()) try {
                    ClientHandler handler = new ClientHandler(listener.accept(), router, connections, unused -> {}, null);
                    connections.register(handler); Thread worker = new Thread(handler); worker.setDaemon(true); worker.start();
                } catch (IOException closed) { break; }
            }); accept.setDaemon(true); accept.start();
            try {
                long deadline = System.currentTimeMillis()+5000; while (!files.isRunning() && System.currentTimeMillis()<deadline) Thread.sleep(10);
                assertTrue(files.isRunning());
                ServerConfig socketConfig = config.server.copy(); socketConfig.set("server.tcp.port", listener.getLocalPort()); socketConfig.set("server.file.port", files.getPort());
                DemoConfig live = new DemoConfig(socketConfig, configuration, config.home);
                DemoSimulator simulator = new DemoSimulator(db, live);
                long first = simulator.accounts.keySet().iterator().next(); String[] account = simulator.accounts.get(first);
                try (DemoPeer peer = new DemoPeer(live)) {
                    peer.login(account[0], account[1], first);
                    assertFalse(peer.call(ActionType.GET_POSTS, null).isBlank());
                    assertFalse(peer.call(ActionType.GET_CONVERSATIONS, null).isBlank());
                    assertFalse(peer.call(ActionType.GROUP_LIST, null).isBlank());
                    assertFalse(peer.call(ActionType.STUDY_GROUP_SEARCH, StudyGroupCommandDTO.search("", "ALL", null, 0, 20)).isBlank());
                    long attachment = scalar(db, "SELECT MIN(id) FROM post_attachments WHERE attachment_type='IMAGE'");
                    byte[] image = download(live, peer.token, "DOWNLOAD_POST_ATTACHMENT", attachment);
                    DemoAssets.validate(image, "image/png");
                    long document = scalar(db, "SELECT MIN(id) FROM documents WHERE visibility='PUBLIC'");
                    DemoAssets.validate(download(live, peer.token, "DOWNLOAD_DOCUMENT", document), "text/plain");
                    long post = scalar(db, "SELECT MIN(id) FROM posts");
                    assertFalse(peer.call(ActionType.GET_COMMENTS, post).isBlank());
                    var board = stats.leaderboard(LeaderboardDTO.ALL);
                    assertFalse(board.getTopUploaders().isEmpty());
                    for (var entry : board.getTopUploaders()) assertEquals(entry.getValue(), scalar(db,
                            "SELECT COUNT(*) FROM documents WHERE uploader_id=? AND status='ACTIVE' AND visibility='PUBLIC'", entry.getUserId()));
                    peer.call(ActionType.LOGOUT, null);
                }
                for (String kind : List.of("POST", "IMAGE", "COMMENT", "REPLY", "LIKE", "FOLLOW", "MESSAGE", "GROUP_MESSAGE", "DOCUMENT")) simulator.step(kind);
                assertTrue(scalar(db, "SELECT activity_count FROM demo_state WHERE id=1") >= 8);
                // Observe actual broadcast frames on a separate logged-in socket.
                long observer = simulator.accounts.keySet().stream().skip(1).findFirst().orElseThrow(); String[] credentials = simulator.accounts.get(observer);
                try (DemoPeer peer = new DemoPeer(live)) {
                    peer.login(credentials[0], credentials[1], observer);
                    // Ensure a different account performs the post, avoiding normal single-user presence replacement.
                    simulator.accounts.remove(observer); simulator.step("POST");
                    peer.call(ActionType.PING, null); assertTrue(peer.events > 0);
                    simulator.accounts.put(observer, credentials); peer.call(ActionType.LOGOUT, null);
                }
                Files.writeString(configuration, "assets.online=false\ninterval.min.seconds=1\ninterval.max.seconds=1\n");
                DemoConfig shortRun = new DemoConfig(socketConfig, configuration, config.home);
                Thread stopper = new Thread(() -> {
                    try { Thread.sleep(2000); try (Connection other = DatabaseConnection.getConnection()) { update(other, "UPDATE demo_state SET running=FALSE WHERE id=1"); } }
                    catch (Exception error) { throw new RuntimeException(error); }
                }); stopper.start(); new DemoSimulator(db, shortRun).run(); stopper.join(5000);
                assertEquals(0, scalar(db, "SELECT running FROM demo_state WHERE id=1"));
            } finally { files.stop(); fileThread.join(5000); connections.closeAll(); router.shutdownAi(); audio.close(); }
        }
    }
    private byte[] download(DemoConfig config, String token, String operation, long id) throws Exception {
        try (Socket socket = DemoPeer.connect(config, config.server.getFilePort())) {
            var output = new DataOutputStream(socket.getOutputStream()); output.writeUTF(operation); output.writeUTF(token); output.writeLong(id); output.flush();
            var input = new DataInputStream(socket.getInputStream()); boolean ok = input.readBoolean(); String message = input.readUTF(); assertTrue(ok,message);
            int length = Math.toIntExact(input.readLong()); byte[] bytes = input.readNBytes(length); assertEquals(length,bytes.length); return bytes;
        }
    }
    private void assertBackupRestores(Connection db, String url, Properties auth, Path home) throws Exception {
        Path backup = DemoBackup.create(db, home.resolve("restore-check"));
        String database = "demo_restore_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = DriverManager.getConnection(url,auth)) { update(admin,"CREATE DATABASE " + name(database) + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"); }
        try (Connection restored = DriverManager.getConnection(url+database,auth); var reader = Files.newBufferedReader(backup)) {
            executeScript(restored,reader,false);
            assertEquals(scalar(db,"SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()"),
                    scalar(restored,"SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()"));
            for (var table : rows(db,"SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'")) {
                String name = table.get("TABLE_NAME").toString(); assertEquals(scalar(db,"SELECT COUNT(*) FROM "+name(name)),scalar(restored,"SELECT COUNT(*) FROM "+name(name)),name);
                List<String> original = new ArrayList<>(), copy = new ArrayList<>();
                for (var row : rows(db,"SELECT * FROM "+name(name))) original.add(DemoCleanup.fingerprint(row));
                for (var row : rows(restored,"SELECT * FROM "+name(name))) copy.add(DemoCleanup.fingerprint(row));
                Collections.sort(original); Collections.sort(copy);
                assertTrue(original.equals(copy), "Restored row fingerprints differ: " + name);
            }
        }
    }
    private void executeScript(Connection db, Reader input, boolean skipDatabase) throws Exception {
        try (var script = new SqlScriptReader(input)) { for(String sql;(sql=script.next())!=null;) {
            String upper=sql.stripLeading().toUpperCase(Locale.ROOT);
            if(skipDatabase && (upper.startsWith("CREATE DATABASE") || upper.startsWith("USE "))) continue;
            try(var statement=db.createStatement()) { statement.execute(sql); }
        } }
    }
}
