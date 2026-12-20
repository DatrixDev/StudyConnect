package com.studyconnect.server.backup;

import com.studyconnect.common.util.JsonUtils;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Sao lưu và khôi phục (spec §27–28).
 *
 * <ul>
 *   <li>Một bản sao lưu là một tệp zip gồm: database (snapshot nhất quán, {@link MySqlDumper}), các thư mục tệp tải
 *   lên, cấu hình đã che bí mật, và tùy cấu hình: snapshot Qdrant, workflow n8n. {@code manifest.json} ghi SHA-256
 *   từng mục; tệp {@code .sha256} cạnh zip ghi SHA-256 cả tệp.</li>
 *   <li>Zip được ghi vào tệp {@code .part} rồi mới đổi tên, nên bản dở dang không bao giờ trông như bản hoàn chỉnh.</li>
 *   <li>Mỗi lần chỉ một thao tác (sao lưu, kiểm tra, khôi phục).</li>
 *   <li>Khôi phục thật: kiểm checksum → bật bảo trì → tạo bản sao lưu "trước khôi phục" → nạp database → thay thư mục
 *   tệp (thư mục cũ được đổi tên, không xóa). Lỗi ở bất kỳ bước nào thì tự nạp lại bản "trước khôi phục".</li>
 * </ul>
 */
public final class BackupService {
    public static final String PREFIX = "studyconnect-backup-";
    static final String FILES_PREFIX = "files/";
    static final String CONFIG_ENTRY = "config/server.properties";
    static final String ENV_ENTRY = "config/environment.txt";
    static final String N8N_ENTRY = "n8n/workflows.json";
    private static final String HISTORY_FILE = "restore-history.jsonl";
    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern NAME = Pattern.compile(Pattern.quote(PREFIX) + "(\\d{8}-\\d{6})(?:-\\d+)?-([a-z-]+)\\.zip");
    private static final Pattern SECRET_KEY = Pattern.compile("(?i).*(password|passwd|secret|token|api[._-]?key|private[._-]?key|credential).*");
    /** Biến môi trường liên quan, chỉ ghi tên và đã đặt hay chưa (không ghi giá trị). */
    private static final List<String> ENVIRONMENT_NAMES = List.of("STUDYCONNECT_DB_PASSWORD",
            "STUDYCONNECT_AI_INTERNAL_SECRET", "NEXORA_CHAT_URL", "NEXORA_INGEST_URL", "NEXORA_SUMMARY_URL",
            "NEXORA_QUIZ_URL", "NEXORA_FLASHCARD_URL", "NEXORA_RECOMMEND_URL", "NEXORA_MODERATION_URL",
            "NEXORA_SECURITY_URL", "NEXORA_CHAT_MODEL", "NEXORA_QDRANT_URL", "NEXORA_QDRANT_API_KEY",
            "NEXORA_QDRANT_COLLECTION", "NEXORA_N8N_API_URL", "NEXORA_N8N_API_KEY", "NEXORA_OLLAMA_URL",
            "NEXORA_EXTRACTOR_URL", "NEXORA_N8N_HEALTH_URL", "STUDYCONNECT_TLS_KEYSTORE_PASSWORD",
            "STUDYCONNECT_BACKUP_VERIFY_DB_URL", "STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD");

    public enum Kind { MANUAL, SCHEDULED, PRE_RESTORE }

    @FunctionalInterface
    public interface ConnectionSource {
        Connection open() throws SQLException;
    }

    /** Nhận thông báo để ghi audit/sự kiện bảo mật và báo cho quản trị viên. */
    public interface Listener {
        default void progress(String message) {
        }

        default void backupFinished(BackupRecord record) {
        }

        default void backupFailed(Kind kind, String error) {
        }
    }

    /** Một thư mục lưu trữ cần sao lưu, ví dụ ("posts", server-data/uploads/posts). */
    public record StorageRoot(String component, Path directory) {
    }

    public record CheckResult(boolean ok, String detail, BackupManifest manifest) {
    }

    public record RestorePlan(BackupRecord backup, BackupManifest manifest, String currentDatabase,
                              Integer currentSchemaVersion, Map<String, Long> currentRows,
                              List<BackupManifest.Storage> currentStorage, List<String> warnings) {
    }

    public record RestoreResult(String backup, String preRestoreBackup, int tables, long rows, int files,
                                List<String> movedDirectories) {
    }

    public record HistoryEntry(String at, String backup, String by, String preRestoreBackup, String result,
                               String detail) {
    }

    private final BackupSettings settings;
    private final ConnectionSource database;
    private final List<StorageRoot> storage;
    private final Path configFile;
    private final RemoteExports remote;
    private final MySqlDumper dumper;
    private final MaintenanceMode maintenance;
    private final Clock clock;
    private final ReentrantLock busy = new ReentrantLock();
    private volatile Listener listener = new Listener() {
    };
    private volatile String currentOperation;

    public BackupService(BackupSettings settings, ConnectionSource database, List<StorageRoot> storage,
                         Path configFile, RemoteExports remote, MySqlDumper dumper, MaintenanceMode maintenance,
                         Clock clock) {
        this.settings = settings;
        this.database = database;
        this.storage = List.copyOf(storage);
        this.configFile = configFile;
        this.remote = remote == null ? RemoteExports.http() : remote;
        this.dumper = dumper == null ? new MySqlDumper() : dumper;
        this.maintenance = maintenance;
        this.clock = clock == null ? Clock.systemDefaultZone() : clock;
    }

    /** Truy vấn tìm tên tệp mà database tham chiếu, để phát hiện tệp thiếu trong kho khi sao lưu. */
    public static List<MySqlDumper.FileReferenceQuery> defaultReferenceQueries(String avatarPrefix) {
        return List.of(
                new MySqlDumper.FileReferenceQuery("posts",
                        "SELECT stored_name FROM post_attachments WHERE status <> 'DELETED'", null),
                new MySqlDumper.FileReferenceQuery("library",
                        "SELECT stored_name FROM documents WHERE status <> 'DELETED'", null),
                new MySqlDumper.FileReferenceQuery("avatars",
                        "SELECT avatar_url FROM users WHERE avatar_url IS NOT NULL", avatarPrefix));
    }

    public void setListener(Listener listener) {
        this.listener = listener == null ? new Listener() {
        } : listener;
    }

    public BackupSettings settings() {
        return settings;
    }

    public MaintenanceMode maintenance() {
        return maintenance;
    }

    /** Mô tả thao tác đang chạy (null khi rảnh). */
    public String currentOperation() {
        return currentOperation;
    }

    // ============================== Sao lưu ==============================

    public BackupRecord create(Kind kind, String requestedBy) throws BackupException {
        lock("Sao lưu " + BackupRecord.kindLabel(kind.name()).toLowerCase(Locale.ROOT));
        try {
            return createLocked(kind, requestedBy);
        } finally {
            unlock();
        }
    }

    private BackupRecord createLocked(Kind kind, String requestedBy) throws BackupException {
        long started = clock.millis();
        String createdAt = Instant.ofEpochMilli(started).toString();
        Path part = null;
        String name = null;
        try {
            Path directory = prepareDirectory(settings.directory());
            ensureFreeSpace(directory);
            name = uniqueName(directory, kind);
            part = directory.resolve(name + ".part");
            listener.progress("Đang sao lưu database...");

            List<BackupManifest.Entry> entries = new ArrayList<>();
            List<BackupManifest.Storage> storageInfo = new ArrayList<>();
            List<BackupManifest.Component> components = new ArrayList<>();
            List<BackupManifest.MissingFile> missing = new ArrayList<>();
            MySqlDumper.Result dump;
            MessageDigest whole = sha256();
            try (OutputStream file = Files.newOutputStream(part, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 DigestOutputStream digest = new DigestOutputStream(new BufferedOutputStream(file, 1 << 16), whole);
                 ZipOutputStream zip = new ZipOutputStream(digest, StandardCharsets.UTF_8)) {
                zip.setComment("StudyConnect backup " + name);

                // 1. Database (bắt buộc): lỗi ở đây làm cả bản sao lưu thất bại.
                EntryStream databaseEntry = beginEntry(zip, BackupManifest.DATABASE_ENTRY);
                Writer writer = new BufferedWriter(new OutputStreamWriter(databaseEntry, StandardCharsets.UTF_8), 1 << 16);
                try (Connection connection = database.open()) {
                    dump = dumper.dump(connection, writer);
                }
                writer.flush();
                entries.add(databaseEntry.finish());
                components.add(new BackupManifest.Component("DATABASE", "OK", dump.tables().size() + " bảng, "
                        + dump.totalRows() + " dòng" + (dump.schemaVersion() == null ? ""
                        : ", schema V" + dump.schemaVersion())));

                // 2. Tệp người dùng (bắt buộc): sao chép SAU snapshot database; tệp có tên duy nhất, chỉ ghi một lần.
                listener.progress("Đang sao lưu tệp tải lên...");
                boolean fileFailures = false;
                Map<String, Set<String>> namesByComponent = new LinkedHashMap<>();
                for (StorageRoot root : storage) {
                    BackupManifest.Storage info = copyStorage(zip, root, entries, namesByComponent);
                    storageInfo.add(info);
                    fileFailures |= info.skipped().stream().anyMatch(item -> !item.endsWith("(liên kết tượng trưng)"));
                }
                components.add(new BackupManifest.Component("FILES", fileFailures ? "FAILED" : "OK",
                        storageInfo.stream().mapToInt(BackupManifest.Storage::files).sum() + " tệp"
                                + (fileFailures ? ", có tệp không đọc được (xem manifest)" : "")));
                dump.fileReferences().forEach((component, referenced) -> {
                    Set<String> present = namesByComponent.getOrDefault(component, Set.of());
                    for (String reference : new java.util.TreeSet<>(referenced)) {
                        if (!present.contains(reference)) missing.add(new BackupManifest.MissingFile(component, reference));
                    }
                });

                // 3. Cấu hình (đã che bí mật) và danh sách biến môi trường đã đặt (không có giá trị).
                writeConfig(zip, entries);
                components.add(new BackupManifest.Component("CONFIG", "OK",
                        "Đã che mật khẩu/khóa; bí mật cần sao lưu riêng"));

                // 4. Thành phần ở máy AI (không bắt buộc).
                components.add(remoteComponent(zip, entries, "QDRANT", settings.qdrantConfigured(),
                        "qdrant/" + safeName(settings.qdrantCollection()) + ".snapshot",
                        "Chưa cấu hình NEXORA_QDRANT_URL và NEXORA_QDRANT_COLLECTION",
                        out -> remote.qdrantSnapshot(settings, out)));
                components.add(remoteComponent(zip, entries, "N8N", settings.n8nConfigured(), N8N_ENTRY,
                        "Chưa cấu hình NEXORA_N8N_API_URL và NEXORA_N8N_API_KEY",
                        out -> remote.n8nWorkflows(settings, out)));

                // 5. Manifest (cuối cùng, khi đã biết đủ checksum).
                List<BackupManifest.Table> tables = dump.tables().stream()
                        .map(table -> new BackupManifest.Table(table.name(), table.rows())).toList();
                BackupManifest manifest = new BackupManifest(BackupManifest.FORMAT, createdAt, kind.name(),
                        requestedBy, new BackupManifest.Database(dump.database(), dump.schemaVersion(), tables,
                        dump.triggers(), dump.views(), BackupManifest.DATABASE_ENTRY), entries, storageInfo,
                        components, missing);
                zip.putNextEntry(new ZipEntry(BackupManifest.NAME));
                zip.write(JsonUtils.toJson(manifest).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            String sha = HexFormat.of().formatHex(whole.digest());
            Path archive = directory.resolve(name);
            Files.move(part, archive, StandardCopyOption.ATOMIC_MOVE);
            part = null;
            Files.writeString(directory.resolve(name + ".sha256"), sha + "  " + name + "\n", StandardCharsets.UTF_8);
            boolean partial = components.stream().anyMatch(BackupManifest.Component::failed);
            int fileCount = storageInfo.stream().mapToInt(BackupManifest.Storage::files).sum();
            long fileBytes = storageInfo.stream().mapToLong(BackupManifest.Storage::bytes).sum();
            BackupRecord record = new BackupRecord(name, kind.name(),
                    partial ? BackupRecord.PARTIAL : BackupRecord.COMPLETED, createdAt, clock.instant().toString(),
                    Files.size(archive), sha, requestedBy, dump.schemaVersion(), dump.tables().size(), dump.totalRows(),
                    fileCount, fileBytes, missing.size(), List.copyOf(components), BackupRecord.UNVERIFIED, null, null,
                    null, null, clock.millis() - started);
            saveRecord(record);
            listener.backupFinished(record);
            return record;
        } catch (IOException | SQLException | RuntimeException exception) {
            String message = describe(exception);
            if (part != null) {
                try {
                    Files.deleteIfExists(part);
                } catch (IOException ignored) {
                    // Tệp .part còn sót không bao giờ được liệt kê như bản sao lưu.
                }
            }
            if (name != null) {
                try {
                    saveRecord(new BackupRecord(name, kind.name(), BackupRecord.FAILED, createdAt,
                            clock.instant().toString(), 0, null, requestedBy, null, 0, 0, 0, 0, 0, List.of(), null,
                            null, null, null, message, clock.millis() - started));
                } catch (IOException ignored) {
                    // Không ghi được trạng thái thất bại: vẫn báo lỗi gốc.
                }
            }
            listener.backupFailed(kind, message);
            throw new BackupException("Sao lưu thất bại: " + message, exception);
        }
    }

    @FunctionalInterface
    private interface RemoteWriter {
        String write(OutputStream out) throws IOException, InterruptedException;
    }

    private BackupManifest.Component remoteComponent(ZipOutputStream zip, List<BackupManifest.Entry> entries,
                                                     String component, boolean configured, String entryName,
                                                     String notConfigured, RemoteWriter writer) throws IOException {
        if (!configured) return new BackupManifest.Component(component, "SKIPPED", notConfigured);
        listener.progress("Đang sao lưu " + component + "...");
        EntryStream entry = beginEntry(zip, entryName);
        try {
            String detail = writer.write(entry);
            entries.add(entry.finish());
            return new BackupManifest.Component(component, "OK", detail);
        } catch (IOException | RuntimeException exception) {
            // Đóng mục zip dở dang; mục này không có trong manifest nên bị coi là thừa và không được khôi phục.
            zip.closeEntry();
            return new BackupManifest.Component(component, "FAILED", describe(exception));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            zip.closeEntry();
            return new BackupManifest.Component(component, "FAILED", "Bị hủy");
        }
    }

    private BackupManifest.Storage copyStorage(ZipOutputStream zip, StorageRoot root,
                                               List<BackupManifest.Entry> entries,
                                               Map<String, Set<String>> namesByComponent) throws IOException {
        Path directory = root.directory().toAbsolutePath().normalize();
        Set<String> names = namesByComponent.computeIfAbsent(root.component(), key -> new HashSet<>());
        List<String> skipped = new ArrayList<>();
        int[] files = {0};
        long[] bytes = {0};
        if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            List<Path> paths = new ArrayList<>();
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (attributes.isSymbolicLink()) {
                        skipped.add(relative(directory, file) + " (liên kết tượng trưng)");
                    } else if (attributes.isRegularFile()) {
                        paths.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exception) {
                    skipped.add(relative(directory, file) + " (không đọc được: " + describe(exception) + ")");
                    return FileVisitResult.CONTINUE;
                }
            });
            Collections.sort(paths);
            for (Path file : paths) {
                String relativePath = relative(directory, file);
                EntryStream entry = beginEntry(zip, FILES_PREFIX + root.component() + "/" + relativePath);
                try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                    input.transferTo(entry);
                } catch (IOException exception) {
                    zip.closeEntry();
                    skipped.add(relativePath + " (không đọc được: " + describe(exception) + ")");
                    continue;
                }
                BackupManifest.Entry finished = entry.finish();
                entries.add(finished);
                names.add(file.getFileName().toString());
                files[0]++;
                bytes[0] += finished.bytes();
            }
        }
        return new BackupManifest.Storage(root.component(), root.directory().toString(), files[0], bytes[0],
                List.copyOf(skipped));
    }

    private void writeConfig(ZipOutputStream zip, List<BackupManifest.Entry> entries) throws IOException {
        if (configFile != null && Files.isRegularFile(configFile)) {
            EntryStream entry = beginEntry(zip, CONFIG_ENTRY);
            // server.properties do java.util.Properties ghi là ASCII (ký tự khác dùng \\uXXXX) nên đọc ISO-8859-1 không mất gì.
            entry.write(redactProperties(Files.readAllLines(configFile, StandardCharsets.ISO_8859_1))
                    .getBytes(StandardCharsets.UTF_8));
            entries.add(entry.finish());
        }
        StringBuilder environment = new StringBuilder("# Biến môi trường của Server lúc sao lưu: chỉ ghi tên và đã đặt"
                + " hay chưa, KHÔNG ghi giá trị.\n# Giá trị bí mật phải được lưu riêng (trình quản lý mật khẩu).\n");
        for (String variable : ENVIRONMENT_NAMES) {
            String value = System.getenv(variable);
            environment.append(variable).append('=').append(value == null || value.isBlank() ? "<chưa đặt>" : "<đã đặt>")
                    .append('\n');
        }
        EntryStream entry = beginEntry(zip, ENV_ENTRY);
        entry.write(environment.toString().getBytes(StandardCharsets.UTF_8));
        entries.add(entry.finish());
    }

    /** Che giá trị các khóa giống bí mật trong tệp .properties; giữ nguyên chú thích và khóa khác. */
    static String redactProperties(List<String> lines) {
        StringBuilder result = new StringBuilder("# Bản sao server.properties lúc sao lưu. Giá trị bí mật đã bị che,"
                + " cần khôi phục từ nơi lưu bí mật riêng.\n");
        for (String line : lines) {
            String trimmed = line.stripLeading();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                result.append(line).append('\n');
                continue;
            }
            int separator = -1;
            for (int i = 0; i < line.length(); i++) {
                char ch = line.charAt(i);
                if ((ch == '=' || ch == ':') && (i == 0 || line.charAt(i - 1) != '\\')) {
                    separator = i;
                    break;
                }
            }
            String key = (separator < 0 ? line : line.substring(0, separator)).trim();
            if (SECRET_KEY.matcher(key).matches()) {
                result.append(key).append("=<đã che>\n");
            } else {
                result.append(line).append('\n');
            }
        }
        return result.toString();
    }

    // ============================== Danh sách, kiểm tra ==============================

    /** Mọi bản sao lưu (kể cả thất bại), mới nhất trước. Tệp zip chép tay vào thư mục cũng được liệt kê. */
    public List<BackupRecord> list() throws IOException {
        Path directory = settings.directory();
        if (!Files.isDirectory(directory)) return List.of();
        Map<String, BackupRecord> records = new LinkedHashMap<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, PREFIX + "*.zip.json")) {
            for (Path file : stream) {
                try {
                    BackupRecord record = JsonUtils.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                            BackupRecord.class);
                    if (record == null || record.name() == null) continue;
                    if (record.usable() && !Files.isRegularFile(directory.resolve(record.name()))) {
                        record = record.withStatus(BackupRecord.MISSING);
                    }
                    records.put(record.name(), record);
                } catch (IOException | RuntimeException ignored) {
                    // Tệp trạng thái hỏng: bỏ qua, zip (nếu có) vẫn được liệt kê bên dưới.
                }
            }
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, PREFIX + "*.zip")) {
            for (Path file : stream) {
                String name = file.getFileName().toString();
                if (records.containsKey(name) || !NAME.matcher(name).matches()) continue;
                records.put(name, untracked(file));
            }
        }
        List<BackupRecord> sorted = new ArrayList<>(records.values());
        sorted.sort(Comparator.comparing((BackupRecord record) -> record.createdAt() == null ? ""
                : record.createdAt()).reversed());
        return sorted;
    }

    /** Bản sao lưu gần nhất (đã tạo được) và lần thất bại gần nhất sau nó, cho Security Center/dashboard. */
    public Summary summary() {
        try {
            List<BackupRecord> all = list();
            BackupRecord lastGood = all.stream().filter(BackupRecord::usable).findFirst().orElse(null);
            BackupRecord lastVerified = all.stream().filter(record -> record.usable() && record.verified())
                    .findFirst().orElse(null);
            BackupRecord lastFailure = all.stream().filter(record -> BackupRecord.FAILED.equals(record.status()))
                    .findFirst().orElse(null);
            if (lastFailure != null && lastGood != null && lastFailure.createdAt().compareTo(lastGood.createdAt()) < 0) {
                lastFailure = null;
            }
            return new Summary(lastGood, lastVerified, lastFailure, all.size(), null);
        } catch (IOException exception) {
            return new Summary(null, null, null, 0, describe(exception));
        }
    }

    public record Summary(BackupRecord lastGood, BackupRecord lastVerified, BackupRecord lastFailure, int total,
                          String error) {
    }

    /** Kiểm tra SHA-256 cả tệp và từng mục so với manifest. Không đổi dữ liệu nào ngoài trạng thái kiểm tra. */
    public CheckResult verifyChecksums(String name) throws BackupException {
        lock("Kiểm tra checksum " + name);
        try {
            CheckResult result = checkArchive(name);
            updateVerification(name, result.ok()
                    ? null : BackupRecord.VERIFY_FAILED, result.detail());
            return result;
        } finally {
            unlock();
        }
    }

    private CheckResult checkArchive(String name) throws BackupException {
        Path archive = archivePath(name);
        if (!Files.isRegularFile(archive)) return new CheckResult(false, "Không tìm thấy tệp " + name, null);
        try {
            String actual = sha256Of(archive);
            String expected = expectedSha(name);
            if (expected != null && !expected.equalsIgnoreCase(actual)) {
                return new CheckResult(false, "SHA-256 của tệp không khớp (" + shortHash(actual) + " ≠ "
                        + shortHash(expected) + "): tệp đã bị thay đổi hoặc hỏng", null);
            }
            try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
                BackupManifest manifest = readManifest(zip);
                Set<String> listed = new HashSet<>();
                for (BackupManifest.Entry entry : manifest.entries()) {
                    requireSafeEntryName(entry.path());
                    listed.add(entry.path());
                    ZipEntry zipEntry = zip.getEntry(entry.path());
                    if (zipEntry == null) return new CheckResult(false, "Thiếu mục " + entry.path(), manifest);
                    MessageDigest digest = sha256();
                    long size;
                    try (InputStream input = new DigestInputStream(zip.getInputStream(zipEntry), digest)) {
                        size = input.transferTo(OutputStream.nullOutputStream());
                    }
                    String hash = HexFormat.of().formatHex(digest.digest());
                    if (size != entry.bytes() || !hash.equalsIgnoreCase(entry.sha256())) {
                        return new CheckResult(false, "Mục " + entry.path() + " không khớp checksum", manifest);
                    }
                }
                int extra = 0;
                var enumeration = zip.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry zipEntry = enumeration.nextElement();
                    if (zipEntry.isDirectory() || BackupManifest.NAME.equals(zipEntry.getName())) continue;
                    requireSafeEntryName(zipEntry.getName());
                    if (!listed.contains(zipEntry.getName())) extra++;
                }
                if (manifest.entry(BackupManifest.DATABASE_ENTRY) == null) {
                    return new CheckResult(false, "Bản sao lưu không có database", manifest);
                }
                return new CheckResult(true, "Checksum đúng: " + manifest.entries().size() + " mục, "
                        + humanBytes(Files.size(archive)) + (extra == 0 ? "" : ", " + extra
                        + " mục dở dang không dùng tới"), manifest);
            }
        } catch (IOException | RuntimeException exception) {
            return new CheckResult(false, "Không đọc được bản sao lưu: " + describe(exception), null);
        }
    }

    // ============================== Khôi phục thử ==============================

    /**
     * Khôi phục thử database vào database RIÊNG (cấu hình {@code backup.verify.db.url}), đếm lại từng bảng và so với
     * manifest, rồi xóa dữ liệu thử. Thành công thì bản sao lưu được đánh dấu "đã khôi phục thử".
     */
    public CheckResult testRestore(String name) throws BackupException {
        if (!settings.verifyConfigured()) {
            throw new BackupException("Chưa cấu hình database riêng để khôi phục thử (backup.verify.db.url)", null);
        }
        lock("Khôi phục thử " + name);
        try {
            CheckResult checksum = checkArchive(name);
            if (!checksum.ok()) {
                updateVerification(name, BackupRecord.VERIFY_FAILED, checksum.detail());
                return checksum;
            }
            // Công cụ dòng lệnh không có database đang chạy: so với tên database ghi trong bản sao lưu.
            String production = database == null ? checksum.manifest().database().name() : currentDatabaseName();
            String target = databaseNameOf(settings.verifyDbUrl());
            requireScratchDatabase(target, production);
            listener.progress("Đang khôi phục thử vào database " + target + "...");
            BackupManifest manifest = checksum.manifest();
            String detail;
            boolean ok;
            try (Connection connection = openVerifyConnection()) {
                String connected = scalarString(connection, "SELECT DATABASE()");
                requireScratchDatabase(connected, production);
                MySqlRestorer.dropAll(connection);
                long statements;
                try (ZipFile zip = new ZipFile(archivePath(name).toFile(), StandardCharsets.UTF_8);
                     BufferedReader reader = databaseReader(zip, manifest)) {
                    statements = new MySqlRestorer().execute(connection, reader, null);
                }
                Map<String, Long> counts = MySqlRestorer.rowCounts(connection);
                List<String> mismatches = compareCounts(manifest.database().tables(), counts);
                MySqlRestorer.dropAll(connection); // không để lại bản sao dữ liệu cá nhân trong database thử
                ok = mismatches.isEmpty();
                detail = ok ? "Khôi phục thử vào `" + connected + "` thành công: " + counts.size() + " bảng, "
                        + manifest.database().totalRows() + " dòng khớp, " + statements + " câu lệnh, "
                        + manifest.entries().size() + " mục đúng checksum. Dữ liệu thử đã được xóa."
                        : "Khôi phục thử không khớp: " + String.join("; ", mismatches.subList(0,
                        Math.min(5, mismatches.size()))) + (mismatches.size() > 5 ? "; ..." : "");
            } catch (SQLException | IOException exception) {
                ok = false;
                detail = "Khôi phục thử thất bại: " + describe(exception);
            }
            updateVerification(name, ok ? BackupRecord.VERIFIED : BackupRecord.VERIFY_FAILED, detail);
            return new CheckResult(ok, detail, manifest);
        } finally {
            unlock();
        }
    }

    // ============================== Khôi phục thật ==============================

    /** Phạm vi dữ liệu sẽ bị thay đổi nếu khôi phục bản này (hiện cho quản trị viên trước khi xác nhận). */
    public RestorePlan plan(String name) throws BackupException {
        lock("Đọc kế hoạch khôi phục " + name);
        try {
            BackupRecord record = find(name);
            CheckResult checksum = checkArchive(name);
            if (!checksum.ok()) throw new BackupException(checksum.detail(), null);
            BackupManifest manifest = checksum.manifest();
            List<String> warnings = new ArrayList<>();
            String currentName;
            Integer currentVersion;
            Map<String, Long> currentRows;
            try (Connection connection = database.open()) {
                currentName = scalarString(connection, "SELECT DATABASE()");
                currentVersion = schemaVersion(connection);
                currentRows = MySqlRestorer.rowCounts(connection);
            } catch (SQLException exception) {
                throw new BackupException("Không đọc được database hiện tại: " + describe(exception), exception);
            }
            Integer backupVersion = manifest.database().schemaVersion();
            if (backupVersion != null && currentVersion != null && backupVersion < currentVersion) {
                warnings.add("Bản sao lưu ở schema V" + backupVersion + ", database hiện tại ở V" + currentVersion
                        + ": sau khi khôi phục cần chạy lại các migration V" + (backupVersion + 1) + "–V" + currentVersion);
            }
            if (backupVersion != null && currentVersion != null && backupVersion > currentVersion) {
                warnings.add("Bản sao lưu mới hơn mã Server hiện tại (V" + backupVersion + " > V" + currentVersion
                        + "): cần cập nhật Server trước khi dùng");
            }
            if (manifest.database().name() != null && !manifest.database().name().equals(currentName)) {
                warnings.add("Bản sao lưu lấy từ database `" + manifest.database().name() + "`, đang khôi phục vào `"
                        + currentName + "`");
            }
            for (String table : currentRows.keySet()) {
                if (manifest.database().tables().stream().noneMatch(item -> item.name().equals(table))) {
                    warnings.add("Bảng `" + table + "` hiện có nhưng không có trong bản sao lưu: sẽ bị xóa");
                }
            }
            for (BackupManifest.Component component : manifest.components()) {
                if (component.failed()) warnings.add("Thành phần " + component.name() + " của bản này bị lỗi: "
                        + component.detail());
            }
            if (manifest.missingFiles() != null && !manifest.missingFiles().isEmpty()) {
                warnings.add(manifest.missingFiles().size() + " tệp được database tham chiếu nhưng không có trong bản"
                        + " sao lưu (đã thiếu từ lúc sao lưu)");
            }
            List<BackupManifest.Storage> currentStorage = new ArrayList<>();
            for (StorageRoot root : storage) currentStorage.add(measure(root));
            warnings.add("Snapshot Qdrant và workflow n8n KHÔNG được khôi phục tự động (xem hướng dẫn)");
            return new RestorePlan(record, manifest, currentName, currentVersion, currentRows, currentStorage, warnings);
        } finally {
            unlock();
        }
    }

    /**
     * Khôi phục database và tệp từ bản sao lưu {@code name}. Người gọi phải đã xác nhận với quản trị viên (nhập lại
     * mật khẩu, gõ tên bản sao lưu) và dừng TCP/File Server ({@code blocker} trả về lý do nếu chưa đủ điều kiện).
     * Sau khi xong, chế độ bảo trì vẫn bật để quản trị viên kiểm tra trước khi mở lại cho người dùng.
     */
    public RestoreResult restore(String name, String requestedBy, Supplier<String> blocker) throws BackupException {
        lock("Khôi phục " + name);
        String at = clock.instant().toString();
        BackupRecord preRestore = null;
        try {
            String blocked = blocker == null ? null : blocker.get();
            if (blocked != null) throw new BackupException(blocked, null);
            CheckResult checksum = checkArchive(name);
            if (!checksum.ok()) throw new BackupException("Không khôi phục: " + checksum.detail(), null);
            BackupManifest manifest = checksum.manifest();
            try {
                maintenance.enable("đang khôi phục dữ liệu từ bản sao lưu", requestedBy);
            } catch (IOException exception) {
                throw new BackupException("Không bật được chế độ bảo trì: " + describe(exception), exception);
            }
            listener.progress("Đang tạo bản sao lưu trước khi khôi phục...");
            try {
                preRestore = createLocked(Kind.PRE_RESTORE, requestedBy);
            } catch (BackupException exception) {
                throw new BackupException("Không tạo được bản sao lưu trước khi khôi phục nên đã dừng, dữ liệu chưa"
                        + " thay đổi: " + exception.getMessage(), exception);
            }

            listener.progress("Đang khôi phục database...");
            try {
                loadDatabase(name, manifest);
            } catch (IOException | SQLException exception) {
                String rollback = rollbackDatabase(preRestore);
                throw new BackupException("Khôi phục database thất bại (" + describe(exception) + "). " + rollback,
                        exception);
            }

            listener.progress("Đang khôi phục tệp...");
            List<String> moved = new ArrayList<>();
            int files;
            try {
                files = restoreFiles(name, manifest, moved);
            } catch (IOException exception) {
                String rollback = rollbackDatabase(preRestore);
                throw new BackupException("Khôi phục tệp thất bại (" + describe(exception)
                        + "), thư mục tệp đã được trả lại như cũ. " + rollback, exception);
            }
            RestoreResult result = new RestoreResult(name, preRestore.name(), manifest.database().tables().size(),
                    manifest.database().totalRows(), files, List.copyOf(moved));
            appendHistory(new HistoryEntry(at, name, requestedBy, preRestore.name(), "SUCCESS",
                    result.tables() + " bảng, " + result.rows() + " dòng, " + files + " tệp; thư mục cũ: "
                            + String.join(", ", moved)));
            return result;
        } catch (BackupException exception) {
            appendHistory(new HistoryEntry(at, name, requestedBy, preRestore == null ? null : preRestore.name(),
                    "FAILED", exception.getMessage()));
            if (preRestore == null) {
                // Chưa đụng tới dữ liệu: trả Server về trạng thái bình thường.
                try {
                    if (maintenance.enabled()) maintenance.disable();
                } catch (IOException ignored) {
                    // Quản trị viên tắt tay trên GUI.
                }
            }
            throw exception;
        } finally {
            unlock();
        }
    }

    public List<HistoryEntry> history(int limit) {
        Path file = settings.directory().resolve(HISTORY_FILE);
        if (!Files.isRegularFile(file)) return List.of();
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            List<HistoryEntry> entries = new ArrayList<>();
            for (int i = lines.size() - 1; i >= 0 && entries.size() < limit; i--) {
                if (lines.get(i).isBlank()) continue;
                try {
                    entries.add(JsonUtils.fromJson(lines.get(i), HistoryEntry.class));
                } catch (RuntimeException ignored) {
                    // dòng hỏng
                }
            }
            return entries;
        } catch (IOException exception) {
            return List.of();
        }
    }

    private void loadDatabase(String name, BackupManifest manifest) throws IOException, SQLException {
        try (Connection connection = database.open();
             ZipFile zip = new ZipFile(settings.directory().resolve(name).toFile(), StandardCharsets.UTF_8);
             BufferedReader reader = databaseReader(zip, manifest)) {
            MySqlRestorer.dropAll(connection);
            new MySqlRestorer().execute(connection, reader,
                    executed -> listener.progress("Đang khôi phục database: " + executed + " câu lệnh"));
        }
    }

    private String rollbackDatabase(BackupRecord preRestore) {
        try {
            CheckResult check = checkArchive(preRestore.name());
            if (!check.ok()) {
                return "KHÔNG tự hoàn tác được vì bản trước khôi phục lỗi (" + check.detail() + "). Giữ chế độ bảo trì,"
                        + " khôi phục tay bằng " + preRestore.name();
            }
            loadDatabase(preRestore.name(), check.manifest());
            return "Database đã được trả về trạng thái trước khôi phục từ " + preRestore.name()
                    + ". Chế độ bảo trì vẫn bật.";
        } catch (IOException | SQLException | BackupException exception) {
            return "Hoàn tác database THẤT BẠI (" + describe(exception) + "). Giữ chế độ bảo trì và khôi phục tay"
                    + " bằng " + preRestore.name();
        }
    }

    private int restoreFiles(String name, BackupManifest manifest, List<String> moved) throws IOException {
        String suffix = ".before-restore-" + LocalDateTime.now(clock).format(NAME_TIME);
        List<Path[]> swapped = new ArrayList<>();
        int restored = 0;
        // Tên đã được kiểm tra bằng archivePath() trong restore() trước khi tới đây.
        try (ZipFile zip = new ZipFile(settings.directory().resolve(name).toFile(), StandardCharsets.UTF_8)) {
            for (StorageRoot root : storage) {
                boolean inBackup = manifest.storage() != null && manifest.storage().stream()
                        .anyMatch(item -> item.component().equals(root.component()));
                if (!inBackup) continue;
                Path target = root.directory().toAbsolutePath().normalize();
                Path aside = target.resolveSibling(target.getFileName() + suffix);
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    Files.move(target, aside, StandardCopyOption.ATOMIC_MOVE);
                    moved.add(aside.toString());
                }
                swapped.add(new Path[]{target, Files.exists(aside, LinkOption.NOFOLLOW_LINKS) ? aside : null});
                Files.createDirectories(target);
                String prefix = FILES_PREFIX + root.component() + "/";
                for (BackupManifest.Entry entry : manifest.entries()) {
                    if (!entry.path().startsWith(prefix)) continue;
                    Path destination = safeResolve(target, entry.path().substring(prefix.length()));
                    Files.createDirectories(destination.getParent());
                    try (InputStream input = zip.getInputStream(zip.getEntry(entry.path()))) {
                        Files.copy(input, destination);
                    }
                    restored++;
                }
            }
            return restored;
        } catch (IOException | RuntimeException exception) {
            // Trả lại thư mục cũ: xóa phần vừa giải nén (dữ liệu nằm trong bản sao lưu), đổi tên thư mục cũ về.
            for (Path[] pair : swapped) {
                deleteTree(pair[0]);
                if (pair[1] != null) Files.move(pair[1], pair[0], StandardCopyOption.ATOMIC_MOVE);
            }
            moved.clear();
            throw exception instanceof IOException io ? io : new IOException(describe(exception), exception);
        }
    }

    // ============================== Retention, ngoài máy chủ ==============================

    /**
     * Xóa bản sao lưu cũ hơn {@code retentionDays}, nhưng luôn giữ {@code minKeep} bản dùng được mới nhất (và bản đã
     * khôi phục thử gần nhất). Trả về tên các bản đã xóa.
     */
    public List<String> applyRetention() throws BackupException {
        lock("Dọn bản sao lưu cũ");
        try {
            List<BackupRecord> all = list();
            Set<String> keep = new HashSet<>();
            all.stream().filter(BackupRecord::usable).limit(settings.minKeep()).forEach(record -> keep.add(record.name()));
            all.stream().filter(record -> record.usable() && record.verified()).findFirst()
                    .ifPresent(record -> keep.add(record.name()));
            Instant cutoff = clock.instant().minus(Duration.ofDays(settings.retentionDays()));
            List<String> deleted = new ArrayList<>();
            for (BackupRecord record : all) {
                if (keep.contains(record.name()) || record.createdAt() == null) continue;
                if (Instant.parse(record.createdAt()).isAfter(cutoff)) continue;
                for (String suffix : new String[]{"", ".sha256", ".json"}) {
                    Files.deleteIfExists(settings.directory().resolve(record.name() + suffix));
                }
                deleted.add(record.name());
            }
            if (settings.offsiteDirectory() != null && Files.isDirectory(settings.offsiteDirectory())) {
                List<Path> offsite = new ArrayList<>();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(settings.offsiteDirectory(),
                        PREFIX + "*.zip")) {
                    stream.forEach(offsite::add);
                }
                offsite.sort(Comparator.comparing(Path::getFileName).reversed());
                for (int i = settings.minKeep(); i < offsite.size(); i++) {
                    Path file = offsite.get(i);
                    Instant created = timeFromName(file.getFileName().toString());
                    if (created == null || created.isAfter(cutoff)) continue;
                    for (String suffix : new String[]{"", ".sha256", ".json"}) {
                        Files.deleteIfExists(file.resolveSibling(file.getFileName() + suffix));
                    }
                    deleted.add("(ngoài máy chủ) " + file.getFileName());
                }
            }
            return deleted;
        } catch (IOException | RuntimeException exception) {
            throw new BackupException("Không dọn được bản sao lưu cũ: " + describe(exception), exception);
        } finally {
            unlock();
        }
    }

    /** Chép bản sao lưu ra thư mục ngoài máy chủ (ổ mạng, ổ gắn ngoài) rồi kiểm tra lại SHA-256 của bản chép. */
    public BackupRecord copyOffsite(String name) throws BackupException {
        if (settings.offsiteDirectory() == null) throw new BackupException("Chưa cấu hình backup.offsite.dir", null);
        lock("Chép ra ngoài máy chủ " + name);
        try {
            BackupRecord record = find(name);
            Path source = archivePath(name);
            Path directory = Files.createDirectories(settings.offsiteDirectory());
            Path part = directory.resolve(name + ".part");
            String status;
            try {
                Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING);
                String copied = sha256Of(part);
                if (record.sha256() != null && !record.sha256().equalsIgnoreCase(copied)) {
                    Files.deleteIfExists(part);
                    status = "FAILED: SHA-256 bản chép không khớp";
                } else {
                    Files.move(part, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                    Files.writeString(directory.resolve(name + ".sha256"), copied + "  " + name + "\n",
                            StandardCharsets.UTF_8);
                    status = "OK " + clock.instant();
                }
            } catch (IOException exception) {
                Files.deleteIfExists(part);
                status = "FAILED: " + describe(exception);
            }
            BackupRecord updated = record.withOffsite(status);
            saveRecord(updated);
            if (status.startsWith("FAILED")) throw new BackupException("Chép ra ngoài máy chủ thất bại: " + status, null);
            return updated;
        } catch (IOException exception) {
            throw new BackupException("Chép ra ngoài máy chủ thất bại: " + describe(exception), exception);
        } finally {
            unlock();
        }
    }

    /** Bản sao lưu theo lịch đã có (thành công hoặc thất bại) kể từ {@code since}. */
    public boolean scheduledSince(Instant since) throws IOException {
        for (BackupRecord record : list()) {
            if (!Kind.SCHEDULED.name().equals(record.kind()) || record.createdAt() == null) continue;
            if (!Instant.parse(record.createdAt()).isBefore(since)) return true;
        }
        return false;
    }

    // ============================== Tiện ích ==============================

    private void lock(String operation) throws BackupException {
        if (!busy.tryLock()) {
            throw new BackupException("Đang có thao tác khác: " + currentOperation + ". Hãy thử lại sau.", null);
        }
        currentOperation = operation;
    }

    private void unlock() {
        currentOperation = null;
        busy.unlock();
    }

    private BackupRecord find(String name) throws BackupException {
        try {
            for (BackupRecord record : list()) {
                if (record.name().equals(name)) return record;
            }
        } catch (IOException exception) {
            throw new BackupException("Không đọc được danh sách bản sao lưu: " + describe(exception), exception);
        }
        throw new BackupException("Không tìm thấy bản sao lưu " + name, null);
    }

    private Path archivePath(String name) throws BackupException {
        if (name == null || !NAME.matcher(name).matches()) throw new BackupException("Tên bản sao lưu không hợp lệ", null);
        return settings.directory().resolve(name);
    }

    private String expectedSha(String name) throws IOException {
        Path sidecar = settings.directory().resolve(name + ".sha256");
        if (!Files.isRegularFile(sidecar)) return null;
        String text = Files.readString(sidecar, StandardCharsets.UTF_8).trim();
        int space = text.indexOf(' ');
        return space < 0 ? text : text.substring(0, space);
    }

    private void updateVerification(String name, String status, String detail) throws BackupException {
        Path file = settings.directory().resolve(name + ".json");
        try {
            BackupRecord record = Files.isRegularFile(file)
                    ? JsonUtils.fromJson(Files.readString(file, StandardCharsets.UTF_8), BackupRecord.class)
                    : untracked(archivePath(name));
            if (record == null) return;
            String next = status;
            if (next == null) {
                // Checksum đúng không hạ trạng thái "đã khôi phục thử".
                next = record.verified() ? BackupRecord.VERIFIED : BackupRecord.CHECKSUM_OK;
                if (record.verified()) detail = record.verifyDetail();
            }
            saveRecord(record.withVerification(next, clock.instant().toString(), detail));
        } catch (IOException | RuntimeException exception) {
            throw new BackupException("Không lưu được kết quả kiểm tra: " + describe(exception), exception);
        }
    }

    private BackupRecord untracked(Path file) throws IOException {
        String name = file.getFileName().toString();
        try (ZipFile zip = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            BackupManifest manifest = readManifest(zip);
            int files = manifest.storage() == null ? 0 : manifest.storage().stream().mapToInt(BackupManifest.Storage::files).sum();
            long fileBytes = manifest.storage() == null ? 0
                    : manifest.storage().stream().mapToLong(BackupManifest.Storage::bytes).sum();
            return new BackupRecord(name, manifest.kind(), BackupRecord.COMPLETED, manifest.createdAt(), null,
                    Files.size(file), null, manifest.requestedBy(), manifest.database().schemaVersion(),
                    manifest.database().tables().size(), manifest.database().totalRows(), files, fileBytes,
                    manifest.missingFiles() == null ? 0 : manifest.missingFiles().size(), manifest.components(),
                    BackupRecord.UNVERIFIED, null, "Tệp được chép vào thư mục, chưa kiểm tra", null, null, 0);
        } catch (IOException | RuntimeException exception) {
            Instant created = timeFromName(name);
            return new BackupRecord(name, null, BackupRecord.FAILED, created == null ? null : created.toString(), null,
                    Files.size(file), null, null, null, 0, 0, 0, 0, 0, List.of(), BackupRecord.VERIFY_FAILED, null,
                    null, null, "Không đọc được manifest: " + describe(exception), 0);
        }
    }

    private void saveRecord(BackupRecord record) throws IOException {
        Path file = settings.directory().resolve(record.name() + ".json");
        Path temp = settings.directory().resolve(record.name() + ".json.tmp");
        Files.writeString(temp, JsonUtils.toJson(record), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private void appendHistory(HistoryEntry entry) {
        try {
            Files.createDirectories(settings.directory());
            Files.writeString(settings.directory().resolve(HISTORY_FILE), JsonUtils.toJson(entry) + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // Lịch sử chỉ để tra cứu; audit_logs vẫn ghi thao tác.
        }
    }

    private static BackupManifest readManifest(ZipFile zip) throws IOException {
        ZipEntry entry = zip.getEntry(BackupManifest.NAME);
        if (entry == null) throw new IOException("Thiếu manifest.json");
        try (InputStream input = zip.getInputStream(entry)) {
            BackupManifest manifest = JsonUtils.fromJson(new String(input.readAllBytes(), StandardCharsets.UTF_8),
                    BackupManifest.class);
            if (manifest == null || manifest.database() == null || manifest.entries() == null) {
                throw new IOException("manifest.json không hợp lệ");
            }
            if (manifest.format() > BackupManifest.FORMAT) {
                throw new IOException("Định dạng bản sao lưu mới hơn Server này (" + manifest.format() + ")");
            }
            return manifest;
        }
    }

    private static BufferedReader databaseReader(ZipFile zip, BackupManifest manifest) throws IOException {
        ZipEntry entry = zip.getEntry(manifest.database().entry());
        if (entry == null) throw new IOException("Thiếu mục database trong bản sao lưu");
        return new BufferedReader(new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8), 1 << 16);
    }

    static void requireSafeEntryName(String name) throws IOException {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.startsWith("\\") || name.contains("\\")
                || name.contains(":") || name.contains("\0")) {
            throw new IOException("Tên mục không an toàn trong bản sao lưu: " + name);
        }
        for (String part : name.split("/")) {
            if (part.equals("..") || part.equals(".")) throw new IOException("Tên mục không an toàn trong bản sao lưu: " + name);
        }
    }

    /** Ghép đường dẫn tương đối từ bản sao lưu vào thư mục đích, chặn thoát ra ngoài (zip-slip). */
    static Path safeResolve(Path directory, String relative) throws IOException {
        requireSafeEntryName(relative);
        Path base = directory.toAbsolutePath().normalize();
        Path resolved = base.resolve(relative).normalize();
        if (!resolved.startsWith(base) || resolved.equals(base)) {
            throw new IOException("Đường dẫn thoát khỏi thư mục đích: " + relative);
        }
        return resolved;
    }

    private Connection openVerifyConnection() throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", settings.verifyDbUsername());
        properties.setProperty("password", settings.verifyDbPassword());
        properties.setProperty("connectTimeout", "10000");
        return DriverManager.getConnection(settings.verifyDbUrl(), properties);
    }

    private String currentDatabaseName() throws BackupException {
        try (Connection connection = database.open()) {
            return scalarString(connection, "SELECT DATABASE()");
        } catch (SQLException exception) {
            throw new BackupException("Không đọc được database hiện tại: " + describe(exception), exception);
        }
    }

    /**
     * Chống cấu hình nhầm database thật làm database thử: tên phải khác database đang chạy và có chữ restore,
     * verify, scratch hoặc test.
     */
    static void requireScratchDatabase(String target, String production) throws BackupException {
        if (target == null || target.isBlank()) {
            throw new BackupException("URL database khôi phục thử phải ghi rõ tên database", null);
        }
        if (target.equalsIgnoreCase(production)) {
            throw new BackupException("Database khôi phục thử trùng database đang chạy (" + target + "): từ chối", null);
        }
        String lower = target.toLowerCase(Locale.ROOT);
        if (!(lower.contains("restore") || lower.contains("verify") || lower.contains("scratch")
                || lower.contains("test"))) {
            throw new BackupException("Tên database khôi phục thử phải chứa restore, verify, scratch hoặc test để tránh"
                    + " ghi đè nhầm database thật (đang là " + target + ")", null);
        }
    }

    public static String databaseNameOf(String jdbcUrl) {
        Matcher matcher = Pattern.compile("^jdbc:mysql://[^/]+/([^?;]+)").matcher(jdbcUrl == null ? "" : jdbcUrl);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static List<String> compareCounts(List<BackupManifest.Table> expected, Map<String, Long> actual) {
        List<String> mismatches = new ArrayList<>();
        for (BackupManifest.Table table : expected) {
            Long count = actual.get(table.name());
            if (count == null) mismatches.add("thiếu bảng " + table.name());
            else if (count != table.rows()) mismatches.add(table.name() + ": " + count + " dòng, cần " + table.rows());
        }
        for (String table : actual.keySet()) {
            if (expected.stream().noneMatch(item -> item.name().equals(table))) mismatches.add("thừa bảng " + table);
        }
        return mismatches;
    }

    private BackupManifest.Storage measure(StorageRoot root) {
        Path directory = root.directory();
        int[] files = {0};
        long[] bytes = {0};
        if (Files.isDirectory(directory)) {
            try {
                Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                        if (attributes.isRegularFile()) {
                            files[0]++;
                            bytes[0] += attributes.size();
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exception) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {
                // đếm được bao nhiêu hay bấy nhiêu
            }
        }
        return new BackupManifest.Storage(root.component(), directory.toString(), files[0], bytes[0], List.of());
    }

    private void ensureFreeSpace(Path directory) throws IOException, SQLException {
        long estimate = 0;
        for (StorageRoot root : storage) estimate += measure(root).bytes();
        try (Connection connection = database.open()) {
            estimate += dumper.estimateBytes(connection);
        }
        long usable = Files.getFileStore(directory).getUsableSpace();
        long needed = estimate + settings.minFreeBytes();
        if (usable < needed) {
            throw new IOException("Không đủ dung lượng trống ở " + directory + ": còn " + humanBytes(usable) + ", cần ít"
                    + " nhất " + humanBytes(needed) + " (dữ liệu ước tính " + humanBytes(estimate) + " + dự phòng "
                    + humanBytes(settings.minFreeBytes()) + ")");
        }
    }

    private static Path prepareDirectory(Path directory) throws IOException {
        Files.createDirectories(directory);
        try {
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
        } catch (UnsupportedOperationException ignored) {
            // Windows: thư mục kế thừa quyền của tài khoản chạy Server.
        }
        return directory;
    }

    private String uniqueName(Path directory, Kind kind) {
        String time = LocalDateTime.now(clock).format(NAME_TIME);
        String suffix = "-" + kind.name().toLowerCase(Locale.ROOT).replace('_', '-') + ".zip";
        String name = PREFIX + time + suffix;
        for (int counter = 2; Files.exists(directory.resolve(name)) || Files.exists(directory.resolve(name + ".json"))
                || Files.exists(directory.resolve(name + ".part")); counter++) {
            name = PREFIX + time + "-" + counter + suffix;
        }
        return name;
    }

    private Instant timeFromName(String name) {
        Matcher matcher = NAME.matcher(name);
        if (!matcher.matches()) return null;
        try {
            return LocalDateTime.parse(matcher.group(1), NAME_TIME).atZone(clock.getZone()).toInstant();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static Integer schemaVersion(Connection connection) {
        try (var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT MAX(version) FROM schema_migrations")) {
            if (!result.next()) return null;
            int version = result.getInt(1);
            return result.wasNull() ? null : version;
        } catch (SQLException exception) {
            return null;
        }
    }

    private static String scalarString(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }

    private static String relative(Path base, Path file) {
        return base.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private static String safeName(String value) {
        String cleaned = value == null ? "" : value.replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.isEmpty() ? "collection" : cleaned;
    }

    private static void deleteTree(Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exception) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static String sha256Of(Path file) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream input = new DigestInputStream(Files.newInputStream(file), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JVM thiếu SHA-256", exception);
        }
    }

    private static String shortHash(String hash) {
        return hash == null ? "?" : hash.substring(0, Math.min(12, hash.length()));
    }

    public static String humanBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }

    static String describe(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause && cause.getMessage() == null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName()
                : message.replace('\n', ' ').trim();
    }

    private static EntryStream beginEntry(ZipOutputStream zip, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        return new EntryStream(zip, name);
    }

    /** Luồng ghi một mục zip: đếm byte và tính SHA-256; close() không đóng zip. */
    private static final class EntryStream extends FilterOutputStream {
        private final ZipOutputStream zip;
        private final String name;
        private final MessageDigest digest = sha256();
        private long count;

        EntryStream(ZipOutputStream zip, String name) {
            super(zip);
            this.zip = zip;
            this.name = name;
        }

        @Override
        public void write(int value) throws IOException {
            zip.write(value);
            digest.update((byte) value);
            count++;
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            zip.write(buffer, offset, length);
            digest.update(buffer, offset, length);
            count += length;
        }

        @Override
        public void close() {
            // Không đóng ZipOutputStream.
        }

        BackupManifest.Entry finish() throws IOException {
            zip.closeEntry();
            return new BackupManifest.Entry(name, count, HexFormat.of().formatHex(digest.digest()));
        }
    }
}
