package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.database.SchemaFeatures;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Thống kê tài liệu trên MySQL. Thời điểm của lượt tải/xem do MySQL ghi (DEFAULT CURRENT_TIMESTAMP) và mọi cửa sổ
 * thời gian so sánh bằng NOW() - INTERVAL ? SECOND, nên kết quả không phụ thuộc serverTimezone của JDBC.
 * Nhóm theo ngày dùng UNIX_TIMESTAMP (thời điểm tuyệt đối) cộng độ lệch múi giờ của Server Java.
 */
public class DocumentStatsDAO implements DocumentStatsStore {
    static final String NAME = "COALESCE(NULLIF(TRIM(u.full_name), ''), u.username)";
    /** Điều kiện tài liệu được tính vào bảng xếp hạng công khai. */
    static final String LEADERBOARD_FILTER = "d.status = 'ACTIVE' AND d.visibility = 'PUBLIC' AND u.status = 'ACTIVE'";

    private final DocumentDAO documents;

    public DocumentStatsDAO() {
        this(new DocumentDAO());
    }

    public DocumentStatsDAO(DocumentDAO documents) {
        this.documents = documents;
    }

    @Override
    public boolean detailedStats() {
        return SchemaFeatures.documentStats();
    }

    private void requireDetailed() {
        if (!detailedStats()) {
            throw new IllegalStateException("Database chưa áp dụng migration V12 (thống kê tài liệu và quota)");
        }
    }

    private static String table(Kind kind) {
        return kind == Kind.VIEW ? "document_views" : "document_downloads";
    }

    @Override
    public Usage usage(long userId) throws SQLException {
        String sql = """
                SELECT COALESCE(SUM(CASE WHEN status <> 'DELETED' THEN size_bytes ELSE 0 END), 0),
                       COALESCE(SUM(created_at >= NOW() - INTERVAL 1 DAY), 0)
                  FROM documents WHERE uploader_id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? new Usage(result.getLong(1), result.getLong(2)) : new Usage(0, 0);
            }
        }
    }

    @Override
    public Optional<Quota> findQuota(long userId) throws SQLException {
        if (!detailedStats()) return Optional.empty();
        String sql = "SELECT q.user_id, q.max_total_mb, q.max_daily_uploads, q.note, q.updated_at, "
                + NAME + " AS updated_by_name FROM document_quotas q LEFT JOIN users u ON u.id = q.updated_by"
                + " WHERE q.user_id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return Optional.of(new Quota(result.getLong("user_id"), nullableInt(result, "max_total_mb"),
                        nullableInt(result, "max_daily_uploads"), result.getString("note"),
                        result.getString("updated_by_name"), millis(result.getTimestamp("updated_at"))));
            }
        }
    }

    @Override
    public void saveQuota(long userId, Integer maxTotalMb, Integer maxDailyUploads, String note, long updatedBy)
            throws SQLException {
        requireDetailed();
        String sql = """
                INSERT INTO document_quotas (user_id, max_total_mb, max_daily_uploads, note, updated_by)
                VALUES (?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE max_total_mb = incoming.max_total_mb,
                                        max_daily_uploads = incoming.max_daily_uploads,
                                        note = incoming.note, updated_by = incoming.updated_by
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            setNullableInt(statement, 2, maxTotalMb);
            setNullableInt(statement, 3, maxDailyUploads);
            if (note == null || note.isBlank()) statement.setNull(4, Types.VARCHAR);
            else statement.setString(4, note);
            if (updatedBy <= 0) statement.setNull(5, Types.BIGINT);
            else statement.setLong(5, updatedBy);
            statement.executeUpdate();
        }
    }

    @Override
    public boolean deleteQuota(long userId) throws SQLException {
        requireDetailed();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM document_quotas WHERE user_id = ?")) {
            statement.setLong(1, userId);
            return statement.executeUpdate() > 0;
        }
    }

    @Override
    public boolean recordAccess(Kind kind, long documentId, long uploaderId, long userId, int dailyCap)
            throws SQLException {
        boolean eligible = userId > 0 && userId != uploaderId;
        if (!detailedStats()) {
            // Trước V12: giữ cách đếm cũ cho lượt tải (trừ người tải lên), không có lượt xem.
            if (kind == Kind.DOWNLOAD && eligible) documents.incrementDownloads(documentId);
            return kind == Kind.DOWNLOAD && eligible;
        }
        String table = table(kind);
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement lock = connection.prepareStatement(
                        "SELECT id FROM documents WHERE id = ? FOR UPDATE")) {
                    lock.setLong(1, documentId);
                    try (ResultSet result = lock.executeQuery()) {
                        if (!result.next()) {
                            connection.rollback();
                            return false;
                        }
                    }
                }
                boolean counted = eligible
                        && count(connection, "SELECT COUNT(*) FROM " + table + " WHERE document_id = ? AND user_id = ?"
                        + " AND counted = 1 AND created_at >= NOW() - INTERVAL 1 DAY", documentId, userId) == 0
                        && count(connection, "SELECT COUNT(*) FROM " + table + " WHERE user_id = ? AND counted = 1"
                        + " AND created_at >= NOW() - INTERVAL 1 DAY", userId) < dailyCap;
                // Lượt xem không được tính thì không lưu (tránh bảng phình ra vì người dùng bấm xem lại nhiều lần).
                if (counted || kind == Kind.DOWNLOAD) {
                    try (PreparedStatement insert = connection.prepareStatement(
                            "INSERT INTO " + table + " (document_id, user_id, counted) VALUES (?, ?, ?)")) {
                        insert.setLong(1, documentId);
                        insert.setLong(2, userId);
                        insert.setBoolean(3, counted);
                        insert.executeUpdate();
                    }
                }
                if (counted) {
                    String column = kind == Kind.VIEW ? "view_count" : "download_count";
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE documents SET " + column + " = " + column + " + 1 WHERE id = ?")) {
                        update.setLong(1, documentId);
                        update.executeUpdate();
                    }
                }
                connection.commit();
                return counted;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    @Override
    public Totals totals(long uploaderId) throws SQLException {
        String views = detailedStats() ? "d.view_count" : "0";
        String openReport = SchemaFeatures.contentReports()
                ? "EXISTS (SELECT 1 FROM content_reports r WHERE r.target_type = 'DOCUMENT' AND r.target_id = d.id"
                + " AND r.status IN ('PENDING', 'IN_REVIEW'))"
                : "EXISTS (SELECT 1 FROM document_reports r WHERE r.document_id = d.id AND r.status = 'OPEN')";
        String sql = """
                SELECT COALESCE(SUM(d.status = 'ACTIVE'), 0) AS active_count,
                       COALESCE(SUM(d.status = 'HIDDEN'), 0) AS hidden_count,
                       COALESCE(SUM(d.status = 'DELETED'), 0) AS deleted_count,
                       COALESCE(SUM(d.status = 'ACTIVE' AND %s), 0) AS review_count,
                       COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN d.download_count ELSE 0 END), 0) AS downloads,
                       COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN %s ELSE 0 END), 0) AS views,
                       COALESCE(SUM(CASE WHEN d.status <> 'DELETED' THEN d.size_bytes ELSE 0 END), 0) AS used_bytes
                  FROM documents d WHERE d.uploader_id = ?
                """.formatted(openReport, views);
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, uploaderId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return new Totals(0, 0, 0, 0, 0, 0, 0, 0);
                long active = result.getLong("active_count");
                long hidden = result.getLong("hidden_count");
                return new Totals(active + hidden, active, hidden, result.getLong("deleted_count"),
                        result.getLong("review_count"), result.getLong("downloads"), result.getLong("views"),
                        result.getLong("used_bytes"));
            }
        }
    }

    @Override
    public long countedSince(Kind kind, long uploaderId, long seconds) throws SQLException {
        if (!detailedStats()) return 0L;
        String sql = "SELECT COUNT(*) FROM " + table(kind) + " x JOIN documents d ON d.id = x.document_id"
                + " WHERE x.counted = 1 AND x.created_at >= NOW() - INTERVAL ? SECOND"
                + (uploaderId > 0 ? " AND d.uploader_id = ?" : "");
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, seconds);
            if (uploaderId > 0) statement.setLong(2, uploaderId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    @Override
    public List<DayCount> uploadDays(long uploaderId, long seconds, int offsetSeconds) throws SQLException {
        String sql = "SELECT FLOOR((UNIX_TIMESTAMP(created_at) + ?) / 86400) AS day_index, COUNT(*), SUM(size_bytes)"
                + " FROM documents WHERE created_at >= NOW() - INTERVAL ? SECOND"
                + (uploaderId > 0 ? " AND uploader_id = ?" : "") + " GROUP BY day_index ORDER BY day_index";
        return days(sql, offsetSeconds, seconds, uploaderId);
    }

    @Override
    public List<DayCount> accessDays(Kind kind, long uploaderId, long seconds, int offsetSeconds) throws SQLException {
        if (!detailedStats()) return List.of();
        String sql = "SELECT FLOOR((UNIX_TIMESTAMP(x.created_at) + ?) / 86400) AS day_index, COUNT(*), 0"
                + " FROM " + table(kind) + " x JOIN documents d ON d.id = x.document_id"
                + " WHERE x.counted = 1 AND x.created_at >= NOW() - INTERVAL ? SECOND"
                + (uploaderId > 0 ? " AND d.uploader_id = ?" : "") + " GROUP BY day_index ORDER BY day_index";
        return days(sql, offsetSeconds, seconds, uploaderId);
    }

    private static List<DayCount> days(String sql, int offsetSeconds, long seconds, long uploaderId)
            throws SQLException {
        List<DayCount> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, offsetSeconds);
            statement.setLong(2, seconds);
            if (uploaderId > 0) statement.setLong(3, uploaderId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) rows.add(new DayCount(result.getLong(1), result.getLong(2), result.getLong(3)));
            }
        }
        return rows;
    }

    @Override
    public List<DocumentDTO> topOwnDocuments(long uploaderId, int limit) throws SQLException {
        return documents.findTopByUploader(uploaderId, limit);
    }

    @Override
    public List<LeaderboardDTO.Entry> topUploaders(long seconds, int limit) throws SQLException {
        String sql = "SELECT u.id, " + NAME + " AS name, u.avatar_url, COUNT(DISTINCT d.sha256) AS value"
                + " FROM documents d JOIN users u ON u.id = d.uploader_id WHERE " + LEADERBOARD_FILTER
                + (seconds > 0 ? " AND d.created_at >= NOW() - INTERVAL ? SECOND" : "")
                + " GROUP BY u.id ORDER BY value DESC, u.id LIMIT ?";
        return users(sql, seconds, limit);
    }

    @Override
    public List<LeaderboardDTO.Entry> topDocuments(long seconds, int limit) throws SQLException {
        String sql;
        if (seconds <= 0) {
            sql = "SELECT d.id, d.title, d.subject, u.id AS user_id, " + NAME + " AS name, d.download_count AS value"
                    + " FROM documents d JOIN users u ON u.id = d.uploader_id WHERE " + LEADERBOARD_FILTER
                    + " AND d.download_count > 0 ORDER BY value DESC, d.id LIMIT ?";
        } else {
            if (!detailedStats()) return List.of();
            sql = "SELECT d.id, d.title, d.subject, u.id AS user_id, " + NAME + " AS name,"
                    + " COUNT(DISTINCT x.user_id) AS value FROM document_downloads x"
                    + " JOIN documents d ON d.id = x.document_id JOIN users u ON u.id = d.uploader_id"
                    + " WHERE x.counted = 1 AND x.created_at >= NOW() - INTERVAL ? SECOND AND " + LEADERBOARD_FILTER
                    + " GROUP BY d.id, u.id ORDER BY value DESC, d.id LIMIT ?";
        }
        List<LeaderboardDTO.Entry> entries = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if (seconds > 0) statement.setLong(index++, seconds);
            statement.setInt(index, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    entries.add(LeaderboardDTO.Entry.document(result.getLong("id"), result.getString("title"),
                            result.getString("subject"), result.getLong("user_id"), result.getString("name"),
                            result.getLong("value")));
                }
            }
        }
        return ranked(entries);
    }

    @Override
    public List<LeaderboardDTO.Entry> topDownloadedUploaders(long seconds, int limit) throws SQLException {
        String sql;
        if (seconds <= 0) {
            sql = "SELECT u.id, " + NAME + " AS name, u.avatar_url, SUM(d.download_count) AS value"
                    + " FROM documents d JOIN users u ON u.id = d.uploader_id WHERE " + LEADERBOARD_FILTER
                    + " GROUP BY u.id HAVING value > 0 ORDER BY value DESC, u.id LIMIT ?";
        } else {
            if (!detailedStats()) return List.of();
            sql = "SELECT u.id, " + NAME + " AS name, u.avatar_url, COUNT(DISTINCT x.document_id, x.user_id) AS value"
                    + " FROM document_downloads x JOIN documents d ON d.id = x.document_id"
                    + " JOIN users u ON u.id = d.uploader_id"
                    + " WHERE x.counted = 1 AND x.created_at >= NOW() - INTERVAL ? SECOND AND " + LEADERBOARD_FILTER
                    + " GROUP BY u.id ORDER BY value DESC, u.id LIMIT ?";
        }
        return users(sql, seconds, limit);
    }

    private static List<LeaderboardDTO.Entry> users(String sql, long seconds, int limit) throws SQLException {
        List<LeaderboardDTO.Entry> entries = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if (seconds > 0) statement.setLong(index++, seconds);
            statement.setInt(index, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    entries.add(new LeaderboardDTO.Entry(result.getLong("id"), result.getString("name"),
                            result.getString("avatar_url"), result.getLong("value")));
                }
            }
        }
        return ranked(entries);
    }

    static List<LeaderboardDTO.Entry> ranked(List<LeaderboardDTO.Entry> entries) {
        for (int i = 0; i < entries.size(); i++) {
            LeaderboardDTO.Entry entry = entries.get(i);
            boolean tie = i > 0 && entries.get(i - 1).getValue() == entry.getValue();
            entry.setRank(tie ? entries.get(i - 1).getRank() : i + 1);
        }
        return entries;
    }

    private static long count(Connection connection, String sql, long... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) statement.setLong(i + 1, values[i]);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    private static Integer nullableInt(ResultSet result, String column) throws SQLException {
        int value = result.getInt(column);
        return result.wasNull() ? null : value;
    }

    private static void setNullableInt(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) statement.setNull(index, Types.INTEGER);
        else statement.setInt(index, value);
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }
}
