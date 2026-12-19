package com.studyconnect.server.backup;

import com.studyconnect.server.util.ServerConfig;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalTime;

/**
 * Cấu hình sao lưu (Giai đoạn 7, spec §27–28). Giá trị thường đọc từ biến môi trường trước rồi server.properties;
 * mật khẩu và khóa API chỉ đọc từ biến môi trường, không bao giờ ghi vào tệp cấu hình hay bản sao lưu.
 *
 * @param verifyDbUrl JDBC URL của database <b>riêng</b> dùng để khôi phục thử; trống = không tự kiểm thử khôi phục
 */
public record BackupSettings(Path directory, boolean scheduleEnabled, LocalTime scheduleTime, int retentionDays,
                             int minKeep, long minFreeBytes, Path offsiteDirectory, String qdrantUrl,
                             String qdrantApiKey, String qdrantCollection, String n8nApiUrl, String n8nApiKey,
                             Duration remoteTimeout, String verifyDbUrl, String verifyDbUsername,
                             String verifyDbPassword) {

    public static final String VERIFY_DB_PASSWORD_ENV = "STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD";
    public static final String N8N_API_KEY_ENV = "NEXORA_N8N_API_KEY";

    public BackupSettings {
        if (directory == null) throw new IllegalArgumentException("Thiếu thư mục sao lưu");
        if (scheduleTime == null) scheduleTime = LocalTime.of(2, 0);
        retentionDays = Math.max(1, retentionDays);
        minKeep = Math.max(1, minKeep);
        minFreeBytes = Math.max(0, minFreeBytes);
        qdrantUrl = trimSlash(qdrantUrl);
        qdrantApiKey = clean(qdrantApiKey);
        qdrantCollection = clean(qdrantCollection);
        n8nApiUrl = trimSlash(n8nApiUrl);
        n8nApiKey = clean(n8nApiKey);
        if (remoteTimeout == null || remoteTimeout.isNegative() || remoteTimeout.isZero()) {
            remoteTimeout = Duration.ofMinutes(10);
        }
        verifyDbUrl = clean(verifyDbUrl);
        verifyDbUsername = clean(verifyDbUsername);
        verifyDbPassword = verifyDbPassword == null ? "" : verifyDbPassword;
    }

    public static BackupSettings from(ServerConfig config) {
        String offsite = config.aiSetting("backup.offsite.dir", "STUDYCONNECT_BACKUP_OFFSITE_DIR");
        return new BackupSettings(
                Paths.get(config.aiSetting("backup.dir", "STUDYCONNECT_BACKUP_DIR")),
                config.flag("backup.schedule.enabled"),
                LocalTime.parse(config.text("backup.schedule.time")),
                config.intSetting("backup.retention.days"),
                config.intSetting("backup.retention.min.keep"),
                config.intSetting("backup.min.free.mb") * 1024L * 1024L,
                offsite.isEmpty() ? null : Paths.get(offsite),
                config.aiSetting("ai.health.qdrant.url", "NEXORA_QDRANT_URL"),
                env("NEXORA_QDRANT_API_KEY"),
                config.aiSetting("backup.qdrant.collection", "NEXORA_QDRANT_COLLECTION"),
                config.aiSetting("backup.n8n.api.url", "NEXORA_N8N_API_URL"),
                env(N8N_API_KEY_ENV),
                Duration.ofSeconds(config.intSetting("backup.remote.timeout.seconds")),
                config.aiSetting("backup.verify.db.url", "STUDYCONNECT_BACKUP_VERIFY_DB_URL"),
                config.aiSetting("backup.verify.db.username", "STUDYCONNECT_BACKUP_VERIFY_DB_USERNAME"),
                env(VERIFY_DB_PASSWORD_ENV));
    }

    /** Cấu hình tối thiểu cho test: không lịch, không Qdrant/n8n, không khôi phục thử. */
    /** Chỉ đọc một thư mục sao lưu, không lịch, không thành phần từ xa (công cụ dòng lệnh, test). */
    public static BackupSettings offline(Path directory) {
        return forTests(directory);
    }

    public static BackupSettings forTests(Path directory) {
        return new BackupSettings(directory, false, LocalTime.of(2, 0), 30, 3, 0, null, "", "", "", "", "",
                Duration.ofSeconds(30), "", "", "");
    }

    public BackupSettings withVerifyDatabase(String url, String username, String password) {
        return new BackupSettings(directory, scheduleEnabled, scheduleTime, retentionDays, minKeep, minFreeBytes,
                offsiteDirectory, qdrantUrl, qdrantApiKey, qdrantCollection, n8nApiUrl, n8nApiKey, remoteTimeout,
                url, username, password);
    }

    public BackupSettings withRetention(int days, int keep) {
        return new BackupSettings(directory, scheduleEnabled, scheduleTime, days, keep, minFreeBytes,
                offsiteDirectory, qdrantUrl, qdrantApiKey, qdrantCollection, n8nApiUrl, n8nApiKey, remoteTimeout,
                verifyDbUrl, verifyDbUsername, verifyDbPassword);
    }

    public BackupSettings withOffsite(Path offsite) {
        return new BackupSettings(directory, scheduleEnabled, scheduleTime, retentionDays, minKeep, minFreeBytes,
                offsite, qdrantUrl, qdrantApiKey, qdrantCollection, n8nApiUrl, n8nApiKey, remoteTimeout,
                verifyDbUrl, verifyDbUsername, verifyDbPassword);
    }

    public BackupSettings withRemote(String qdrant, String collection, String n8n, String n8nKey) {
        return new BackupSettings(directory, scheduleEnabled, scheduleTime, retentionDays, minKeep, minFreeBytes,
                offsiteDirectory, qdrant, "", collection, n8n, n8nKey, remoteTimeout, verifyDbUrl, verifyDbUsername,
                verifyDbPassword);
    }

    public boolean qdrantConfigured() {
        return !qdrantUrl.isEmpty() && !qdrantCollection.isEmpty();
    }

    public boolean n8nConfigured() {
        return !n8nApiUrl.isEmpty() && !n8nApiKey.isEmpty();
    }

    public boolean verifyConfigured() {
        return !verifyDbUrl.isEmpty();
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value.trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimSlash(String value) {
        String text = clean(value);
        while (text.endsWith("/")) text = text.substring(0, text.length() - 1);
        return text;
    }

    /** Không in mật khẩu hay khóa API. */
    @Override
    public String toString() {
        return "BackupSettings{dir=" + directory + ", schedule=" + (scheduleEnabled ? scheduleTime : "off")
                + ", retention=" + retentionDays + "d/min " + minKeep + ", offsite=" + (offsiteDirectory != null)
                + ", qdrant=" + qdrantConfigured() + ", n8n=" + n8nConfigured() + ", verify=" + verifyConfigured() + "}";
    }
}
