package com.studyconnect.server.demo;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import static com.studyconnect.server.demo.DemoSql.*;

final class DemoCleanup {
    private final Connection db;
    private final DemoConfig config;
    DemoCleanup(Connection db, DemoConfig config) { this.db = db; this.config = config; }
    static String fingerprint(Map<String, Object> row) throws Exception {
        Set<String> mutable = Set.of("last_seen", "updated_at", "download_count", "view_count", "read_at",
                "delivered_at", "is_read", "last_delivered_message_id", "last_read_message_id");
        StringBuilder value = new StringBuilder();
        for (var entry : new TreeMap<>(row).entrySet()) {
            if (mutable.contains(entry.getKey())) continue;
            if (entry.getKey().equals("status") && row.containsKey("client_message_id") && row.containsKey("receiver_id")) continue;
            String item = String.valueOf(entry.getValue());
            value.append(entry.getKey()).append(':').append(item.length()).append(':').append(item).append(';');
        }
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(StandardCharsets.UTF_8)));
    }
    static void seal(Connection db) throws Exception {
        for (var entry : rows(db, "SELECT seq,table_name,row_key FROM demo_records WHERE fingerprint IS NULL")) {
            String table = entry.get("table_name").toString(), key = entry.get("row_key").toString();
            var current = rows(db, "SELECT * FROM " + name(table) + " WHERE " + where(key), params(key));
            if (!current.isEmpty()) update(db, "UPDATE demo_records SET fingerprint=? WHERE seq=?", fingerprint(current.get(0)), entry.get("seq"));
        }
    }
    List<String> conflicts(boolean lockRows) throws Exception {
        List<String> conflicts = new ArrayList<>();
        Map<String, Set<String>> tracked = new HashMap<>();
        var ledger = rows(db, "SELECT * FROM demo_records ORDER BY seq");
        for (var entry : ledger) tracked.computeIfAbsent(entry.get("table_name").toString(), unused -> new HashSet<>())
                .add(entry.get("row_key").toString());
        for (var entry : ledger) {
            String table = entry.get("table_name").toString(), key = entry.get("row_key").toString();
            var existing = rows(db, "SELECT * FROM " + name(table) + " WHERE " + where(key) + (lockRows ? " FOR UPDATE" : ""), params(key));
            if (existing.isEmpty()) continue;
            var row = existing.get(0);
            if (entry.get("fingerprint") == null || !entry.get("fingerprint").equals(fingerprint(row)))
                conflicts.add("Bản ghi đã thay đổi: " + table + " " + key);
            for (var fk : rows(db, """
                    SELECT k.TABLE_NAME,k.COLUMN_NAME,k.REFERENCED_COLUMN_NAME,r.DELETE_RULE
                    FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r
                      ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME
                    WHERE k.REFERENCED_TABLE_SCHEMA=DATABASE() AND k.TABLE_SCHEMA=DATABASE()
                      AND k.REFERENCED_TABLE_NAME=?
                    """, table)) {
                String child = fk.get("TABLE_NAME").toString(), column = fk.get("COLUMN_NAME").toString();
                if (Set.of("audit_logs", "security_events").contains(child) && "SET NULL".equals(fk.get("DELETE_RULE"))) continue;
                Object ref = row.get(fk.get("REFERENCED_COLUMN_NAME").toString());
                List<String> pk = primaryKey(db, child);
                for (var linked : rows(db, "SELECT * FROM " + name(child) + " WHERE " + name(column) + "=?", ref)) {
                    if (!tracked.getOrDefault(child, Set.of()).contains(key(linked, pk))) {
                        conflicts.add("Dữ liệu ngoài demo tham chiếu " + table + ": " + child + " " + key(linked, pk));
                        if (conflicts.size() >= 30) return conflicts;
                    }
                }
            }
        }
        // These references are polymorphic and have no foreign key in the application schema.
        for (String table : List.of("content_reports", "moderation_actions")) {
            if (scalar(db, "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND COLUMN_NAME='target_id'", table) == 0) continue;
            for (String type : List.of("POST", "COMMENT", "DOCUMENT", "USER")) {
                String target = Map.of("POST", "posts", "COMMENT", "comments", "DOCUMENT", "documents", "USER", "users").get(type);
                for (var entry : ledger) if (target.equals(entry.get("table_name"))) {
                    long id = Long.parseLong(JsonParser.parseString(entry.get("row_key").toString()).getAsJsonObject().get("id").getAsString());
                    if (scalar(db, "SELECT COUNT(*) FROM " + name(table) + " WHERE target_type=? AND target_id=?", type, id) > 0)
                        conflicts.add("Giữ lại báo cáo/kiểm duyệt liên quan: " + table + " " + type + " " + id);
                }
            }
        }
        return conflicts;
    }
    void cleanup(boolean confirm) throws Exception {
        lock(db);
        if (!DemoSeeder.installed(db)) { System.out.println("Chưa có dữ liệu demo."); return; }
        if (!confirm) {
            var conflicts = conflicts(false);
            System.out.println("Cleanup dry-run. Xung đột: " + conflicts.size()); conflicts.forEach(System.out::println);
            System.out.println("Dùng cleanup --confirm khi đã dừng Server và các Client."); return;
        }
        recover();
        DemoBackup.create(db, config.home);
        db.setAutoCommit(false);
        List<Map<String, Object>> files;
        try {
            List<String> conflicts = conflicts(true);
            if (!conflicts.isEmpty()) throw new IllegalStateException(String.join("\n", conflicts));
            files = rows(db, "SELECT * FROM demo_files");
            for (var file : files) {
                Path path = Path.of(file.get("path").toString());
                checkFile(path, file.get("sha256").toString());
                for (String table : List.of("users", "post_attachments", "documents")) {
                    String predicate = table.equals("users") ? "avatar_url=?" : table.equals("documents") ? "stored_name=?" : "stored_name=? OR storage_path=?";
                    Object[] args = table.equals("users") ? new Object[]{"avatar:" + path.getFileName()}
                            : table.equals("documents") ? new Object[]{path.getFileName().toString()} : new Object[]{path.getFileName().toString(), path.toString()};
                    for (var reference : rows(db, "SELECT * FROM " + name(table) + " WHERE " + predicate, args))
                        if (scalar(db, "SELECT COUNT(*) FROM demo_records WHERE table_name=? AND row_key=?", table, key(reference, primaryKey(db, table))) == 0)
                            throw new IllegalStateException("File demo đang được dữ liệu ngoài demo sử dụng; giữ lại: " + path.getFileName());
                }
            }
            for (var row : rows(db, "SELECT * FROM demo_records ORDER BY seq DESC")) {
                String table = row.get("table_name").toString(), key = row.get("row_key").toString();
                update(db, "DELETE FROM " + name(table) + " WHERE " + where(key), params(key));
            }
            Files.writeString(config.home.resolve("pending-files.tsv"), "", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            for (var file : files) Files.writeString(config.home.resolve("pending-files.tsv"), file.get("path") + "\t" + file.get("sha256") + "\n", StandardOpenOption.APPEND);
            update(db, "DELETE FROM demo_records"); update(db, "DELETE FROM demo_files"); update(db, "DELETE FROM demo_daily");
            update(db, "UPDATE demo_state SET seed_complete=FALSE,running=FALSE,activity_count=0,attempt_count=0,last_activity=NULL WHERE id=1");
            db.commit();
        } catch (Exception e) { db.rollback(); throw e; }
        finally { db.setAutoCommit(true); }
        recover();
        Files.deleteIfExists(config.home.resolve("accounts.tsv"));
        System.out.println("Đã xóa dữ liệu demo. Audit/security log được giữ lại. Cache và backup được giữ nguyên.");
    }
    private void checkFile(Path file, String hash) throws Exception {
        file = file.toAbsolutePath().normalize();
        Set<Path> roots = new HashSet<>();
        for (String root : List.of(config.server.getUploadDirectory(), config.server.getAvatarDirectory(), config.server.getLibraryDirectory())) {
            Path path = Path.of(root).toAbsolutePath().normalize();
            if (Files.exists(path)) roots.add(path.toRealPath());
        }
        if (!roots.contains(file.getParent().toRealPath()) || Files.isSymbolicLink(file)
                || !file.getFileName().toString().matches("[0-9a-f-]{36}\\.(png|jpg|pdf|txt)"))
            throw new IllegalStateException("Đường dẫn cleanup không an toàn");
        if (Files.exists(file) && !DemoAssets.sha(file).equals(hash)) throw new IllegalStateException("File đã thay đổi: " + file.getFileName());
    }
    void recover() throws Exception {
        Path journal = config.home.resolve("pending-files.tsv");
        if (!Files.exists(journal)) return;
        List<String> remaining = new ArrayList<>();
        for (String line : Files.readAllLines(journal)) {
            if (line.isBlank()) continue;
            String[] fields = line.split("\t");
            if (fields.length != 2) throw new IllegalStateException("Journal không hợp lệ");
            Path file = Path.of(fields[0]); checkFile(file, fields[1]);
            String stored = file.getFileName().toString();
            long referenced = scalar(db, "SELECT COUNT(*) FROM post_attachments WHERE storage_path=? OR stored_name=?", file.toString(), stored)
                    + scalar(db, "SELECT COUNT(*) FROM documents WHERE stored_name=?", stored)
                    + scalar(db, "SELECT COUNT(*) FROM users WHERE avatar_url=?", "avatar:" + stored);
            if (referenced == 0) Files.deleteIfExists(file);
            else if (!DemoSeeder.installed(db) || scalar(db, "SELECT COUNT(*) FROM demo_files WHERE path=? AND sha256=?", file.toString(), fields[1]) == 0)
                remaining.add(line);
        }
        if (remaining.isEmpty()) Files.deleteIfExists(journal);
        else { Files.write(journal, remaining); throw new IllegalStateException("Có file đang được dữ liệu ngoài demo tham chiếu; giữ journal."); }
    }
}
