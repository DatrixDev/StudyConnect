package com.studyconnect.server.demo;

import com.studyconnect.server.util.PasswordUtils;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static com.studyconnect.server.demo.DemoSql.*;

final class DemoSeeder {
    final Connection db;
    final DemoConfig config;
    final Random random = new Random(20261222);
    final List<Long> users = new ArrayList<>(), posts = new ArrayList<>(), comments = new ArrayList<>(), groups = new ArrayList<>();
    final List<Timestamp> postTimes = new ArrayList<>();
    final List<Integer> postTopics = new ArrayList<>();
    final Map<Long, Long> postAuthors = new HashMap<>();
    final List<Path> createdFiles = new ArrayList<>();
    final Instant now = Instant.now().minusSeconds(180);
    DemoAssets assets;
    final String batch = UUID.randomUUID().toString();
    DemoSeeder(Connection db, DemoConfig config) { this.db = db; this.config = config; }

    static boolean installed(Connection db) throws SQLException {
        return scalar(db, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='demo_state'") > 0;
    }
    void install() throws Exception {
        for (String table : List.of("users", "posts", "post_attachments", "comments", "post_likes", "user_follows",
                "documents", "chat_groups", "chat_group_members", "study_groups", "chat_group_messages", "messages",
                "call_history", "group_calls", "group_call_participants", "notifications", "user_roles", "roles")) primaryKey(db, table);
        if (scalar(db, "SELECT COUNT(*) FROM roles WHERE code='USER' AND status='ACTIVE'") != 1)
            throw new IllegalStateException("Thiếu vai trò USER; cần kiểm tra RBAC trước.");
        update(db, """
                CREATE TABLE IF NOT EXISTS demo_state (
                  id INT PRIMARY KEY, seed_complete BOOLEAN NOT NULL DEFAULT FALSE,
                  running BOOLEAN NOT NULL DEFAULT FALSE, activity_count INT NOT NULL DEFAULT 0,
                  attempt_count INT NOT NULL DEFAULT 0,
                  last_activity TIMESTAMP NULL, heartbeat TIMESTAMP NULL)
                ENGINE=InnoDB
                """);
        update(db, "INSERT IGNORE INTO demo_state(id) VALUES (1)");
        update(db, """
                CREATE TABLE IF NOT EXISTS demo_records (
                  seq BIGINT AUTO_INCREMENT PRIMARY KEY, table_name VARCHAR(64) NOT NULL,
                  row_key VARCHAR(512) COLLATE utf8mb4_bin NOT NULL,
                  fingerprint CHAR(64) NULL,
                  UNIQUE KEY uq_demo_record(table_name,row_key))
                ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
        update(db, """
                CREATE TABLE IF NOT EXISTS demo_files (
                  path VARCHAR(500) COLLATE utf8mb4_bin PRIMARY KEY, sha256 CHAR(64) NOT NULL,
                  source TEXT NOT NULL, license TEXT NOT NULL, author TEXT NOT NULL, size_bytes BIGINT NOT NULL)
                ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
        update(db, """
                CREATE TABLE IF NOT EXISTS demo_daily (
                  day DATE NOT NULL, kind VARCHAR(24) NOT NULL, count INT NOT NULL,
                  PRIMARY KEY(day,kind)) ENGINE=InnoDB
                """);
    }
    void seed() throws Exception {
        lock(db);
        if (installed(db) && scalar(db, "SELECT seed_complete FROM demo_state WHERE id=1") == 1) {
            System.out.println("Dữ liệu demo đã tồn tại; không tạo trùng. Dùng stats để kiểm tra."); return;
        }
        Files.createDirectories(config.home);
        if (Files.exists(config.home.resolve("pending-files.tsv")))
            throw new IllegalStateException("Có journal thao tác trước bị gián đoạn. Kiểm tra recover-files trước khi seed.");
        DemoBackup.create(db, config.home);
        install();
        assets = new DemoAssets(config);
        List<DemoAssets.Asset> avatars = new ArrayList<>(), images = new ArrayList<>(), documents = new ArrayList<>();
        for (int i = 0; i < config.users(); i++) avatars.add(assets.avatar(i));
        for (int i = 0; i < Math.min(config.integer("imagePosts", 30), DemoContent.TOPICS.size()); i++) images.add(assets.image(topic(i)));
        Set<String> documentHashes = new HashSet<>();
        for (int i = 0; i < config.documents(); i++) {
            var document = assets.document(documentTopic(i), i);
            if (!documentHashes.add(DemoAssets.sha(document.file()))) {
                document = assets.originalDocument(documentTopic(i), i);
                documentHashes.add(DemoAssets.sha(document.file()));
            }
            documents.add(document);
        }
        String password = "Demo-" + UUID.randomUUID() + "!";
        Path accountFile = config.home.resolve("accounts.tsv");
        if (Files.exists(accountFile)) throw new IllegalStateException("accounts.tsv đã tồn tại; không ghi đè mật khẩu cũ.");
        Files.createFile(accountFile); DemoBackup.privateFile(accountFile);
        db.setAutoCommit(false);
        boolean commitAttempted = false;
        try {
            for (int i = 0; i < config.users(); i++) {
                String[] person = DemoContent.PEOPLE[i];
                String username = "demo_" + person[0];
                long id = insert(db, "users", map("username", username, "password_hash", PasswordUtils.hash(password),
                        "full_name", person[1] + " [Demo]", "email", username + "@example.invalid",
                        "role", "USER", "status", "ACTIVE", "created_at", Timestamp.from(now.minus(Duration.ofDays(30)).plusSeconds(300L + i * 3600L))));
                users.add(id);
                long role = scalar(db, "SELECT id FROM roles WHERE code='USER' AND status='ACTIVE'");
                insert(db, "user_roles", map("user_id", id, "role_id", role));
                Path avatar = persist(avatars.get(i), Path.of(config.server.getAvatarDirectory()));
                update(db, "UPDATE users SET avatar_url=? WHERE id=?", "avatar:" + avatar.getFileName(), id);
                Files.writeString(accountFile, username + "\t" + password + "\t" + person[1] + "\t" + person[2] + "\n", StandardOpenOption.APPEND);
            }
            for (int i = 0; i < config.posts(); i++) {
                int t = (i / 4) % DemoContent.TOPICS.size();
                var topic = topic(t);
                long author = authorFor(t, i);
                String content = topic.posts().get(i % 4);
                Timestamp time = time();
                long id = insert(db, "posts", map("author_id", author, "title", title(content), "content", content,
                        "subject", topic.subject(), "status", "VISIBLE", "created_at", time, "updated_at", time));
                posts.add(id); postTimes.add(time); postTopics.add(t); postAuthors.put(id, author);
                if ((i + 1) * config.integer("imagePosts", 30) / config.posts() > i * config.integer("imagePosts", 30) / config.posts() && !images.isEmpty()) {
                    DemoAssets.Asset image = images.get(t % images.size());
                    attachment(id, author, image, time);
                }
            }
            for (int i = 0; i < config.integer("comments", 250); i++) {
                int p = random.nextInt(Math.max(1, posts.size() * 4 / 5));
                Long parent = null;
                if (i % 4 == 3) {
                    var candidates = rows(db, "SELECT id FROM comments WHERE post_id=? AND parent_comment_id IS NULL LIMIT 1", posts.get(p));
                    if (!candidates.isEmpty()) parent = ((Number) candidates.get(0).get("id")).longValue();
                }
                Timestamp when = after(postTimes.get(p), 3600);
                if (parent != null) when = after(new Timestamp(scalar(db, "SELECT UNIX_TIMESTAMP(created_at)*1000 FROM comments WHERE id=?", parent)), 120);
                long author = users.get(random.nextInt(users.size()));
                long comment = insert(db, "comments", map("post_id", posts.get(p), "author_id", author,
                        "parent_comment_id", parent, "content", DemoContent.comment(topic(postTopics.get(p)), i),
                        "status", "VISIBLE", "created_at", when, "updated_at", when));
                comments.add(comment);
            }
            List<int[]> likes = new ArrayList<>();
            for (int p = 0; p < posts.size(); p++) for (int u = 0; u < users.size(); u++) likes.add(new int[]{p, u});
            Collections.shuffle(likes, random);
            for (int i = 0; i < config.integer("likes", 500); i++) {
                int[] item = likes.get(i);
                insert(db, "post_likes", map("post_id", posts.get(item[0]), "user_id", users.get(item[1]),
                        "created_at", after(postTimes.get(item[0]), 60)));
            }
            List<int[]> follows = new ArrayList<>();
            for (int a = 0; a < users.size(); a++) for (int b = 0; b < users.size(); b++) if (a != b) follows.add(new int[]{a,b});
            Collections.shuffle(follows, random);
            for (int i = 0; i < config.integer("follows", 100); i++) {
                int[] pair = follows.get(i);
                insert(db, "user_follows", map("follower_id", users.get(pair[0]), "following_id", users.get(pair[1]), "created_at", time()));
            }
            createGroups();
            for (int i = 0; i < config.documents(); i++) {
                var a = documents.get(i); var topic = documentTopic(i);
                long uploader = users.get((i / 2) % users.size());
                Path stored = persist(a, Path.of(config.server.getLibraryDirectory()));
                boolean inGroup = i < config.groups();
                Long group = inGroup ? groups.get(i % groups.size()) : null;
                if (inGroup) uploader = users.get((i % groups.size()) * 3 % users.size());
                Timestamp time = time();
                if (inGroup) time = after(new Timestamp(scalar(db, "SELECT UNIX_TIMESTAMP(created_at)*1000 FROM study_groups WHERE id=?", group)), 60);
                insert(db, "documents", map("uploader_id", uploader, "client_request_id", UUID.randomUUID().toString(),
                        "title", "Tài liệu học tập: " + topic.subject() + " [Demo]", "description", "Nguồn: " + a.source()
                                + "\nGiấy phép: " + a.license() + "\nTác giả: " + a.author(), "subject", topic.subject(),
                        "file_kind", a.extension().equals("pdf") ? "PDF" : "TEXT", "original_name", "study-" + (i + 1) + "." + a.extension(),
                        "extension", a.extension(), "mime_type", a.mime(), "size_bytes", Files.size(stored), "sha256", DemoAssets.sha(stored),
                        "stored_name", stored.getFileName().toString(), "visibility", inGroup ? "STUDY_GROUP" : "PUBLIC",
                        "study_group_id", group, "status", "ACTIVE", "created_at", time, "updated_at", time));
                if (i < 5) attachment(posts.get(i), postAuthors.get(posts.get(i)), a, after(postTimes.get(i), 30));
            }
            createMessages();
            createCalls();
            createNotifications();
            DemoCleanup.seal(db);
            update(db, "UPDATE demo_state SET seed_complete=TRUE, running=FALSE WHERE id=1");
            commitAttempted = true;
            db.commit();
            Files.deleteIfExists(config.home.resolve("pending-files.tsv"));
            System.out.println("Đã tạo cộng đồng demo. Tài khoản/mật khẩu lưu riêng tại " + accountFile);
        } catch (Exception e) {
            db.rollback();
            if (!commitAttempted) {
                for (Path file : createdFiles) Files.deleteIfExists(file);
                Files.deleteIfExists(accountFile);
                Files.deleteIfExists(config.home.resolve("pending-files.tsv"));
            }
            throw e;
        } finally { db.setAutoCommit(true); }
    }
    private void createGroups() throws Exception {
        Timestamp born = Timestamp.from(now.minus(Duration.ofDays(29)));
        for (int i = 0; i < config.groups(); i++) {
            long owner = users.get(i * 3 % users.size());
            long chat = insert(db, "chat_groups", map("name", DemoContent.GROUPS[i] + " [Demo]", "owner_id", owner,
                    "created_by", owner, "create_request_id", UUID.randomUUID().toString(), "created_at", born, "updated_at", born));
            long group = insert(db, "study_groups", map("chat_group_id", chat, "description", "Nhóm học tập mô phỏng — "
                    + topic(DemoContent.GROUP_TOPICS[i]).note(), "subject", topic(DemoContent.GROUP_TOPICS[i]).subject(),
                    "group_type", "SUBJECT", "visibility", "PUBLIC", "join_policy", "APPROVAL", "created_by", owner,
                    "created_at", born, "updated_at", born));
            groups.add(group);
            for (int member = 0; member < Math.min(7, users.size()); member++) {
                long user = users.get((i * 3 + member) % users.size());
                insert(db, "chat_group_members", map("group_id", chat, "user_id", user,
                        "role", member == 0 ? "OWNER" : member == 1 ? "ADMIN" : "MEMBER", "status", "ACTIVE",
                        "joined_at", born, "added_by", owner));
            }
        }
    }
    private void createMessages() throws Exception {
        for (int i = 0; i < config.integer("messages", 200); i++) {
            int conversation = i / 8;
            long a = users.get(conversation % users.size()), b = users.get((conversation + 1) % users.size());
            Timestamp sent = Timestamp.from(now.minus(Duration.ofDays(2 + conversation % 25)).plusSeconds((i % 8) * 60L));
            String status = i % 8 < 5 ? "READ" : i % 8 < 7 ? "DELIVERED" : "SENT";
            insert(db, "messages", map("client_message_id", UUID.randomUUID().toString(), "sender_id", i % 2 == 0 ? a : b,
                    "receiver_id", i % 2 == 0 ? b : a, "content", DemoContent.DIALOGUE.get(i % 8), "delivery_mode", "SERVER_RELAY",
                    "status", status, "created_at", sent, "delivered_at", status.equals("SENT") ? null : new Timestamp(sent.getTime() + 1000),
                    "read_at", status.equals("READ") ? new Timestamp(sent.getTime() + 2000) : null));
        }
        for (int i = 0; i < config.integer("groupMessages", 100); i++) {
            int g = (i / 8) % groups.size();
            long chat = scalar(db, "SELECT chat_group_id FROM study_groups WHERE id=?", groups.get(g));
            long sender = users.get((g * 3 + i % Math.min(7, users.size())) % users.size());
            insert(db, "chat_group_messages", map("group_id", chat, "sender_id", sender, "client_message_id", UUID.randomUUID().toString(),
                    "message_type", "TEXT", "content", i % 8 < 4 ? DemoContent.DIALOGUE.get(i % 8)
                            : DemoContent.comment(topic(DemoContent.GROUP_TOPICS[g]), i),
                    "created_at", Timestamp.from(now.minus(Duration.ofDays(2 + i / 8 % 20)).plusSeconds(i % 8 * 90L))));
        }
        for (long group : groups) {
            long chat = scalar(db, "SELECT chat_group_id FROM study_groups WHERE id=?", group);
            long last = scalar(db, "SELECT MAX(id) FROM chat_group_messages WHERE group_id=?", chat);
            update(db, "UPDATE chat_group_members SET last_delivered_message_id=?,last_read_message_id=? WHERE group_id=? AND role IN ('OWNER','ADMIN')", last, last, chat);
        }
    }
    private void createCalls() throws Exception {
        for (int i = 0; i < config.integer("calls", 30); i++) {
            String call = UUID.randomUUID().toString(); Timestamp started = time();
            boolean answered = i % 3 == 0;
            Timestamp answer = answered ? new Timestamp(started.getTime() + 5000) : null;
            Timestamp ended = new Timestamp(started.getTime() + (answered ? 185000 : 20000));
            if (ended.toInstant().isAfter(Instant.now())) ended = Timestamp.from(Instant.now());
            if (i % 5 == 0) {
                int g = i % groups.size(); long starter = users.get(g * 3 % users.size());
                long chat = scalar(db, "SELECT chat_group_id FROM study_groups WHERE id=?", groups.get(g));
                insert(db, "group_calls", map("call_id", call, "group_id", chat, "started_by", starter,
                        "call_type", i % 2 == 0 ? "VIDEO" : "AUDIO", "status", "ENDED", "max_participants", 6,
                        "peak_participants", answered ? 3 : 1, "started_at", started, "ended_at", ended, "end_reason", "ENDED_BY_HOST"));
                for (int p = 0; p < 3; p++) {
                    boolean joined = p == 0 || answered;
                    Timestamp join = p == 0 ? started : joined ? answer : null;
                    insert(db, "group_call_participants", map("call_id", call, "user_id", users.get((g * 3 + p) % users.size()),
                            "result", joined ? "LEFT" : i % 2 == 0 ? "MISSED" : "DECLINED", "joined_at", join,
                            "left_at", joined ? ended : null, "duration_seconds", joined ? (ended.getTime() - join.getTime()) / 1000 : 0,
                            "leave_reason", "CALL_ENDED"));
                }
            } else insert(db, "call_history", map("call_id", call, "caller_id", users.get(i % users.size()),
                    "callee_id", users.get((i + 1) % users.size()), "call_type", i % 2 == 0 ? "VIDEO" : "AUDIO",
                    "status", answered ? "ENDED" : i % 3 == 1 ? "MISSED" : "REJECTED", "started_at", started,
                    "answered_at", answer, "ended_at", ended, "end_reason", answered ? "USER_ENDED" : "NO_ANSWER"));
        }
    }
    private void createNotifications() throws SQLException {
        List<Map<String, Object>> events = new ArrayList<>();
        String ids = String.join(",", users.stream().map(String::valueOf).toList());
        for (var like : rows(db, "SELECT l.post_id,l.user_id,p.author_id,l.created_at FROM post_likes l JOIN posts p ON p.id=l.post_id WHERE p.author_id<>l.user_id AND p.author_id IN ("
                + ids + ") AND l.user_id IN (" + ids + ") ORDER BY l.created_at")) {
            events.add(map("user_id", like.get("author_id"), "actor_id", like.get("user_id"), "type", "LIKE",
                    "reference_type", "POST", "reference_id", String.valueOf(like.get("post_id")),
                    "content", "đã thích bài viết của bạn", "created_at", like.get("created_at")));
        }
        for (var follow : rows(db, "SELECT * FROM user_follows WHERE follower_id IN (" + ids + ") AND following_id IN (" + ids + ")"))
            events.add(map("user_id", follow.get("following_id"), "actor_id", follow.get("follower_id"), "type", "FOLLOW",
                    "reference_type", "USER", "reference_id", String.valueOf(follow.get("follower_id")),
                    "content", "đã bắt đầu theo dõi bạn", "created_at", follow.get("created_at")));
        for (var comment : rows(db, "SELECT c.*,p.author_id AS post_author,parent.author_id AS parent_author FROM comments c JOIN posts p ON p.id=c.post_id"
                + " LEFT JOIN comments parent ON parent.id=c.parent_comment_id WHERE c.author_id IN (" + ids + ") AND p.author_id IN (" + ids + ")")) {
            Object recipient = comment.get("parent_author") == null ? comment.get("post_author") : comment.get("parent_author");
            if (!users.contains(((Number) recipient).longValue()) || recipient.equals(comment.get("author_id"))) continue;
            events.add(map("user_id", recipient, "actor_id", comment.get("author_id"), "type", comment.get("parent_author") == null ? "COMMENT" : "REPLY",
                    "reference_type", "POST", "reference_id", String.valueOf(comment.get("post_id")),
                    "content", comment.get("parent_author") == null ? "đã bình luận bài viết của bạn" : "đã trả lời bình luận của bạn", "created_at", comment.get("created_at")));
        }
        Collections.shuffle(events, random);
        for (int n = 0; n < Math.min(events.size(), config.integer("notifications", 100)); n++) {
            Map<String, Object> event = events.get(n);
            event.put("is_read", n % 3 == 0); event.put("read_at", n % 3 == 0 ? event.get("created_at") : null);
            insert(db, "notifications", event);
        }
    }
    private void attachment(long post, long uploader, DemoAssets.Asset asset, Timestamp time) throws Exception {
        Path file = persist(asset, Path.of(config.server.getUploadDirectory()));
        insert(db, "post_attachments", map("post_id", post, "uploader_id", uploader,
                "original_name", "study." + asset.extension(), "stored_name", file.getFileName().toString(),
                "mime_type", asset.mime(), "attachment_type", asset.mime().startsWith("image/") ? "IMAGE" : "DOCUMENT",
                "size_bytes", Files.size(file), "storage_path", file.toAbsolutePath().toString(), "status", "ACTIVE", "created_at", time));
        update(db, "UPDATE posts SET content=CONCAT(content,?) WHERE id=?", "\n\nNguồn tệp: " + asset.source()
                + "\nGiấy phép: " + asset.license() + "\nTác giả: " + asset.author(), post);
    }
    Path persist(DemoAssets.Asset asset, Path directory) throws Exception {
        directory = directory.toAbsolutePath().normalize(); Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory)) throw new IllegalStateException("Không ghi vào symlink");
        long size = Files.size(asset.file());
        long limit = (asset.mime().startsWith("image/") ? Math.min(5, config.server.getMaxImageMb())
                : Math.min(20, Math.min(config.server.getMaxDocumentMb(), config.server.getMaxLibraryMb()))) * 1024L * 1024;
        if (size > limit || storage() + size > config.storageBytes()) throw new IllegalStateException("Vượt quota demo");
        Path file = directory.resolve(UUID.randomUUID() + "." + asset.extension());
        String hash = DemoAssets.sha(asset.file());
        Files.writeString(config.home.resolve("pending-files.tsv"), file + "\t" + hash + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        Files.copy(asset.file(), file);
        createdFiles.add(file);
        if (!DemoAssets.sha(file).equals(hash)) throw new IllegalStateException("Copy checksum mismatch");
        update(db, "INSERT INTO demo_files(path,sha256,source,license,author,size_bytes) VALUES (?,?,?,?,?,?)",
                file.toString(), hash, asset.source(), asset.license(), asset.author(), size);
        return file;
    }
    long storage() throws Exception {
        long cache = 0;
        if (Files.isDirectory(config.home.resolve("cache"))) try (var paths = Files.walk(config.home.resolve("cache"))) {
            for (Path p : paths.filter(Files::isRegularFile).toList()) cache += Files.size(p);
        }
        return cache + scalar(db, "SELECT COALESCE(SUM(size_bytes),0) FROM demo_files");
    }
    DemoContent.Topic topic(int i) { return DemoContent.TOPICS.get(i % DemoContent.TOPICS.size()); }
    private DemoContent.Topic documentTopic(int i) {
        List<Integer> order = new ArrayList<>();
        for (int index : DemoContent.GROUP_TOPICS) order.add(index);
        for (int index = 0; index < DemoContent.TOPICS.size(); index++) if (!order.contains(index)) order.add(index);
        return topic(order.get(i % order.size()));
    }
    private long authorFor(int topic, int i) {
        int[] active = {0, 3, 5, 7, 13, 13, 14, 11, 12, 15, 2, 9, 8, 16, 10, 6, 19, 17, 17, 6};
        return users.get((i % 4 < 2 ? active[topic % active.length] : i * 7) % users.size());
    }
    Timestamp time() {
        int hour = new int[]{9, 12, 18, 19, 20, 21, 22}[random.nextInt(7)];
        LocalDateTime value = LocalDate.now().minusDays(1 + random.nextInt(28)).atTime(hour, random.nextInt(60), random.nextInt(60));
        return Timestamp.valueOf(value);
    }
    Timestamp after(Timestamp start, int minDelay) {
        long end = now.toEpochMilli();
        long lower = Math.min(start.getTime() + minDelay * 1000L, end);
        return new Timestamp(lower + (long) (random.nextDouble() * Math.max(0, end - lower)));
    }
    static String title(String content) { return content.substring(0, Math.min(90, content.length())); }
}
