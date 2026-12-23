package com.studyconnect.server.demo;

import com.google.gson.*;
import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.util.JsonUtils;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static com.studyconnect.server.demo.DemoSql.*;

final class DemoSimulator {
    final Connection db;
    final DemoConfig config;
    final Random random = new Random();
    final DemoAssets assets;
    final Map<Long, String[]> accounts = new LinkedHashMap<>();
    private static final Map<String, String> ACTORS = Map.of("posts", "author_id", "comments", "author_id",
            "messages", "sender_id", "chat_group_messages", "sender_id", "documents", "uploader_id",
            "post_attachments", "uploader_id", "notifications", "actor_id");
    private boolean running;
    DemoSimulator(Connection db, DemoConfig config) throws Exception {
        this.db = db; this.config = config; assets = new DemoAssets(config);
        if (!DemoSeeder.installed(db) || scalar(db, "SELECT seed_complete FROM demo_state WHERE id=1") != 1)
            throw new IllegalStateException("Cần seed thành công trước.");
        Map<String, Long> users = new HashMap<>();
        for (var row : owned("users")) {
            if (!"USER".equals(row.get("role")) || !row.get("username").toString().startsWith("demo_"))
                throw new SecurityException("Demo account đã đổi vai trò hoặc định danh");
            long id = ((Number) row.get("id")).longValue();
            if (scalar(db, "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.code<>'USER'", id) > 0)
                throw new SecurityException("Demo account có quyền cao hơn USER");
            users.put(row.get("username").toString(), id);
        }
        for (String line : Files.readAllLines(config.home.resolve("accounts.tsv"))) {
            String[] fields = line.split("\t");
            if (fields.length < 2 || !users.containsKey(fields[0])) throw new SecurityException("accounts.tsv không khớp ledger");
            accounts.put(users.get(fields[0]), fields);
        }
        if (accounts.size() < 2) throw new IllegalStateException("Thiếu tài khoản demo");
    }
    List<Map<String, Object>> owned(String table) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        for (var entry : rows(db, "SELECT row_key FROM demo_records WHERE table_name=?", table)) {
            String key = entry.get("row_key").toString();
            result.addAll(rows(db, "SELECT * FROM " + name(table) + " WHERE " + where(key), params(key)));
        }
        return result;
    }
    private boolean reserve(String kind, int limit) throws SQLException {
        String day = LocalDate.now().toString();
        update(db, "INSERT IGNORE INTO demo_daily(day,kind,count) VALUES (?,?,0)", day, kind);
        return update(db, "UPDATE demo_daily SET count=count+1 WHERE day=? AND kind=? AND count<?", day, kind, limit) == 1;
    }
    void run() throws Exception {
        lock(db);
        Path pending = config.home.resolve("pending-activity.json");
        if (Files.exists(pending)) throw new IllegalStateException("Cần recover-activity trước khi chạy tiếp.");
        update(db, "UPDATE demo_state SET running=TRUE,heartbeat=CURRENT_TIMESTAMP WHERE id=1");
        running = true;
        long deadline = System.nanoTime() + Duration.ofMinutes(config.integer("duration.minutes", 480)).toNanos();
        System.out.println("Simulator đang chạy, tối đa 1 TCP + 1 kết nối upload. Dùng stop từ terminal khác hoặc Ctrl+C.");
        try {
            while (System.nanoTime() < deadline && scalar(db, "SELECT running FROM demo_state WHERE id=1") == 1) {
                if (scalar(db, "SELECT attempt_count FROM demo_state WHERE id=1") >= config.integer("total.activities", 2000)) break;
                if (!reserve("ACTIVITY", config.integer("daily.activities", 300))) break;
                try { step(null); }
                catch (Exception e) { log("FAILED", e.getClass().getSimpleName());
                    if (Files.exists(pending)) throw new IllegalStateException("Hoạt động cần đối soát; dùng recover-activity.", e); }
                int min = config.integer("interval.min.seconds", 30), max = config.integer("interval.max.seconds", 180);
                long waitUntil = System.nanoTime() + Duration.ofSeconds(min + random.nextInt(max - min + 1)).toNanos();
                while (System.nanoTime() < Math.min(waitUntil, deadline) && scalar(db, "SELECT running FROM demo_state WHERE id=1") == 1) {
                    update(db, "UPDATE demo_state SET heartbeat=CURRENT_TIMESTAMP WHERE id=1"); Thread.sleep(1000);
                }
            }
        } finally { running = false; update(db, "UPDATE demo_state SET running=FALSE,heartbeat=CURRENT_TIMESTAMP WHERE id=1"); }
    }
    void step(String forced) throws Exception {
        if (update(db, "UPDATE demo_state SET attempt_count=attempt_count+1 WHERE id=1 AND attempt_count<?", config.integer("total.activities", 2000)) == 0) return;
        List<Long> ids = List.copyOf(accounts.keySet());
        long actor = ids.get(random.nextInt(ids.size()));
        if (scalar(db, "SELECT COUNT(*) FROM users WHERE id=? AND role='USER' AND status='ACTIVE'", actor) != 1
                || scalar(db, "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.code<>'USER'", actor) != 0)
            throw new SecurityException("Tài khoản demo đã bị khóa hoặc thay đổi quyền; không tự khôi phục.");
        String kind = forced == null ? List.of("LIKE", "LIKE", "COMMENT", "COMMENT", "REPLY", "FOLLOW", "MESSAGE", "GROUP_MESSAGE", "POST", "IMAGE", "DOCUMENT").get(random.nextInt(11)) : forced;
        if (Set.of("POST", "IMAGE", "DOCUMENT").contains(kind)) {
            String table = kind.equals("DOCUMENT") ? "documents" : "posts";
            int total = config.integer(kind.equals("DOCUMENT") ? "total.documents" : "total.posts", kind.equals("DOCUMENT") ? 60 : 300);
            int daily = config.integer(kind.equals("DOCUMENT") ? "daily.documents" : "daily.posts", kind.equals("DOCUMENT") ? 3 : 12);
            if (scalar(db, "SELECT COUNT(*) FROM demo_records WHERE table_name=?", table) >= total || !reserve(table, daily)) return;
        }
        JsonObject journal = new JsonObject(); journal.addProperty("actor", actor); journal.addProperty("kind", kind);
        JsonObject before = new JsonObject();
        for (String table : ACTORS.keySet()) before.addProperty(table, scalar(db, "SELECT COALESCE(MAX(id),0) FROM " + name(table)));
        journal.add("before", before);
        long target = 0;
        Map<String, Object> post = null;
        DemoContent.Topic topic = DemoContent.TOPICS.get(random.nextInt(DemoContent.TOPICS.size()));
        if (Set.of("LIKE", "COMMENT", "REPLY").contains(kind)) {
            var posts = owned("posts").stream().filter(p -> "VISIBLE".equals(p.get("status"))
                    && accounts.containsKey(((Number) p.get("author_id")).longValue())).toList();
            if (posts.isEmpty()) return;
            post = posts.get(random.nextInt(posts.size())); target = ((Number) post.get("id")).longValue();
            String subject = post.get("subject").toString();
            topic = DemoContent.TOPICS.stream().filter(t -> t.subject().equals(subject)).findFirst().orElse(topic);
        }
        if (Set.of("FOLLOW", "MESSAGE").contains(kind)) {
            List<Long> others = ids.stream().filter(id -> id != actor).toList();
            target = others.get(random.nextInt(others.size()));
        }
        if (kind.equals("GROUP_MESSAGE")) {
            var memberships = rows(db, "SELECT group_id FROM chat_group_members WHERE user_id=? AND status='ACTIVE'", actor);
            List<Long> safe = new ArrayList<>();
            for (var membership : memberships) {
                long group = ((Number) membership.get("group_id")).longValue();
                boolean allDemo = rows(db, "SELECT user_id FROM chat_group_members WHERE group_id=? AND status='ACTIVE'", group)
                        .stream().allMatch(r -> accounts.containsKey(((Number) r.get("user_id")).longValue()));
                if (allDemo && !rows(db, "SELECT row_key FROM demo_records WHERE table_name='chat_groups' AND row_key=?", "{\"id\":\"" + group + "\"}").isEmpty()) safe.add(group);
            }
            if (safe.isEmpty()) return;
            target = safe.get(random.nextInt(safe.size()));
            var groupTopic = rows(db, "SELECT subject FROM study_groups WHERE chat_group_id=?", target);
            if (!groupTopic.isEmpty()) {
                String subject = groupTopic.get(0).get("subject").toString();
                topic = DemoContent.TOPICS.stream().filter(t -> t.subject().equals(subject)).findFirst().orElse(topic);
            }
        }
        journal.addProperty("target", target);
        DemoAssets.Asset asset = null;
        if (kind.equals("IMAGE")) asset = assets.image(topic);
        if (kind.equals("DOCUMENT")) {
            // Simulator creates new original exercises; downloaded books remain cached and are not duplicated.
            int index = Math.toIntExact(scalar(db, "SELECT activity_count FROM demo_state WHERE id=1")) + 100;
            Path text = config.home.resolve("cache/simulator-worksheet.txt");
            Files.write(text, DemoContent.document(topic, index));
            asset = new DemoAssets.Asset(text, "txt", "text/plain", "StudyConnect original learning notes", "CC BY 4.0", "StudyConnect demo");
        }
        if (asset != null) {
            long bytes = Files.size(asset.file());
            long used = new DemoSeeder(db, config).storage();
            if (used + bytes > config.storageBytes()) throw new IllegalStateException("Quota demo đã đầy");
            journal.addProperty("source", asset.source()); journal.addProperty("license", asset.license()); journal.addProperty("author", asset.author());
        }
        Files.writeString(config.home.resolve("pending-activity.json"), journal.toString(), StandardOpenOption.CREATE_NEW);
        String[] account = accounts.get(actor);
        try (DemoPeer peer = new DemoPeer(config)) {
            peer.login(account[0], account[1], actor);
            switch (kind) {
                case "LIKE" -> peer.call(ActionType.LIKE_POST, target);
                case "COMMENT", "REPLY" -> {
                    Long parent = null;
                    if (kind.equals("REPLY")) {
                        var parents = owned("comments").stream().filter(c -> ((Number)c.get("post_id")).longValue() == journal.get("target").getAsLong()
                                && accounts.containsKey(((Number)c.get("author_id")).longValue()) && "VISIBLE".equals(c.get("status"))).toList();
                        if (!parents.isEmpty()) parent = ((Number)parents.get(random.nextInt(parents.size())).get("id")).longValue();
                    }
                    peer.call(ActionType.CREATE_COMMENT, new CreateCommentDTO(target, DemoContent.comment(topic, random.nextInt(6)), parent));
                }
                case "FOLLOW" -> peer.call(ActionType.FOLLOW_USER, target);
                case "MESSAGE" -> {
                    SendMessageDTO message = new SendMessageDTO(); message.setClientMessageId(UUID.randomUUID().toString());
                    message.setReceiverId(target); message.setContent("Mình đang ôn " + topic.subject() + ". Tối nay cùng trao đổi bài luyện nhé?");
                    message.setDeliveryMode(MessageDeliveryMode.SERVER_RELAY); message.setCreatedAt(System.currentTimeMillis());
                    peer.call(ActionType.SEND_MESSAGE, message);
                }
                case "GROUP_MESSAGE" -> peer.call(ActionType.GROUP_SEND_MESSAGE,
                        new SendGroupMessageDTO(target, UUID.randomUUID().toString(), DemoContent.comment(topic, random.nextInt(6))));
                case "POST", "IMAGE" -> {
                    String content = topic.posts().get(random.nextInt(4));
                    CreatePostDTO command = new CreatePostDTO(DemoSeeder.title(content), content, topic.subject());
                    if (asset != null) {
                        PostAttachmentDTO uploaded = JsonUtils.fromJson(peer.upload("UPLOAD_POST_ATTACHMENT", asset, null), PostAttachmentDTO.class);
                        command.setAttachmentIds(List.of(uploaded.getId()));
                        command.setContent(content + "\n\nNguồn ảnh: " + asset.source() + "\n" + asset.license() + " — " + asset.author());
                    }
                    peer.call(ActionType.CREATE_POST, command);
                }
                case "DOCUMENT" -> {
                    DocumentCommandDTO meta = new DocumentCommandDTO(); meta.setRequestId(UUID.randomUUID().toString());
                    meta.setTitle("Bài luyện " + topic.subject() + " [Demo] " + System.currentTimeMillis());
                    meta.setSubject(topic.subject()); meta.setDescription("Nội dung nguyên bản, CC BY 4.0. Chưa lập chỉ mục AI.");
                    meta.setVisibility("PUBLIC"); peer.upload("UPLOAD_DOCUMENT", asset, meta);
                }
                default -> throw new IllegalArgumentException("Hoạt động demo không hợp lệ");
            }
            peer.call(ActionType.LOGOUT, null);
        } finally { recoverActivity(); }
        update(db, "UPDATE demo_state SET activity_count=activity_count+1,last_activity=CURRENT_TIMESTAMP WHERE id=1");
        log(kind, "OK");
    }
    void recoverActivity() throws Exception {
        Path file = config.home.resolve("pending-activity.json");
        if (!Files.exists(file)) return;
        JsonObject journal = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        long actor = journal.get("actor").getAsLong(), target = journal.get("target").getAsLong();
        if (!accounts.containsKey(actor)) throw new SecurityException("Journal không thuộc tài khoản demo");
        String kind = journal.get("kind").getAsString();
        db.setAutoCommit(false);
        try {
            for (var entry : ACTORS.entrySet()) {
                String table = entry.getKey();
                long before = journal.getAsJsonObject("before").get(table).getAsLong();
                for (var row : rows(db, "SELECT * FROM " + name(table) + " WHERE id>? AND " + name(entry.getValue()) + "=?", before, actor)) {
                    for (String userColumn : List.of("receiver_id", "user_id", "actor_id", "author_id", "uploader_id", "sender_id"))
                        if (row.get(userColumn) instanceof Number n && !accounts.containsKey(n.longValue()))
                            throw new SecurityException("Bản ghi mới liên quan người thật; giữ nguyên để kiểm tra");
                    track(db, table, key(row, primaryKey(db, table)));
                    if (table.equals("documents") || table.equals("post_attachments")) {
                        Path stored = table.equals("documents") ? Path.of(config.server.getLibraryDirectory()).toAbsolutePath().resolve(row.get("stored_name").toString())
                                : Path.of(row.get("storage_path").toString()).toAbsolutePath();
                        update(db, "INSERT IGNORE INTO demo_files(path,sha256,source,license,author,size_bytes) VALUES (?,?,?,?,?,?)",
                                stored.normalize().toString(), DemoAssets.sha(stored), journal.has("source") ? journal.get("source").getAsString() : "StudyConnect demo",
                                journal.has("license") ? journal.get("license").getAsString() : "CC0", journal.has("author") ? journal.get("author").getAsString() : "StudyConnect demo", Files.size(stored));
                    }
                }
            }
            if (kind.equals("LIKE")) {
                if (!rows(db, "SELECT * FROM post_likes WHERE post_id=? AND user_id=?", target, actor).isEmpty())
                    track(db, "post_likes", "{\"post_id\":\"" + target + "\",\"user_id\":\"" + actor + "\"}");
            }
            if (kind.equals("FOLLOW")) {
                if (!accounts.containsKey(target)) throw new SecurityException("Không theo dõi tài khoản thật");
                if (!rows(db, "SELECT * FROM user_follows WHERE follower_id=? AND following_id=?", actor, target).isEmpty())
                    track(db, "user_follows", "{\"follower_id\":\"" + actor + "\",\"following_id\":\"" + target + "\"}");
            }
            DemoCleanup.seal(db); db.commit(); Files.delete(file);
        } catch (Exception e) { db.rollback(); throw e; }
        finally { db.setAutoCommit(true); }
    }
    private void log(String kind, String result) throws Exception {
        Path file = config.home.resolve("activity.log");
        if (Files.exists(file) && Files.size(file) > 1024 * 1024) Files.move(file, config.home.resolve("activity.previous.log"), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(file, Instant.now() + " " + kind + " " + result + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        System.out.println("[DEMO] " + kind + " " + result);
    }
}
