package com.studyconnect.server.backup;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupServiceTest {
    @TempDir
    Path temp;

    private Path backups;
    private Path posts;
    private Path library;
    private Path config;
    private FakeDumper dumper;
    private MutableClock clock;
    private final List<String> failures = new ArrayList<>();

    /** Thay MySQL: ghi một đoạn SQL cố định và báo số dòng giả lập. */
    static final class FakeDumper extends MySqlDumper {
        String sql = "SET time_zone = '+00:00';\nINSERT INTO `t` (`a`) VALUES (1);\n";
        Map<String, List<String>> references = Map.of();
        SQLException failure;
        CountDownLatch entered;
        CountDownLatch release;

        @Override
        public long estimateBytes(Connection connection) {
            return 0;
        }

        @Override
        public Result dump(Connection connection, Writer out) throws SQLException, IOException {
            if (entered != null) {
                entered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            if (failure != null) throw failure;
            out.write(sql);
            return new Result("studyconnect", 15, List.of(new TableStat("t", 1), new TableStat("users", 2)), 2, 0, 0,
                    references);
        }
    }

    static final class MutableClock extends Clock {
        Instant now;
        private final ZoneId zone;

        MutableClock(Instant now, ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @BeforeEach
    void setUp() throws IOException {
        backups = temp.resolve("backups");
        posts = Files.createDirectories(temp.resolve("uploads/posts"));
        library = Files.createDirectories(temp.resolve("uploads/library"));
        Files.writeString(posts.resolve("a1.pdf"), "nội dung pdf");
        Files.createDirectories(library.resolve("2026"));
        Files.writeString(library.resolve("2026/tài-liệu.docx"), "docx");
        config = temp.resolve("server.properties");
        Files.writeString(config, """
                # cấu hình
                server.tcp.port=2006
                db.password=MatKhauThat123
                ai.internal.secret : bimat-noi-bo
                backup.dir=server-data/backups
                """);
        dumper = new FakeDumper();
        clock = new MutableClock(Instant.parse("2026-12-20T03:00:00Z"), ZoneOffset.UTC);
    }

    private BackupService service(BackupSettings settings, RemoteExports remote, MaintenanceMode maintenance) {
        BackupService service = new BackupService(settings, () -> null,
                List.of(new BackupService.StorageRoot("posts", posts), new BackupService.StorageRoot("library", library)),
                config, remote, dumper, maintenance, clock);
        service.setListener(new BackupService.Listener() {
            @Override
            public void backupFailed(BackupService.Kind kind, String error) {
                failures.add(kind + ": " + error);
            }
        });
        return service;
    }

    private BackupService service() {
        return service(BackupSettings.forTests(backups), null, MaintenanceMode.inMemory());
    }

    @Test
    void createWritesVerifiableArchiveWithoutSecrets() throws Exception {
        BackupService service = service();
        BackupRecord record = service.create(BackupService.Kind.MANUAL, "admin");

        assertEquals(BackupRecord.COMPLETED, record.status());
        assertEquals(BackupRecord.UNVERIFIED, record.verifyStatus(), "chưa khôi phục thử thì chưa coi là hoàn thành");
        assertEquals(2, record.files());
        assertEquals(3, record.rows());
        Path archive = backups.resolve(record.name());
        assertTrue(record.name().matches("studyconnect-backup-20261220-030000-manual\\.zip"), record.name());
        assertEquals(BackupService.sha256Of(archive), record.sha256());
        assertEquals(record.sha256() + "  " + record.name() + "\n",
                Files.readString(backups.resolve(record.name() + ".sha256")));
        assertFalse(Files.exists(backups.resolve(record.name() + ".part")));

        try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
            assertNotNull(zip.getEntry("database/studyconnect.sql"));
            assertNotNull(zip.getEntry("files/posts/a1.pdf"));
            assertNotNull(zip.getEntry("files/library/2026/tài-liệu.docx"));
            String properties = read(zip, "config/server.properties");
            assertTrue(properties.contains("server.tcp.port=2006"));
            assertTrue(properties.contains("db.password=<"), properties);
            assertFalse(properties.contains("MatKhauThat123"));
            assertFalse(properties.contains("bimat-noi-bo"));
            String environment = read(zip, "config/environment.txt");
            assertTrue(environment.contains("STUDYCONNECT_DB_PASSWORD="));
            assertFalse(environment.contains("MatKhauThat123"));
            String manifest = read(zip, "manifest.json");
            assertTrue(manifest.contains("\"QDRANT\"") && manifest.contains("SKIPPED"));
        }

        BackupService.CheckResult check = service.verifyChecksums(record.name());
        assertTrue(check.ok(), check.detail());
        assertEquals(BackupRecord.CHECKSUM_OK, service.list().get(0).verifyStatus());
    }

    @Test
    void reportsFilesReferencedByDatabaseButMissingFromStorage() throws Exception {
        dumper.references = Map.of("posts", List.of("a1.pdf", "da-mat.pdf"));
        BackupRecord record = service().create(BackupService.Kind.MANUAL, "admin");
        assertEquals(1, record.missingFiles());
        try (ZipFile zip = new ZipFile(backups.resolve(record.name()).toFile(), StandardCharsets.UTF_8)) {
            assertTrue(read(zip, "manifest.json").contains("da-mat.pdf"));
        }
    }

    @Test
    void detectsCorruptedArchive() throws Exception {
        BackupService service = service();
        BackupRecord record = service.create(BackupService.Kind.MANUAL, "admin");
        Path archive = backups.resolve(record.name());
        byte[] bytes = Files.readAllBytes(archive);
        bytes[bytes.length / 3] ^= 0x5A;
        Files.write(archive, bytes);

        BackupService.CheckResult check = service.verifyChecksums(record.name());
        assertFalse(check.ok());
        assertEquals(BackupRecord.VERIFY_FAILED, service.list().get(0).verifyStatus());
        BackupException refused = assertThrows(BackupException.class,
                () -> service.restore(record.name(), "admin", () -> null));
        assertTrue(refused.getMessage().startsWith("Không khôi phục"), refused.getMessage());
        assertFalse(service.maintenance().enabled(), "dữ liệu chưa bị đụng tới thì không để Server ở chế độ bảo trì");
        assertEquals(1, service.list().size(), "không tạo bản 'trước khôi phục' khi bản nguồn hỏng");
    }

    @Test
    void failedBackupLeavesNoArchiveAndIsReported() throws Exception {
        dumper.failure = new SQLException("Communications link failure");
        BackupService service = service();
        BackupException exception = assertThrows(BackupException.class,
                () -> service.create(BackupService.Kind.SCHEDULED, "Lịch tự động"));
        assertTrue(exception.getMessage().contains("Communications link failure"));
        try (var files = Files.list(backups)) {
            assertTrue(files.noneMatch(path -> path.toString().endsWith(".zip") || path.toString().endsWith(".part")));
        }
        BackupRecord failed = service.list().get(0);
        assertEquals(BackupRecord.FAILED, failed.status());
        assertEquals(List.of("SCHEDULED: Communications link failure"), failures);
        assertNull(service.summary().lastGood());
        assertNotNull(service.summary().lastFailure());
    }

    @Test
    void optionalAiComponentsDoNotBreakBackup() throws Exception {
        RemoteExports remote = new RemoteExports() {
            @Override
            public String qdrantSnapshot(BackupSettings settings, OutputStream out) throws IOException {
                out.write(new byte[]{1, 2, 3});
                return "snapshot thử";
            }

            @Override
            public String n8nWorkflows(BackupSettings settings, OutputStream out) throws IOException {
                out.write("[{\"id\":".getBytes(StandardCharsets.UTF_8));
                throw new IOException("Không đọc workflow n8n được (HTTP 401)");
            }
        };
        BackupSettings settings = BackupSettings.forTests(backups)
                .withRemote("http://ai:6333", "studyconnect_documents", "http://ai:5678", "khoa-api");
        BackupService service = service(settings, remote, MaintenanceMode.inMemory());
        BackupRecord record = service.create(BackupService.Kind.MANUAL, "admin");

        assertEquals(BackupRecord.PARTIAL, record.status());
        assertTrue(record.components().stream().anyMatch(c -> c.name().equals("QDRANT") && c.status().equals("OK")));
        assertTrue(record.components().stream().anyMatch(c -> c.name().equals("N8N") && c.failed()
                && c.detail().contains("401")));
        assertTrue(service.verifyChecksums(record.name()).ok(), "mục n8n dở dang không làm hỏng bản sao lưu");
        try (ZipFile zip = new ZipFile(backups.resolve(record.name()).toFile(), StandardCharsets.UTF_8)) {
            assertNotNull(zip.getEntry("qdrant/studyconnect_documents.snapshot"));
            assertFalse(read(zip, "manifest.json").contains("khoa-api"));
        }
    }

    @Test
    void retentionKeepsNewestAndRemovesOldBackups() throws Exception {
        BackupService service = service(BackupSettings.forTests(backups).withRetention(30, 2), null,
                MaintenanceMode.inMemory());
        List<String> names = new ArrayList<>();
        for (int day : new int[]{0, 10, 20, 40, 50}) {
            clock.now = Instant.parse("2026-10-01T02:00:00Z").plus(Duration.ofDays(day));
            names.add(service.create(BackupService.Kind.SCHEDULED, "Lịch tự động").name());
        }
        dumper.failure = new SQLException("hỏng");
        clock.now = Instant.parse("2026-10-01T02:00:00Z").plus(Duration.ofDays(5));
        assertThrows(BackupException.class, () -> service.create(BackupService.Kind.SCHEDULED, "Lịch tự động"));

        clock.now = Instant.parse("2026-10-01T02:00:00Z").plus(Duration.ofDays(50));
        List<String> deleted = service.applyRetention();

        assertTrue(deleted.containsAll(List.of(names.get(0), names.get(1), names.get(2))), deleted.toString());
        assertEquals(4, deleted.size(), "bản thất bại cũ cũng được dọn: " + deleted);
        List<String> remaining = service.list().stream().map(BackupRecord::name).toList();
        assertEquals(List.of(names.get(4), names.get(3)), remaining);
        assertFalse(Files.exists(backups.resolve(names.get(0) + ".sha256")));
    }

    @Test
    void listsCopiedArchivesAndMissingOnes() throws Exception {
        BackupService service = service();
        BackupRecord first = service.create(BackupService.Kind.MANUAL, "admin");
        clock.now = clock.now.plusSeconds(60);
        BackupRecord second = service.create(BackupService.Kind.MANUAL, "admin");
        Files.copy(backups.resolve(first.name()), backups.resolve("studyconnect-backup-20261101-020000-manual.zip"));
        Files.delete(backups.resolve(second.name()));

        List<BackupRecord> all = service.list();
        assertEquals(3, all.size());
        assertEquals(BackupRecord.MISSING, all.stream().filter(r -> r.name().equals(second.name())).findFirst()
                .orElseThrow().status());
        BackupRecord copied = all.stream().filter(r -> r.name().startsWith("studyconnect-backup-20261101"))
                .findFirst().orElseThrow();
        assertEquals(BackupRecord.COMPLETED, copied.status());
        assertEquals(BackupRecord.UNVERIFIED, copied.verifyStatus());
        assertTrue(service.verifyChecksums(copied.name()).ok());
    }

    @Test
    void refusesUnsafePathsAndNames() {
        assertThrows(IOException.class, () -> BackupService.safeResolve(temp, "../ngoai.txt"));
        assertThrows(IOException.class, () -> BackupService.safeResolve(temp, "a/../../ngoai.txt"));
        assertThrows(IOException.class, () -> BackupService.safeResolve(temp, "C:/Windows/x"));
        assertThrows(IOException.class, () -> BackupService.safeResolve(temp, "/etc/passwd"));
        assertThrows(IOException.class, () -> BackupService.safeResolve(temp, "a\\..\\b"));
        assertTrue(assertDoesNotThrowPath(() -> BackupService.safeResolve(temp, "a/b.txt")).startsWith(temp));
        BackupService service = service();
        assertThrows(BackupException.class, () -> service.verifyChecksums("../../etc/passwd"));
    }

    private static Path assertDoesNotThrowPath(ThrowingPath supplier) {
        try {
            return supplier.get();
        } catch (IOException exception) {
            throw new AssertionError(exception);
        }
    }

    @FunctionalInterface
    private interface ThrowingPath {
        Path get() throws IOException;
    }

    @Test
    void restoreRequiresStoppedServerAndRecordsHistory() throws Exception {
        BackupService service = service();
        BackupRecord record = service.create(BackupService.Kind.MANUAL, "admin");
        BackupException blocked = assertThrows(BackupException.class,
                () -> service.restore(record.name(), "admin", () -> "Hãy dừng TCP Server trước khi khôi phục"));
        assertEquals("Hãy dừng TCP Server trước khi khôi phục", blocked.getMessage());
        assertFalse(service.maintenance().enabled());
        assertEquals("FAILED", service.history(5).get(0).result());
        assertEquals(1, service.list().size());
    }

    @Test
    void allowsOnlyOneOperationAtATime() throws Exception {
        dumper.entered = new CountDownLatch(1);
        dumper.release = new CountDownLatch(1);
        BackupService service = service();
        Thread worker = new Thread(() -> {
            try {
                service.create(BackupService.Kind.MANUAL, "admin");
            } catch (BackupException ignored) {
                // không xảy ra
            }
        });
        worker.start();
        assertTrue(dumper.entered.await(5, TimeUnit.SECONDS));
        BackupException busy = assertThrows(BackupException.class,
                () -> service.create(BackupService.Kind.MANUAL, "admin2"));
        assertTrue(busy.getMessage().startsWith("Đang có thao tác khác"), busy.getMessage());
        dumper.release.countDown();
        worker.join(5000);
        assertEquals(1, service.list().size());
    }

    @Test
    void scratchDatabaseGuardRejectsProductionNames() {
        assertThrows(BackupException.class, () -> BackupService.requireScratchDatabase("studyconnect", "studyconnect"));
        assertThrows(BackupException.class, () -> BackupService.requireScratchDatabase("StudyConnect", "studyconnect"));
        assertThrows(BackupException.class, () -> BackupService.requireScratchDatabase("hoc_tap", "studyconnect"));
        assertThrows(BackupException.class, () -> BackupService.requireScratchDatabase(null, "studyconnect"));
        assertDoesNotThrow(() -> BackupService.requireScratchDatabase("studyconnect_restore_check", "studyconnect"));
        assertEquals("studyconnect_restore_check",
                BackupService.databaseNameOf("jdbc:mysql://10.0.0.5:3306/studyconnect_restore_check?useSSL=false"));
    }

    @Test
    void schedulerRunsOncePerDayAndCatchesUp() throws Exception {
        clock.now = Instant.parse("2026-12-20T01:59:00Z");
        BackupSettings settings = new BackupSettings(backups, true, java.time.LocalTime.of(2, 0), 30, 3, 0, null, "",
                "", "", "", "", Duration.ofSeconds(10), "", "", "");
        BackupService service = service(settings, null, MaintenanceMode.inMemory());
        BackupScheduler scheduler = new BackupScheduler(service, clock, message -> { }, null);
        assertFalse(scheduler.tick(), "chưa tới giờ");
        clock.now = Instant.parse("2026-12-20T09:30:00Z"); // Server tắt lúc 02:00, bật lại 09:30
        assertTrue(scheduler.tick(), "chạy bù");
        assertFalse(scheduler.tick(), "mỗi ngày một lần");
        BackupScheduler afterRestart = new BackupScheduler(service, clock, message -> { }, null);
        assertFalse(afterRestart.tick(), "khởi động lại cùng ngày không chạy lại");
        clock.now = Instant.parse("2026-12-21T02:00:30Z");
        assertTrue(afterRestart.tick());
        assertEquals(2, service.list().size());
        scheduler.close();
        afterRestart.close();
    }

    @Test
    void schedulerSkipsDuringMaintenance() throws Exception {
        clock.now = Instant.parse("2026-12-20T02:05:00Z");
        BackupSettings settings = new BackupSettings(backups, true, java.time.LocalTime.of(2, 0), 30, 3, 0, null, "",
                "", "", "", "", Duration.ofSeconds(10), "", "", "");
        MaintenanceMode maintenance = MaintenanceMode.inMemory();
        maintenance.enable("thử", "admin");
        BackupService service = service(settings, null, maintenance);
        try (BackupScheduler scheduler = new BackupScheduler(service, clock, message -> { }, null)) {
            assertFalse(scheduler.tick());
        }
        assertTrue(service.list().isEmpty());
    }

    @Test
    void maintenanceStateSurvivesRestart() throws Exception {
        Path file = temp.resolve("maintenance.json");
        MaintenanceMode mode = new MaintenanceMode(file);
        List<Boolean> seen = new ArrayList<>();
        mode.addListener(state -> seen.add(state.enabled()));
        mode.enable("đang khôi phục dữ liệu", "admin");
        MaintenanceMode reloaded = new MaintenanceMode(file);
        assertTrue(reloaded.enabled());
        assertTrue(reloaded.state().userMessage().contains("đang khôi phục dữ liệu"));
        mode.disable();
        assertFalse(new MaintenanceMode(file).enabled());
        assertEquals(List.of(true, false), seen);
        Files.writeString(file, "{hỏng", StandardOpenOption.CREATE);
        assertTrue(new MaintenanceMode(file).enabled(), "tệp hỏng: giữ bảo trì để quản trị viên kiểm tra");
    }

    @Test
    void redactsSecretKeysOnly() {
        String result = BackupService.redactProperties(List.of("# chú thích", "db.url=jdbc:mysql://db/sc",
                "db.password=abc", "  ai.internal.secret: xyz", "qdrant.api.key=k", "server.tls.keystore=ks.p12",
                "ui.token.timeout=5"));
        assertTrue(result.contains("db.url=jdbc:mysql://db/sc"));
        assertTrue(result.contains("server.tls.keystore=ks.p12"));
        assertFalse(result.contains("=abc"));
        assertFalse(result.contains("xyz"));
        assertFalse(result.contains("=k\n"));
        assertTrue(result.contains("ui.token.timeout=<đã che>"), "khóa có chữ token bị che (an toàn hơn để lộ)");
    }

    private static String read(ZipFile zip, String entry) throws IOException {
        try (InputStream input = zip.getInputStream(zip.getEntry(entry))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
