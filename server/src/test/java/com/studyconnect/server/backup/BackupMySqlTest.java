package com.studyconnect.server.backup;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sao lưu/khôi phục trên MySQL thật. Chỉ chạy với MySQL nháp trên máy (cùng cờ với các test MySQL khác):
 * {@code -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect?...}. Test tạo hai database
 * riêng {@code sc_backup_src_test}, {@code sc_backup_restore_test} và xóa chúng khi xong; database studyconnect chỉ
 * được ĐỌC (sao lưu rồi khôi phục thử sang database riêng).
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class BackupMySqlTest {
    private static final String SOURCE = "sc_backup_src_test";
    private static final String TARGET = "sc_backup_restore_test";
    private static String baseUrl;

    @TempDir
    Path temp;

    @BeforeAll
    static void createDatabases() throws SQLException {
        baseUrl = System.getProperty("studyconnect.test.mysql.rbac.url");
        try (Connection connection = open(baseUrl); Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + SOURCE);
            statement.execute("DROP DATABASE IF EXISTS " + TARGET);
            statement.execute("CREATE DATABASE " + SOURCE + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            statement.execute("CREATE DATABASE " + TARGET + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
    }

    @AfterAll
    static void dropDatabases() throws SQLException {
        try (Connection connection = open(baseUrl); Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + SOURCE);
            statement.execute("DROP DATABASE IF EXISTS " + TARGET);
        }
    }

    private static String urlFor(String database) {
        return baseUrl.replaceFirst("(jdbc:mysql://[^/]+/)[^?]*", "$1" + database);
    }

    private static Connection open(String url) throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", System.getProperty("studyconnect.test.mysql.rbac.user", "root"));
        properties.setProperty("password", System.getProperty("studyconnect.test.mysql.rbac.password", ""));
        return DriverManager.getConnection(url, properties);
    }

    private static void seedSource() throws SQLException {
        try (Connection connection = open(urlFor(SOURCE)); Statement statement = connection.createStatement()) {
            MySqlRestorer.dropAll(connection);
            statement.execute("SET SESSION FOREIGN_KEY_CHECKS = 1");
            statement.execute("""
                    CREATE TABLE kitchen (
                      id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                      name VARCHAR(100) NOT NULL,
                      body TEXT NULL,
                      data BLOB NULL,
                      payload JSON NULL,
                      d DATE NULL,
                      dt DATETIME(3) NULL,
                      ts TIMESTAMP(3) NULL,
                      flag BIT(1) NULL,
                      amount DECIMAL(10,2) NULL,
                      ratio DOUBLE NULL,
                      kind ENUM('A','B') NOT NULL DEFAULT 'A',
                      created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      open_flag TINYINT GENERATED ALWAYS AS (IF(kind = 'A', 1, NULL)) STORED,
                      KEY idx_open (open_flag)
                    ) ENGINE=InnoDB COMMENT='bảng thử; có dấu chấm phẩy'""");
            statement.execute("""
                    CREATE TABLE child (
                      id INT AUTO_INCREMENT PRIMARY KEY,
                      kitchen_id BIGINT UNSIGNED NOT NULL,
                      CONSTRAINT fk_child_kitchen FOREIGN KEY (kitchen_id) REFERENCES kitchen (id) ON DELETE CASCADE
                    ) ENGINE=InnoDB""");
            statement.execute("""
                    CREATE TRIGGER trg_kitchen_no_update BEFORE UPDATE ON kitchen FOR EACH ROW
                    BEGIN
                      IF OLD.kind = 'B' THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'kitchen loại B chỉ ghi thêm; không sửa';
                      END IF;
                    END""");
            statement.execute("CREATE VIEW v_kitchen AS SELECT id, name FROM kitchen WHERE kind = 'A'");
            statement.execute("SET SESSION time_zone = '+07:00'");
            statement.execute("SET SESSION sql_mode = CONCAT(@@sql_mode, ',NO_AUTO_VALUE_ON_ZERO')");
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO kitchen (id, name, body, data, payload, d, dt, ts, flag, amount, ratio, kind)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                byte[] all = new byte[256];
                for (int i = 0; i < all.length; i++) all[i] = (byte) i;
                Object[][] rows = {
                        {0L, "dòng id 0", "O'Reilly \\ gạch ngược", all, "{\"a\": [1, \"x\"]}", "2026-12-20",
                                "2026-12-20 23:59:59.123", "2026-12-20 07:00:00.456", true, "12.30", 0.1, "A"},
                        {5L, "Emoji 😀 và tiếng Việt", "dòng\nmới\r\ttab\u0000nul\u001Aeof", new byte[0], null, null,
                                null, null, false, "-1.00", -2.5e-7, "B"},
                        {null, "SELECT * INTO OUTFILE '/tmp/x'; GRANT ALL", null, null, "[]", "1999-01-01", null,
                                "2038-01-19 10:14:07.999", null, null, null, "A"}
                };
                for (Object[] row : rows) {
                    for (int i = 0; i < row.length; i++) insert.setObject(i + 1, row[i]);
                    insert.executeUpdate();
                }
            }
            statement.execute("INSERT INTO child (kitchen_id) VALUES (0), (5), (5)");
            statement.execute("ALTER TABLE kitchen AUTO_INCREMENT = 100");
        }
    }

    private static List<String> snapshot(String database) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection connection = open(urlFor(database)); Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION time_zone = '+00:00'");
            try (ResultSet result = statement.executeQuery("""
                    SELECT id, name, body, HEX(data), CAST(payload AS CHAR), d, CAST(dt AS CHAR), CAST(ts AS CHAR),
                           CAST(flag AS UNSIGNED), amount, ratio, kind, CAST(created_at AS CHAR), open_flag
                      FROM kitchen ORDER BY id""")) {
                while (result.next()) {
                    StringBuilder row = new StringBuilder();
                    for (int i = 1; i <= 14; i++) row.append(result.getString(i)).append('|');
                    rows.add(row.toString());
                }
            }
            try (ResultSet result = statement.executeQuery("SELECT id, kitchen_id FROM child ORDER BY id")) {
                while (result.next()) rows.add("child " + result.getInt(1) + "->" + result.getLong(2));
            }
        }
        return rows;
    }

    @Test
    void dumpAndRestoreKeepEveryValueTriggerViewAndKey() throws Exception {
        seedSource();
        StringWriter sql = new StringWriter();
        MySqlDumper.Result result;
        try (Connection connection = open(urlFor(SOURCE))) {
            result = new MySqlDumper().dump(connection, sql);
        }
        assertEquals(List.of("child", "kitchen"), result.tables().stream().map(MySqlDumper.TableStat::name).toList());
        assertEquals(6, result.totalRows());
        assertEquals(1, result.triggers());
        assertEquals(1, result.views());
        assertFalse(sql.toString().contains("open_flag`) VALUES"), "cột sinh tự động không được ghi giá trị");

        try (Connection connection = open(urlFor(TARGET))) {
            MySqlRestorer.dropAll(connection);
            new MySqlRestorer().execute(connection, new StringReader(sql.toString()), null);
        }
        assertEquals(snapshot(SOURCE), snapshot(TARGET));

        try (Connection connection = open(urlFor(TARGET)); Statement statement = connection.createStatement()) {
            SQLException blocked = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("UPDATE kitchen SET name = 'x' WHERE id = 5"));
            assertTrue(blocked.getMessage().contains("chỉ ghi thêm"), "trigger được khôi phục");
            try (ResultSet view = statement.executeQuery("SELECT COUNT(*) FROM v_kitchen")) {
                view.next();
                assertEquals(2, view.getInt(1));
            }
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO child (kitchen_id) VALUES (987654)"), "khóa ngoại được khôi phục");
            statement.executeUpdate("INSERT INTO kitchen (name) VALUES ('mới')");
            try (ResultSet id = statement.executeQuery("SELECT MAX(id) FROM kitchen")) {
                id.next();
                assertEquals(100, id.getLong(1), "AUTO_INCREMENT giữ nguyên");
            }
        }
    }

    private BackupService service(String database, MySqlDumper dumper, Path posts, MaintenanceMode maintenance) {
        BackupSettings settings = BackupSettings.forTests(temp.resolve("backups"))
                .withVerifyDatabase(urlFor(TARGET), System.getProperty("studyconnect.test.mysql.rbac.user", "root"),
                        System.getProperty("studyconnect.test.mysql.rbac.password", ""));
        return new BackupService(settings, () -> open(urlFor(database)),
                List.of(new BackupService.StorageRoot("posts", posts)), null, null, dumper, maintenance,
                Clock.systemDefaultZone());
    }

    @Test
    void verifiesThenRestoresAndRollsBackOnFailure() throws Exception {
        seedSource();
        Path posts = Files.createDirectories(temp.resolve("uploads/posts"));
        Files.writeString(posts.resolve("giu-lai.pdf"), "tệp lúc sao lưu");
        MaintenanceMode maintenance = MaintenanceMode.inMemory();
        BackupService service = service(SOURCE, new MySqlDumper(), posts, maintenance);

        BackupRecord backup = service.create(BackupService.Kind.MANUAL, "admin");
        BackupService.CheckResult tested = service.testRestore(backup.name());
        assertTrue(tested.ok(), tested.detail());
        assertEquals(BackupRecord.VERIFIED, service.list().get(0).verifyStatus());
        assertEquals(0, tableCount(TARGET), "dữ liệu khôi phục thử được xóa sau khi kiểm tra");
        List<String> atBackup = snapshot(SOURCE);

        // Dữ liệu thay đổi sau khi sao lưu.
        try (Connection connection = open(urlFor(SOURCE)); Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO kitchen (name) VALUES ('thêm sau sao lưu')");
            statement.executeUpdate("DELETE FROM child WHERE kitchen_id = 0");
        }
        Files.writeString(posts.resolve("moi-sau-sao-luu.pdf"), "tệp mới");
        Files.delete(posts.resolve("giu-lai.pdf"));
        List<String> beforeRestore = snapshot(SOURCE);

        BackupService.RestorePlan plan = service.plan(backup.name());
        assertEquals(SOURCE, plan.currentDatabase());
        assertEquals(2L, plan.currentRows().get("child"), "3 dòng con, đã xóa 1");

        BackupService.RestoreResult restored = service.restore(backup.name(), "admin", () -> null);
        assertEquals(atBackup, snapshot(SOURCE));
        assertTrue(Files.isRegularFile(posts.resolve("giu-lai.pdf")));
        assertFalse(Files.exists(posts.resolve("moi-sau-sao-luu.pdf")));
        assertEquals(1, restored.movedDirectories().size());
        assertTrue(Files.isRegularFile(Path.of(restored.movedDirectories().get(0)).resolve("moi-sau-sao-luu.pdf")),
                "thư mục cũ được giữ lại, không xóa");
        assertTrue(maintenance.enabled(), "giữ bảo trì để quản trị viên kiểm tra trước khi mở lại");
        assertTrue(service.list().stream().anyMatch(r -> r.name().equals(restored.preRestoreBackup())
                && "PRE_RESTORE".equals(r.kind())));
        assertEquals("SUCCESS", service.history(1).get(0).result());

        // Bản sao lưu có câu lệnh lỗi: khôi phục thất bại thì database tự quay về bản "trước khôi phục".
        MySqlDumper broken = new MySqlDumper() {
            @Override
            public Result dump(Connection connection, Writer out) throws SQLException, IOException {
                Result result = super.dump(connection, out);
                out.write("INSERT INTO `bang_khong_ton_tai` (`a`) VALUES (1);\n");
                return result;
            }
        };
        BackupRecord bad = service(SOURCE, broken, posts, maintenance).create(BackupService.Kind.MANUAL, "admin");
        try (Connection connection = open(urlFor(SOURCE)); Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO kitchen (name) VALUES ('trước lần khôi phục lỗi')");
        }
        List<String> beforeFailedRestore = snapshot(SOURCE);
        BackupException failed = assertThrows(BackupException.class,
                () -> service.restore(bad.name(), "admin", () -> null));
        assertTrue(failed.getMessage().contains("trả về trạng thái trước khôi phục"), failed.getMessage());
        assertEquals(beforeFailedRestore, snapshot(SOURCE));
        assertTrue(Files.isRegularFile(posts.resolve("giu-lai.pdf")), "tệp không bị đụng tới khi database lỗi");
        assertEquals("FAILED", service.history(1).get(0).result());
        assertFalse(beforeRestore.equals(atBackup));
    }

    @Test
    void backsUpRealStudyConnectSchemaAndRestoresItElsewhere() throws Exception {
        Path posts = Files.createDirectories(temp.resolve("uploads/posts"));
        BackupService service = service("studyconnect",
                new MySqlDumper(BackupService.defaultReferenceQueries("avatar:")), posts, MaintenanceMode.inMemory());
        BackupRecord record = service.create(BackupService.Kind.MANUAL, "admin");
        assertTrue(record.tables() >= 50, "schema đầy đủ V2–V15: " + record.tables() + " bảng");
        assertTrue(record.schemaVersion() != null && record.schemaVersion() >= 15);
        BackupService.CheckResult tested = service.testRestore(record.name());
        assertTrue(tested.ok(), tested.detail());

        // Công cụ dòng lệnh khôi phục thử cùng bản đó vào database riêng (không cần database đang chạy).
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int exit = BackupTool.run(new String[]{"restore-test", temp.resolve("backups").resolve(record.name()).toString(),
                        urlFor(TARGET), System.getProperty("studyconnect.test.mysql.rbac.user", "root")},
                new java.io.PrintStream(out, true, java.nio.charset.StandardCharsets.UTF_8), System.err,
                System.getProperty("studyconnect.test.mysql.rbac.password", ""));
        assertEquals(0, exit, out.toString(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(0, tableCount(TARGET));
    }

    private static int tableCount(String database) throws SQLException {
        try (Connection connection = open(urlFor(database)); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()")) {
            result.next();
            return result.getInt(1);
        }
    }
}
