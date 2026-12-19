package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.database.DatabaseTime;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Hàng đợi yêu cầu AI, thống kê sử dụng và trạng thái lập chỉ mục trong MySQL (V13).
 * Dùng cú pháp {@code INSERT ... AS incoming ON DUPLICATE KEY UPDATE} (MySQL >= 8.0.19) như V12.
 */
public class AiJobDAO implements AiJobStore {
    private static final String JOB_COLUMNS = "SELECT j.id, j.correlation_id, j.user_id, u.username, j.kind, j.status,"
            + " j.conversation_id, j.message_id, j.target_type, j.target_id, j.attempts, j.error_code, j.error_message,"
            + " j.created_at, j.started_at, j.finished_at, j.latency_ms"
            + " FROM ai_jobs j LEFT JOIN users u ON u.id = j.user_id";

    @Override
    public long create(NewJob job) throws SQLException {
        String sql = "INSERT INTO ai_jobs (correlation_id, user_id, kind, conversation_id, message_id, target_type,"
                + " target_id) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, job.correlationId());
            setLong(statement, 2, job.userId());
            statement.setString(3, job.kind());
            setLong(statement, 4, job.conversationId());
            setLong(statement, 5, job.messageId());
            statement.setString(6, job.targetType());
            setLong(statement, 7, job.targetId());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không tạo được yêu cầu AI");
                return keys.getLong(1);
            }
        }
    }

    @Override
    public void markRunning(long id) throws SQLException {
        update("UPDATE ai_jobs SET status = 'RUNNING', started_at = CURRENT_TIMESTAMP(3)"
                + " WHERE id = ? AND status = 'QUEUED'", id);
    }

    @Override
    public void finish(long id, String status, int attempts, String errorCode, String errorMessage, Long latencyMs)
            throws SQLException {
        String sql = "UPDATE ai_jobs SET status = ?, attempts = ?, error_code = ?, error_message = ?, latency_ms = ?,"
                + " finished_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND status IN ('QUEUED', 'RUNNING')";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setInt(2, Math.min(255, Math.max(0, attempts)));
            statement.setString(3, errorCode);
            statement.setString(4, truncate(errorMessage, 500));
            if (latencyMs == null) statement.setNull(5, Types.INTEGER);
            else statement.setLong(5, Math.min(latencyMs, 4_000_000_000L));
            statement.setLong(6, id);
            statement.executeUpdate();
        }
    }

    @Override
    public Optional<Job> find(long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(JOB_COLUMNS + " WHERE j.id = ?")) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(job(result)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Job> activeForConversation(long conversationId) throws SQLException {
        return jobs(JOB_COLUMNS + " WHERE j.conversation_id = ? AND j.status IN ('QUEUED', 'RUNNING')", conversationId);
    }

    @Override
    public int failInterrupted(String message, long createdBeforeMillis) throws SQLException {
        long ago = com.studyconnect.server.model.database.DatabaseTime.agoMicros(createdBeforeMillis);
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE ai_jobs SET status = 'FAILED', error_code = 'INTERRUPTED', error_message = ?,"
                             + " finished_at = CURRENT_TIMESTAMP(3) WHERE status IN ('QUEUED', 'RUNNING')"
                             + " AND created_at < " + com.studyconnect.server.model.database.DatabaseTime.MOMENT)) {
            statement.setString(1, truncate(message, 500));
            statement.setLong(2, ago);
            int changed = statement.executeUpdate();
            try (PreparedStatement index = connection.prepareStatement(
                    "UPDATE ai_document_index SET status = 'FAILED', error_message = ?"
                            + " WHERE status IN ('PENDING', 'INDEXING') AND updated_at < "
                            + com.studyconnect.server.model.database.DatabaseTime.MOMENT)) {
                index.setString(1, truncate(message, 500));
                index.setLong(2, ago);
                index.executeUpdate();
            }
            return changed;
        }
    }

    @Override
    public int usageOn(long userId, LocalDate day) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COALESCE(SUM(requests), 0) FROM ai_usage WHERE user_id = ? AND usage_date = ?")) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(day));
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    @Override
    public void recordRequest(long userId, LocalDate day, String kind) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO ai_usage (user_id, usage_date, kind, requests) VALUES (?, ?, ?, 1)"
                             + " ON DUPLICATE KEY UPDATE requests = requests + 1")) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(day));
            statement.setString(3, kind);
            statement.executeUpdate();
        }
    }

    @Override
    public void recordOutcome(long userId, LocalDate day, String kind, String outcome, long latencyMs)
            throws SQLException {
        String column = switch (outcome) {
            case OUTCOME_SUCCEEDED -> "succeeded";
            case OUTCOME_CANCELLED -> "cancelled";
            default -> "failed";
        };
        // Tên cột lấy từ danh sách cố định ở trên, không từ dữ liệu người dùng.
        String sql = "INSERT INTO ai_usage (user_id, usage_date, kind, " + column + ", total_latency_ms)"
                + " VALUES (?, ?, ?, 1, ?) AS incoming ON DUPLICATE KEY UPDATE "
                + column + " = ai_usage." + column + " + 1,"
                + " total_latency_ms = ai_usage.total_latency_ms + incoming.total_latency_ms";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(day));
            statement.setString(3, kind);
            statement.setLong(4, Math.max(0, latencyMs));
            statement.executeUpdate();
        }
    }

    @Override
    public List<Job> recent(int limit) throws SQLException {
        return jobs(JOB_COLUMNS + " ORDER BY j.id DESC LIMIT ?", limit);
    }

    @Override
    public List<JobSummary> summarySince(long sinceMillis) throws SQLException {
        String sql = "SELECT kind, SUM(status = 'QUEUED'), SUM(status = 'RUNNING'), SUM(status = 'COMPLETED'),"
                + " SUM(status = 'FAILED'), SUM(status = 'CANCELLED'),"
                + " COALESCE(AVG(CASE WHEN status = 'COMPLETED' THEN latency_ms END), 0)"
                + " FROM ai_jobs WHERE created_at >= " + DatabaseTime.MOMENT + " GROUP BY kind ORDER BY kind";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            // Mốc theo đồng hồ MySQL: không lệch khi múi giờ trong db.url khác múi giờ phiên MySQL.
            statement.setLong(1, DatabaseTime.agoMicros(sinceMillis));
            List<JobSummary> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new JobSummary(rows.getString(1), rows.getInt(2), rows.getInt(3), rows.getInt(4),
                            rows.getInt(5), rows.getInt(6), Math.round(rows.getDouble(7))));
                }
            }
            return result;
        }
    }

    @Override
    public List<UserUsage> usageByUser(LocalDate from, int limit) throws SQLException {
        String sql = "SELECT a.user_id, u.username, SUM(a.requests), SUM(a.succeeded), SUM(a.failed), SUM(a.cancelled),"
                + " COALESCE(SUM(a.total_latency_ms) / NULLIF(SUM(a.succeeded) + SUM(a.failed) + SUM(a.cancelled), 0), 0)"
                + " FROM ai_usage a JOIN users u ON u.id = a.user_id WHERE a.usage_date >= ?"
                + " GROUP BY a.user_id, u.username ORDER BY SUM(a.requests) DESC, a.user_id LIMIT ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setDate(1, Date.valueOf(from));
            statement.setInt(2, limit);
            List<UserUsage> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new UserUsage(rows.getLong(1), rows.getString(2), rows.getInt(3), rows.getInt(4),
                            rows.getInt(5), rows.getInt(6), Math.round(rows.getDouble(7))));
                }
            }
            return result;
        }
    }

    @Override
    public void upsertIndex(String sourceType, long sourceId, String status, IndexResult result, String errorMessage)
            throws SQLException {
        boolean started = INDEX_PENDING.equals(status);
        boolean indexed = INDEX_INDEXED.equals(status);
        String sql = "INSERT INTO ai_document_index (source_type, source_id, status, chunks, pages, ocr_pages,"
                + " characters, attempts, error_message, indexed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS incoming"
                + " ON DUPLICATE KEY UPDATE status = incoming.status,"
                + " chunks = COALESCE(incoming.chunks, ai_document_index.chunks),"
                + " pages = COALESCE(incoming.pages, ai_document_index.pages),"
                + " ocr_pages = COALESCE(incoming.ocr_pages, ai_document_index.ocr_pages),"
                + " characters = COALESCE(incoming.characters, ai_document_index.characters),"
                + " attempts = ai_document_index.attempts + incoming.attempts,"
                + " error_message = incoming.error_message,"
                + " indexed_at = COALESCE(incoming.indexed_at, ai_document_index.indexed_at),"
                + " requested_at = IF(incoming.attempts > 0, CURRENT_TIMESTAMP(3), ai_document_index.requested_at),"
                + " updated_at = CURRENT_TIMESTAMP(3)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, sourceType);
            statement.setLong(2, sourceId);
            statement.setString(3, status);
            setInt(statement, 4, result == null ? null : result.chunks());
            setInt(statement, 5, result == null ? null : result.pages());
            setInt(statement, 6, result == null ? null : result.ocrPages());
            setInt(statement, 7, result == null ? null : result.characters());
            statement.setInt(8, started ? 1 : 0);
            statement.setString(9, truncate(errorMessage, 500));
            if (indexed) statement.setTimestamp(10, new Timestamp(System.currentTimeMillis()));
            else statement.setNull(10, Types.TIMESTAMP);
            statement.executeUpdate();
        }
    }

    @Override
    public Optional<IndexState> indexState(String sourceType, long sourceId) throws SQLException {
        String sql = "SELECT source_type, source_id, status, chunks, pages, ocr_pages, characters, attempts,"
                + " error_message, indexed_at, updated_at FROM ai_document_index WHERE source_type = ? AND source_id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, sourceType);
            statement.setLong(2, sourceId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                Timestamp indexedAt = result.getTimestamp("indexed_at");
                return Optional.of(new IndexState(result.getString("source_type"), result.getLong("source_id"),
                        result.getString("status"), intOrNull(result, "chunks"), intOrNull(result, "pages"),
                        intOrNull(result, "ocr_pages"), intOrNull(result, "characters"), result.getInt("attempts"),
                        result.getString("error_message"), indexedAt == null ? null : indexedAt.getTime(),
                        result.getTimestamp("updated_at").getTime()));
            }
        }
    }

    @Override
    public IndexSummary indexSummary() throws SQLException {
        String sql = "SELECT SUM(status = 'PENDING'), SUM(status = 'INDEXING'), SUM(status = 'INDEXED'),"
                + " SUM(status = 'FAILED'), SUM(status = 'REMOVED'),"
                + " COALESCE(SUM(CASE WHEN status = 'INDEXED' THEN chunks END), 0),"
                + " COALESCE(SUM(CASE WHEN status = 'INDEXED' THEN ocr_pages END), 0) FROM ai_document_index";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            if (!result.next()) return new IndexSummary(0, 0, 0, 0, 0, 0, 0);
            return new IndexSummary(result.getInt(1), result.getInt(2), result.getInt(3), result.getInt(4),
                    result.getInt(5), result.getLong(6), result.getLong(7));
        }
    }

    @Override
    public List<Long> documentsNeedingIndex(int limit) throws SQLException {
        String sql = "SELECT d.id FROM documents d LEFT JOIN ai_document_index i"
                + " ON i.source_type = 'document' AND i.source_id = d.id"
                + " WHERE d.status = 'ACTIVE' AND (i.status IS NULL OR i.status IN ('FAILED', 'REMOVED'))"
                + " ORDER BY d.id LIMIT ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            List<Long> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(rows.getLong(1));
            }
            return result;
        }
    }

    private void update(String sql, long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
    }

    private List<Job> jobs(String sql, long parameter) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, parameter);
            List<Job> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(job(rows));
            }
            return result;
        }
    }

    private static Job job(ResultSet result) throws SQLException {
        return new Job(result.getLong("id"), result.getString("correlation_id"), longOrNull(result, "user_id"),
                result.getString("username"), result.getString("kind"), result.getString("status"),
                longOrNull(result, "conversation_id"), longOrNull(result, "message_id"),
                result.getString("target_type"), longOrNull(result, "target_id"), result.getInt("attempts"),
                result.getString("error_code"), result.getString("error_message"),
                result.getTimestamp("created_at").getTime(), time(result, "started_at"), time(result, "finished_at"),
                longOrNull(result, "latency_ms"));
    }

    static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() > max ? value.substring(0, max - 1) + "…" : value;
    }

    private static Long time(ResultSet result, String column) throws SQLException {
        Timestamp timestamp = result.getTimestamp(column);
        return timestamp == null ? null : timestamp.getTime();
    }

    private static Long longOrNull(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private static Integer intOrNull(ResultSet result, String column) throws SQLException {
        int value = result.getInt(column);
        return result.wasNull() ? null : value;
    }

    private static void setLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) statement.setNull(index, Types.BIGINT);
        else statement.setLong(index, value);
    }

    private static void setInt(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) statement.setNull(index, Types.INTEGER);
        else statement.setInt(index, Math.max(0, value));
    }
}
