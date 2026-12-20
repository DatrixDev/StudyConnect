package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.database.SchemaFeatures;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Truy vấn quản lý tài liệu cho GUI Server (Giai đoạn 3): lọc/sắp xếp/phân trang, trùng SHA-256, dung lượng. */
public class DocumentAdminDAO {
    public static final int MAX_PAGE_SIZE = 200;
    private static final Pattern HEX = Pattern.compile("[0-9a-f]{8,64}");
    private static final String NAME = DocumentStatsDAO.NAME;

    public enum Sort {
        NEWEST("Mới tải lên", "d.id DESC"),
        OLDEST("Cũ nhất", "d.id ASC"),
        DOWNLOADS("Nhiều lượt tải", "d.download_count DESC, d.id DESC"),
        VIEWS("Nhiều lượt xem", "view_count DESC, d.id DESC"),
        SIZE("Dung lượng lớn", "d.size_bytes DESC, d.id DESC"),
        REPORTS("Nhiều báo cáo", "open_reports DESC, d.id DESC"),
        TITLE("Tiêu đề A–Z", "d.title ASC, d.id ASC");

        private final String label;
        private final String orderBy;

        Sort(String label, String orderBy) {
            this.label = label;
            this.orderBy = orderBy;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record Filter(String text, String status, String kind, String visibility, boolean duplicatesOnly,
                         boolean reportedOnly, long uploaderId, Sort sort, int offset, int limit) {
        public Filter {
            if (offset < 0) throw new IllegalArgumentException("Vị trí trang không hợp lệ");
            if (limit < 1 || limit > MAX_PAGE_SIZE) throw new IllegalArgumentException("Cỡ trang không hợp lệ");
            if (sort == null) sort = Sort.NEWEST;
        }

        public Filter page(int newOffset, int newLimit) {
            return new Filter(text, status, kind, visibility, duplicatesOnly, reportedOnly, uploaderId, sort,
                    newOffset, newLimit);
        }
    }

    public record LibraryRow(long id, String title, String subject, String fileKind, String originalName,
                             String mimeType, long sizeBytes, String storedName, String sha256, long uploaderId,
                             String uploaderName, String visibility, String groupName, String status,
                             long downloads, long views, int openReports, int duplicates, long createdAt,
                             long updatedAt) {
    }

    public record Page<T>(List<T> items, long total) {
    }

    public record Overview(long total, long active, long hidden, long deleted, long storedBytes, long allBytes,
                           long uploaders, long downloads, long views, long uploadsLast7Days, long duplicateGroups,
                           long duplicateDocuments) {
    }

    public record UserUsage(long userId, String username, String name, String accountStatus, long documents,
                            long active, long hidden, long deleted, long usedBytes, long downloads, long views,
                            long uploadsLast24Hours, long lastUploadAt, Integer quotaMb, Integer quotaDailyUploads,
                            String quotaNote, boolean uploadRestricted) {
    }

    public record DuplicateGroup(String sha256, int documents, int uploaders, long totalBytes, long firstAt,
                                 long lastAt, String documentIds, String titles) {
    }

    public record AccessSummary(long uniqueDownloaders, long downloadEvents, long lastDownloadAt,
                                long uniqueViewers) {
    }

    public Page<LibraryRow> findDocuments(Filter filter) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        String text = filter.text() == null ? "" : filter.text().strip();
        if (!text.isEmpty()) {
            String pattern = "%" + StudyGroupDAO.escapeLike(text) + "%";
            where.append(" AND (d.title LIKE ? OR d.original_name LIKE ? OR d.subject LIKE ? OR u.username LIKE ?"
                    + " OR u.full_name LIKE ?");
            for (int i = 0; i < 5; i++) parameters.add(pattern);
            String lower = text.toLowerCase(Locale.ROOT);
            if (HEX.matcher(lower).matches()) {
                where.append(" OR d.sha256 LIKE ?");
                parameters.add(lower + "%");
            }
            where.append(")");
        }
        if (filter.status() != null) {
            where.append(" AND d.status = ?");
            parameters.add(filter.status());
        }
        if (filter.kind() != null) {
            where.append(" AND d.file_kind = ?");
            parameters.add(filter.kind());
        }
        if (filter.visibility() != null) {
            where.append(" AND d.visibility = ?");
            parameters.add(filter.visibility());
        }
        if (filter.uploaderId() > 0) {
            where.append(" AND d.uploader_id = ?");
            parameters.add(filter.uploaderId());
        }
        String duplicates = "(SELECT COUNT(*) FROM documents o WHERE o.sha256 = d.sha256 AND o.id <> d.id"
                + " AND o.status <> 'DELETED')";
        if (filter.duplicatesOnly()) where.append(" AND ").append(duplicates).append(" > 0");
        String openReports = DocumentDAO.openReportsColumn();
        if (filter.reportedOnly()) {
            where.append(" AND ").append(openReports.substring(0, openReports.lastIndexOf(" AS "))).append(" > 0");
        }
        String from = " FROM documents d JOIN users u ON u.id = d.uploader_id"
                + " LEFT JOIN study_groups s ON s.id = d.study_group_id"
                + " LEFT JOIN chat_groups g ON g.id = s.chat_group_id";
        String select = "SELECT d.id, d.title, d.subject, d.file_kind, d.original_name, d.mime_type, d.size_bytes,"
                + " d.stored_name, d.sha256, d.uploader_id, " + NAME + " AS uploader_name, d.visibility,"
                + " g.name AS group_name, d.status, d.download_count, " + DocumentDAO.viewCountColumn()
                + " AS view_count, " + openReports + ", " + duplicates + " AS duplicates, d.created_at, d.updated_at";
        List<LibraryRow> rows = new ArrayList<>();
        long total;
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*)" + from + where)) {
                bind(statement, parameters);
                try (ResultSet result = statement.executeQuery()) {
                    total = result.next() ? result.getLong(1) : 0L;
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(select + from + where
                    + " ORDER BY " + filter.sort().orderBy + " LIMIT ? OFFSET ?")) {
                int next = bind(statement, parameters);
                statement.setInt(next, filter.limit());
                statement.setInt(next + 1, filter.offset());
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) rows.add(libraryRow(result));
                }
            }
        }
        return new Page<>(rows, total);
    }

    private static LibraryRow libraryRow(ResultSet result) throws SQLException {
        return new LibraryRow(result.getLong("id"), result.getString("title"), result.getString("subject"),
                result.getString("file_kind"), result.getString("original_name"), result.getString("mime_type"),
                result.getLong("size_bytes"), result.getString("stored_name"), result.getString("sha256"),
                result.getLong("uploader_id"), result.getString("uploader_name"), result.getString("visibility"),
                result.getString("group_name"), result.getString("status"), result.getLong("download_count"),
                result.getLong("view_count"), result.getInt("open_reports"), result.getInt("duplicates"),
                millis(result.getTimestamp("created_at")), millis(result.getTimestamp("updated_at")));
    }

    public Overview overview() throws SQLException {
        String sql = """
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(d.status = 'ACTIVE'), 0) AS active_count,
                       COALESCE(SUM(d.status = 'HIDDEN'), 0) AS hidden_count,
                       COALESCE(SUM(d.status = 'DELETED'), 0) AS deleted_count,
                       COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN d.size_bytes ELSE 0 END), 0) AS stored_bytes,
                       COALESCE(SUM(d.size_bytes), 0) AS all_bytes,
                       COUNT(DISTINCT d.uploader_id) AS uploaders,
                       COALESCE(SUM(d.download_count), 0) AS downloads,
                       COALESCE(SUM(%s), 0) AS views,
                       COALESCE(SUM(d.created_at >= NOW() - INTERVAL 7 DAY), 0) AS uploads_7d
                  FROM documents d
                """.formatted(DocumentDAO.viewCountColumn());
        String duplicateSql = """
                SELECT COUNT(*), COALESCE(SUM(copies), 0) FROM (
                    SELECT COUNT(*) AS copies FROM documents WHERE status <> 'DELETED'
                     GROUP BY sha256 HAVING COUNT(*) > 1) groups_with_copies
                """;
        try (Connection connection = DatabaseConnection.getConnection()) {
            long groups;
            long copies;
            try (PreparedStatement statement = connection.prepareStatement(duplicateSql);
                 ResultSet result = statement.executeQuery()) {
                result.next();
                groups = result.getLong(1);
                copies = result.getLong(2);
            }
            try (PreparedStatement statement = connection.prepareStatement(sql);
                 ResultSet result = statement.executeQuery()) {
                result.next();
                return new Overview(result.getLong("total"), result.getLong("active_count"),
                        result.getLong("hidden_count"), result.getLong("deleted_count"),
                        result.getLong("stored_bytes"), result.getLong("all_bytes"), result.getLong("uploaders"),
                        result.getLong("downloads"), result.getLong("views"), result.getLong("uploads_7d"),
                        groups, copies);
            }
        }
    }

    /** Người dùng có tài liệu hoặc có quota riêng, dùng nhiều dung lượng nhất trước. */
    public List<UserUsage> userUsage(int limit) throws SQLException {
        boolean stats = SchemaFeatures.documentStats();
        boolean restrictions = SchemaFeatures.userRestrictions();
        String views = stats ? "d.view_count" : "0";
        String quotaColumns = stats
                ? "MAX(q.max_total_mb) AS quota_mb, MAX(q.max_daily_uploads) AS quota_daily, MAX(q.note) AS quota_note"
                : "NULL AS quota_mb, NULL AS quota_daily, NULL AS quota_note";
        String restricted = restrictions
                ? "EXISTS (SELECT 1 FROM user_restrictions r WHERE r.user_id = u.id"
                + " AND r.permission_code = 'DOCUMENT_UPLOAD' AND r.status = 'ACTIVE'"
                + " AND (r.expires_at IS NULL OR r.expires_at > ?))"
                : "FALSE";
        String sql = "SELECT u.id, u.username, " + NAME + " AS name, u.status AS account_status,"
                + " COUNT(d.id) AS documents,"
                + " COALESCE(SUM(d.status = 'ACTIVE'), 0) AS active_count,"
                + " COALESCE(SUM(d.status = 'HIDDEN'), 0) AS hidden_count,"
                + " COALESCE(SUM(d.status = 'DELETED'), 0) AS deleted_count,"
                + " COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN d.size_bytes ELSE 0 END), 0) AS used_bytes,"
                + " COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN d.download_count ELSE 0 END), 0) AS downloads,"
                + " COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN " + views + " ELSE 0 END), 0) AS views,"
                + " COALESCE(SUM(d.created_at >= NOW() - INTERVAL 1 DAY), 0) AS uploads_24h,"
                + " MAX(d.created_at) AS last_upload, " + quotaColumns + ", " + restricted + " AS upload_restricted"
                + " FROM users u LEFT JOIN documents d ON d.uploader_id = u.id"
                + (stats ? " LEFT JOIN document_quotas q ON q.user_id = u.id" : "")
                + " WHERE d.id IS NOT NULL" + (stats ? " OR q.user_id IS NOT NULL" : "")
                + " GROUP BY u.id ORDER BY used_bytes DESC, documents DESC, u.id LIMIT ?";
        List<UserUsage> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if (restrictions) statement.setTimestamp(index++, new Timestamp(System.currentTimeMillis()));
            statement.setInt(index, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new UserUsage(result.getLong("id"), result.getString("username"),
                            result.getString("name"), result.getString("account_status"), result.getLong("documents"),
                            result.getLong("active_count"), result.getLong("hidden_count"),
                            result.getLong("deleted_count"), result.getLong("used_bytes"), result.getLong("downloads"),
                            result.getLong("views"), result.getLong("uploads_24h"),
                            millis(result.getTimestamp("last_upload")), nullableInt(result, "quota_mb"),
                            nullableInt(result, "quota_daily"), result.getString("quota_note"),
                            result.getBoolean("upload_restricted")));
                }
            }
        }
        return rows;
    }

    /** Nhóm tài liệu chưa xóa có cùng SHA-256. Hash chỉ để phát hiện trùng, không thay cho kiểm quyền truy cập. */
    public List<DuplicateGroup> duplicates(int limit) throws SQLException {
        String sql = """
                SELECT d.sha256, COUNT(*) AS copies, COUNT(DISTINCT d.uploader_id) AS uploaders,
                       SUM(d.size_bytes) AS total_bytes, MIN(d.created_at) AS first_at, MAX(d.created_at) AS last_at,
                       GROUP_CONCAT(d.id ORDER BY d.id SEPARATOR ', ') AS ids,
                       SUBSTRING(GROUP_CONCAT(DISTINCT d.title ORDER BY d.title SEPARATOR ' | '), 1, 300) AS titles
                  FROM documents d
                 WHERE d.status <> 'DELETED'
                 GROUP BY d.sha256 HAVING COUNT(*) > 1
                 ORDER BY copies DESC, last_at DESC LIMIT ?
                """;
        List<DuplicateGroup> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new DuplicateGroup(result.getString("sha256"), result.getInt("copies"),
                            result.getInt("uploaders"), result.getLong("total_bytes"),
                            millis(result.getTimestamp("first_at")), millis(result.getTimestamp("last_at")),
                            result.getString("ids"), result.getString("titles")));
                }
            }
        }
        return rows;
    }

    /** Lượt tải/xem chi tiết của một tài liệu (V12); trước V12 trả về số 0. */
    public AccessSummary accessSummary(long documentId) throws SQLException {
        if (!SchemaFeatures.documentStats()) return new AccessSummary(0, 0, 0, 0);
        try (Connection connection = DatabaseConnection.getConnection()) {
            long unique;
            long events;
            long last;
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT COUNT(DISTINCT CASE WHEN counted = 1 THEN user_id END), COUNT(*), MAX(created_at)
                      FROM document_downloads WHERE document_id = ?
                    """)) {
                statement.setLong(1, documentId);
                try (ResultSet result = statement.executeQuery()) {
                    result.next();
                    unique = result.getLong(1);
                    events = result.getLong(2);
                    last = millis(result.getTimestamp(3));
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(DISTINCT user_id) FROM document_views WHERE document_id = ?")) {
                statement.setLong(1, documentId);
                try (ResultSet result = statement.executeQuery()) {
                    result.next();
                    return new AccessSummary(unique, events, last, result.getLong(1));
                }
            }
        }
    }

    private static int bind(PreparedStatement statement, List<Object> parameters) throws SQLException {
        int index = 1;
        for (Object parameter : parameters) {
            if (parameter instanceof Long value) statement.setLong(index++, value);
            else if (parameter instanceof Integer value) statement.setInt(index++, value);
            else statement.setString(index++, String.valueOf(parameter));
        }
        return index;
    }

    private static Integer nullableInt(ResultSet result, String column) throws SQLException {
        int value = result.getInt(column);
        return result.wasNull() ? null : value;
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }
}
