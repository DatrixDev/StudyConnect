package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.database.DatabaseTime;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** MySQL cho {@link InsightStore}. Mốc thời gian so với cột MySQL tự ghi đều đi qua {@link DatabaseTime}. */
public class InsightDAO implements InsightStore {
    private static final int EXCERPT_CHARS = 400;

    /** Thao tác kiểm duyệt được coi là quyết định cuối cùng, theo thứ tự ưu tiên khi có nhiều thao tác. */
    private static final String DECISIVE = "'CONTENT_DELETE', 'CONTENT_HIDE', 'USER_RESTRICT', 'USER_WARN',"
            + " 'REPORT_DISMISS', 'REPORT_RESOLVE'";

    private static final String REVIEW_SELECT = "SELECT r.id, r.report_id, r.target_type, r.target_id, r.requested_by,"
            + " u.username AS requested_by_name, r.status, r.category, r.severity, r.confidence, r.summary,"
            + " r.explanation, r.suggested_action, r.signals_json, r.coverage, r.model, r.error_message, r.job_id,"
            + " r.created_at, r.completed_at, cr.status AS report_status, cr.resolved_at, ru.username AS resolver_name,"
            + " (SELECT CONCAT(a.action, '|', COALESCE(a.actor_name, ''))"
            + "    FROM moderation_actions a"
            + "   WHERE a.created_at >= r.created_at - INTERVAL 1 SECOND AND a.action IN (" + DECISIVE + ")"
            + "     AND (a.report_id = r.report_id OR (a.target_type = r.target_type AND a.target_id = r.target_id"
            + "          AND a.action IN ('CONTENT_DELETE', 'CONTENT_HIDE')))"
            + "   ORDER BY FIELD(a.action, " + DECISIVE + "), a.created_at DESC LIMIT 1) AS decision_info,"
            + " (SELECT a.created_at FROM moderation_actions a"
            + "   WHERE a.created_at >= r.created_at - INTERVAL 1 SECOND AND a.action IN (" + DECISIVE + ")"
            + "     AND (a.report_id = r.report_id OR (a.target_type = r.target_type AND a.target_id = r.target_id"
            + "          AND a.action IN ('CONTENT_DELETE', 'CONTENT_HIDE')))"
            + "   ORDER BY FIELD(a.action, " + DECISIVE + "), a.created_at DESC LIMIT 1) AS decision_at"
            + " FROM ai_moderation_reviews r"
            + " JOIN content_reports cr ON cr.id = r.report_id"
            + " LEFT JOIN users u ON u.id = r.requested_by"
            + " LEFT JOIN users ru ON ru.id = cr.resolved_by";

    private static final String REPORT_SELECT = "SELECT id, requested_by, requested_by_name, window_hours, status,"
            + " findings_json, finding_count, risk_level, content, model, error_message, job_id, created_at, completed_at"
            + " FROM ai_security_reports";

    // ------------------------------------------------------------------ bằng chứng kiểm duyệt

    @Override
    public Optional<ReportContext> report(long reportId) throws SQLException {
        String sql = "SELECT id, target_type, target_id, target_owner_id, reporter_id, reason, detail, status, created_at"
                + " FROM content_reports WHERE id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, reportId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                return Optional.of(new ReportContext(rows.getLong("id"), rows.getString("target_type"),
                        rows.getLong("target_id"), longOrNull(rows, "target_owner_id"), rows.getLong("reporter_id"),
                        rows.getString("reason"), rows.getString("detail"), rows.getString("status"),
                        time(rows, "created_at")));
            }
        }
    }

    @Override
    public ReportStats reportStats(String targetType, long targetId) throws SQLException {
        String sql = "SELECT reason, status, reporter_id FROM content_reports WHERE target_type = ? AND target_id = ?";
        int total = 0;
        int open = 0;
        Set<Long> reporters = new HashSet<>();
        Map<String, Integer> reasons = new LinkedHashMap<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, targetType);
            statement.setLong(2, targetId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    total++;
                    String status = rows.getString("status");
                    if ("PENDING".equals(status) || "IN_REVIEW".equals(status)) open++;
                    reporters.add(rows.getLong("reporter_id"));
                    reasons.merge(rows.getString("reason"), 1, Integer::sum);
                }
            }
        }
        return new ReportStats(total, open, reporters.size(), reasons);
    }

    @Override
    public Optional<OwnerProfile> owner(long userId) throws SQLException {
        // Không đọc email, mật khẩu hay ảnh đại diện: các trường này không cần cho kiểm duyệt.
        String sql = "SELECT id, username, full_name, status, created_at FROM users WHERE id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                return Optional.of(new OwnerProfile(rows.getLong("id"), rows.getString("username"),
                        rows.getString("full_name"), rows.getString("status"), time(rows, "created_at")));
            }
        }
    }

    @Override
    public OwnerActivity ownerActivity(long userId, String targetType, long targetId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            int[] posts = counts(connection, "SELECT SUM(created_at >= NOW() - INTERVAL 1 DAY),"
                    + " SUM(created_at >= NOW() - INTERVAL 7 DAY) FROM posts WHERE author_id = ?"
                    + " AND created_at >= NOW() - INTERVAL 7 DAY", userId, 2);
            int[] comments = counts(connection, "SELECT SUM(created_at >= NOW() - INTERVAL 1 DAY),"
                    + " SUM(created_at >= NOW() - INTERVAL 7 DAY) FROM comments WHERE author_id = ?"
                    + " AND created_at >= NOW() - INTERVAL 7 DAY", userId, 2);
            int duplicates = 0;
            if ("POST".equals(targetType) || "COMMENT".equals(targetType)) {
                String table = "POST".equals(targetType) ? "posts" : "comments";
                String sql = "SELECT COUNT(*) FROM " + table + " other JOIN " + table + " target ON target.id = ?"
                        + " WHERE other.author_id = ? AND other.id <> target.id AND other.content = target.content"
                        + " AND other.created_at >= NOW() - INTERVAL 7 DAY";
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setLong(1, targetId);
                    statement.setLong(2, userId);
                    try (ResultSet rows = statement.executeQuery()) {
                        duplicates = rows.next() ? rows.getInt(1) : 0;
                    }
                }
            }
            int[] history = counts(connection, "SELECT SUM(action = 'USER_WARN'), SUM(action = 'USER_RESTRICT'),"
                    + " SUM(action IN ('CONTENT_HIDE', 'CONTENT_DELETE')) FROM moderation_actions"
                    + " WHERE target_user_id = ?", userId, 3);
            int[] active = counts(connection, "SELECT COUNT(*) FROM user_restrictions WHERE user_id = ?"
                    + " AND status = 'ACTIVE' AND (expires_at IS NULL OR expires_at > NOW())", userId, 1);
            int[] reports = counts(connection, "SELECT COUNT(*), COUNT(DISTINCT reporter_id) FROM content_reports"
                    + " WHERE target_owner_id = ? AND created_at >= NOW() - INTERVAL 90 DAY", userId, 2);
            return new OwnerActivity(posts[0], comments[0], posts[1], comments[1], duplicates, history[0], history[1],
                    history[2], active[0], reports[0], reports[1]);
        }
    }

    @Override
    public Optional<ContentSnapshot> content(String targetType, long targetId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            switch (targetType) {
                case "POST" -> {
                    try (PreparedStatement statement = connection.prepareStatement("SELECT title, content, subject,"
                            + " attachment_url, status, created_at FROM posts WHERE id = ?")) {
                        statement.setLong(1, targetId);
                        try (ResultSet rows = statement.executeQuery()) {
                            if (!rows.next()) return Optional.empty();
                            String attachment = rows.getString("attachment_url");
                            return Optional.of(new ContentSnapshot(rows.getString("title"), rows.getString("content"),
                                    rows.getString("subject"), null, null, null, null,
                                    attachment != null && !attachment.isBlank(), rows.getString("status"),
                                    time(rows, "created_at"), null, false));
                        }
                    }
                }
                case "COMMENT" -> {
                    try (PreparedStatement statement = connection.prepareStatement("SELECT c.content, c.status,"
                            + " c.created_at, p.title AS post_title FROM comments c LEFT JOIN posts p ON p.id = c.post_id"
                            + " WHERE c.id = ?")) {
                        statement.setLong(1, targetId);
                        try (ResultSet rows = statement.executeQuery()) {
                            if (!rows.next()) return Optional.empty();
                            return Optional.of(new ContentSnapshot(null, rows.getString("content"), null, null, null,
                                    null, null, false, rows.getString("status"), time(rows, "created_at"),
                                    rows.getString("post_title"), false));
                        }
                    }
                }
                case "DOCUMENT" -> {
                    try (PreparedStatement statement = connection.prepareStatement("SELECT d.title, d.description,"
                            + " d.subject, d.original_name, d.extension, d.file_kind, d.size_bytes, d.status, d.created_at,"
                            + " EXISTS (SELECT 1 FROM ai_document_index i WHERE i.source_type = 'document'"
                            + "   AND i.source_id = d.id AND i.status = 'INDEXED') AS indexed"
                            + " FROM documents d WHERE d.id = ?")) {
                        statement.setLong(1, targetId);
                        try (ResultSet rows = statement.executeQuery()) {
                            if (!rows.next()) return Optional.empty();
                            return Optional.of(new ContentSnapshot(rows.getString("title"),
                                    rows.getString("description"), rows.getString("subject"),
                                    rows.getString("original_name"), rows.getString("extension"),
                                    rows.getString("file_kind"), longOrNull(rows, "size_bytes"), true,
                                    rows.getString("status"), time(rows, "created_at"), null,
                                    rows.getBoolean("indexed")));
                        }
                    }
                }
                case "USER" -> {
                    try (PreparedStatement statement = connection.prepareStatement("SELECT username, full_name,"
                            + " status, created_at FROM users WHERE id = ?")) {
                        statement.setLong(1, targetId);
                        try (ResultSet rows = statement.executeQuery()) {
                            if (!rows.next()) return Optional.empty();
                            return Optional.of(new ContentSnapshot(rows.getString("username"),
                                    rows.getString("full_name"), null, null, null, null, null, false,
                                    rows.getString("status"), time(rows, "created_at"), null, false));
                        }
                    }
                }
                default -> {
                    return Optional.empty();
                }
            }
        }
    }

    @Override
    public List<OwnerItem> recentItems(long userId, int limit) throws SQLException {
        int safe = Math.max(1, Math.min(limit, 20));
        String sql = "(SELECT 'POST' AS kind, id, title, LEFT(content, " + EXCERPT_CHARS + ") AS excerpt, status,"
                + " created_at FROM posts WHERE author_id = ? ORDER BY created_at DESC LIMIT " + safe + ")"
                + " UNION ALL (SELECT 'COMMENT', id, NULL, LEFT(content, " + EXCERPT_CHARS + "), status, created_at"
                + " FROM comments WHERE author_id = ? ORDER BY created_at DESC LIMIT " + safe + ")"
                + " ORDER BY created_at DESC LIMIT " + safe;
        List<OwnerItem> items = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(new OwnerItem(rows.getString("kind"), rows.getLong("id"), rows.getString("title"),
                            rows.getString("excerpt"), rows.getString("status"), time(rows, "created_at")));
                }
            }
        }
        return items;
    }

    // ------------------------------------------------------------------ đề xuất kiểm duyệt

    @Override
    public long createReview(NewReview review) throws SQLException {
        String sql = "INSERT INTO ai_moderation_reviews (report_id, target_type, target_id, requested_by, signals_json)"
                + " VALUES (?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, review.reportId());
            statement.setString(2, review.targetType());
            statement.setLong(3, review.targetId());
            statement.setLong(4, review.requestedBy());
            statement.setString(5, review.signalsJson());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không nhận được mã đề xuất kiểm duyệt");
                return keys.getLong(1);
            }
        }
    }

    @Override
    public void attachReviewJob(long reviewId, long jobId) throws SQLException {
        update("UPDATE ai_moderation_reviews SET job_id = ? WHERE id = ?", jobId, reviewId);
    }

    @Override
    public boolean finishReview(long reviewId, String status, ReviewResult result, String errorMessage)
            throws SQLException {
        String sql = "UPDATE ai_moderation_reviews SET status = ?, category = ?, severity = ?, confidence = ?,"
                + " summary = ?, explanation = ?, suggested_action = ?, coverage = ?, model = ?, error_message = ?,"
                + " completed_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND status = 'PENDING'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setString(2, result == null ? null : result.category());
            statement.setString(3, result == null ? null : result.severity());
            if (result == null || result.confidence() == null) statement.setNull(4, Types.TINYINT);
            else statement.setInt(4, result.confidence());
            statement.setString(5, result == null ? null : result.summary());
            statement.setString(6, result == null ? null : result.explanation());
            statement.setString(7, result == null ? null : result.suggestedAction());
            statement.setString(8, result == null ? null : result.coverage());
            statement.setString(9, result == null ? null : result.model());
            statement.setString(10, truncate(errorMessage, 500));
            statement.setLong(11, reviewId);
            return statement.executeUpdate() == 1;
        }
    }

    @Override
    public Optional<Review> review(long reviewId) throws SQLException {
        List<Review> rows = reviews(REVIEW_SELECT + " WHERE r.id = ?", reviewId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<Review> reviewsForReport(long reportId, int limit) throws SQLException {
        return reviews(REVIEW_SELECT + " WHERE r.report_id = ? ORDER BY r.created_at DESC, r.id DESC LIMIT "
                + Math.max(1, Math.min(limit, 100)), reportId);
    }

    @Override
    public List<Review> recentReviews(int limit) throws SQLException {
        return reviews(REVIEW_SELECT + " ORDER BY r.created_at DESC, r.id DESC LIMIT " + Math.max(1, Math.min(limit, 1000)));
    }

    @Override
    public boolean hasPendingReview(long reportId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM ai_moderation_reviews WHERE report_id = ? AND status = 'PENDING' LIMIT 1")) {
            statement.setLong(1, reportId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    @Override
    public int countReviewsSince(long userId, long sinceMillis) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM ai_moderation_reviews"
                     + " WHERE requested_by = ? AND created_at >= " + DatabaseTime.MOMENT)) {
            statement.setLong(1, userId);
            statement.setLong(2, DatabaseTime.agoMicros(sinceMillis));
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getInt(1) : 0;
            }
        }
    }

    private List<Review> reviews(String sql, Object... parameters) throws SQLException {
        List<Review> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(review(rows));
            }
        }
        return result;
    }

    private static Review review(ResultSet rows) throws SQLException {
        return new Review(rows.getLong("id"), rows.getLong("report_id"), rows.getString("target_type"),
                rows.getLong("target_id"), longOrNull(rows, "requested_by"), rows.getString("requested_by_name"),
                rows.getString("status"), rows.getString("category"), rows.getString("severity"),
                intOrNull(rows, "confidence"), rows.getString("summary"), rows.getString("explanation"),
                rows.getString("suggested_action"), rows.getString("signals_json"), rows.getString("coverage"),
                rows.getString("model"), rows.getString("error_message"), longOrNull(rows, "job_id"),
                time(rows, "created_at"), timeOrNull(rows, "completed_at"), decision(rows));
    }

    /**
     * Quyết định chỉ có khi báo cáo đã đóng. Ưu tiên thao tác mạnh nhất ghi sau thời điểm yêu cầu đề xuất; báo cáo được
     * đóng gián tiếp (nội dung bị ẩn qua báo cáo khác) vẫn khớp nhờ điều kiện cùng nội dung.
     */
    static Decision decision(ResultSet rows) throws SQLException {
        String reportStatus = rows.getString("report_status");
        if (!"RESOLVED".equals(reportStatus) && !"DISMISSED".equals(reportStatus)) return null;
        String info = rows.getString("decision_info");
        if (info != null) {
            int bar = info.indexOf('|');
            String action = bar < 0 ? info : info.substring(0, bar);
            String actor = bar < 0 ? "" : info.substring(bar + 1);
            String decision = switch (action) {
                case "CONTENT_DELETE" -> "DELETE";
                case "CONTENT_HIDE" -> "HIDE";
                case "USER_RESTRICT" -> "RESTRICT";
                case "USER_WARN" -> "WARN";
                case "REPORT_DISMISS" -> "DISMISS";
                default -> "RESOLVE";
            };
            return new Decision(decision, actor.isBlank() ? null : actor, timeOrNull(rows, "decision_at"));
        }
        return new Decision("DISMISSED".equals(reportStatus) ? "DISMISS" : "RESOLVE", rows.getString("resolver_name"),
                timeOrNull(rows, "resolved_at"));
    }

    // ------------------------------------------------------------------ phân tích bảo mật

    @Override
    public List<EventCount> eventCounts(long sinceMillis) throws SQLException {
        String sql = "SELECT event_type, severity, COUNT(*) AS total, MAX(created_at) AS last_at FROM security_events"
                + " WHERE created_at >= " + DatabaseTime.MOMENT + " GROUP BY event_type, severity"
                + " ORDER BY total DESC, event_type";
        List<EventCount> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, DatabaseTime.agoMicros(sinceMillis));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new EventCount(rows.getString("event_type"), rows.getString("severity"),
                            rows.getInt("total"), time(rows, "last_at")));
                }
            }
        }
        return result;
    }

    @Override
    public List<SourceCount> eventsByIp(List<String> eventTypes, long sinceMillis, int minimum) throws SQLException {
        return grouped("source_ip", "COALESCE(login_name, CONCAT('#', user_id))", eventTypes, sinceMillis, minimum);
    }

    @Override
    public List<SourceCount> eventsByLogin(List<String> eventTypes, long sinceMillis, int minimum) throws SQLException {
        return grouped("login_name", "source_ip", eventTypes, sinceMillis, minimum);
    }

    @Override
    public List<SourceCount> eventsByUser(List<String> eventTypes, long sinceMillis, int minimum) throws SQLException {
        return grouped("CAST(user_id AS CHAR)", "source_ip", eventTypes, sinceMillis, minimum);
    }

    private List<SourceCount> grouped(String key, String other, List<String> eventTypes, long sinceMillis, int minimum)
            throws SQLException {
        if (eventTypes.isEmpty()) return List.of();
        String sql = "SELECT " + key + " AS group_key, COUNT(*) AS total, COUNT(DISTINCT " + other + ") AS others,"
                + " MIN(created_at) AS first_at, MAX(created_at) AS last_at FROM security_events"
                + " WHERE event_type IN (" + placeholders(eventTypes.size()) + ") AND created_at >= " + DatabaseTime.MOMENT
                + " AND " + key + " IS NOT NULL GROUP BY group_key HAVING total >= ? ORDER BY total DESC LIMIT 50";
        List<SourceCount> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (String type : eventTypes) statement.setString(index++, type);
            statement.setLong(index++, DatabaseTime.agoMicros(sinceMillis));
            statement.setInt(index, Math.max(1, minimum));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new SourceCount(rows.getString("group_key"), rows.getInt("total"), rows.getInt("others"),
                            time(rows, "first_at"), time(rows, "last_at")));
                }
            }
        }
        return result;
    }

    @Override
    public List<SourceCount> successAfterFailures(long sinceMillis, int minimumFailures) throws SQLException {
        String sql = "SELECT s.source_ip, s.login_name, COUNT(DISTINCT f.id) AS failures, MIN(f.created_at) AS first_at,"
                + " MAX(s.created_at) AS last_at FROM security_events s"
                + " JOIN security_events f ON f.event_type = 'LOGIN_FAILED' AND f.source_ip = s.source_ip"
                + "  AND f.login_name = s.login_name AND f.created_at <= s.created_at"
                + "  AND f.created_at >= s.created_at - INTERVAL 1 HOUR"
                + " WHERE s.event_type = 'LOGIN_SUCCEEDED' AND s.created_at >= " + DatabaseTime.MOMENT
                + " AND s.source_ip IS NOT NULL AND s.login_name IS NOT NULL"
                + " GROUP BY s.source_ip, s.login_name HAVING failures >= ? ORDER BY failures DESC LIMIT 50";
        List<SourceCount> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, DatabaseTime.agoMicros(sinceMillis));
            statement.setInt(2, Math.max(1, minimumFailures));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new SourceCount(rows.getString("source_ip") + " → " + rows.getString("login_name"),
                            rows.getInt("failures"), 1, time(rows, "first_at"), time(rows, "last_at")));
                }
            }
        }
        return result;
    }

    @Override
    public List<NewIpLogin> adminLoginsFromNewIp(long sinceMillis, int lookbackDays) throws SQLException {
        String sql = "SELECT s.user_id, s.login_name, s.source_ip, MIN(s.created_at) AS first_at FROM security_events s"
                + " WHERE s.event_type = 'LOGIN_SUCCEEDED' AND s.created_at >= " + DatabaseTime.MOMENT
                + " AND s.user_id IS NOT NULL AND s.source_ip IS NOT NULL"
                + " AND EXISTS (SELECT 1 FROM user_roles ur JOIN role_permissions rp ON rp.role_id = ur.role_id"
                + "   JOIN permissions p ON p.id = rp.permission_id"
                + "   WHERE ur.user_id = s.user_id AND p.category IN ('ADMIN', 'SYSTEM'))"
                + " AND EXISTS (SELECT 1 FROM security_events older WHERE older.event_type = 'LOGIN_SUCCEEDED'"
                + "   AND older.user_id = s.user_id AND older.created_at < " + DatabaseTime.MOMENT
                + "   AND older.created_at >= " + DatabaseTime.MOMENT + " - INTERVAL ? DAY)"
                + " AND NOT EXISTS (SELECT 1 FROM security_events seen WHERE seen.event_type = 'LOGIN_SUCCEEDED'"
                + "   AND seen.user_id = s.user_id AND seen.source_ip = s.source_ip"
                + "   AND seen.created_at < " + DatabaseTime.MOMENT
                + "   AND seen.created_at >= " + DatabaseTime.MOMENT + " - INTERVAL ? DAY)"
                + " GROUP BY s.user_id, s.login_name, s.source_ip ORDER BY first_at DESC LIMIT 50";
        long ago = DatabaseTime.agoMicros(sinceMillis);
        List<NewIpLogin> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, ago);
            statement.setLong(2, ago);
            statement.setLong(3, ago);
            statement.setInt(4, lookbackDays);
            statement.setLong(5, ago);
            statement.setLong(6, ago);
            statement.setInt(7, lookbackDays);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new NewIpLogin(rows.getLong("user_id"), rows.getString("login_name"),
                            rows.getString("source_ip"), time(rows, "first_at")));
                }
            }
        }
        return result;
    }

    @Override
    public List<EventRow> events(List<String> eventTypes, long sinceMillis, int limit) throws SQLException {
        if (eventTypes.isEmpty()) return List.of();
        String sql = "SELECT event_type, severity, user_id, login_name, source_ip, detail, created_at FROM security_events"
                + " WHERE event_type IN (" + placeholders(eventTypes.size()) + ") AND created_at >= " + DatabaseTime.MOMENT
                + " ORDER BY created_at DESC LIMIT " + Math.max(1, Math.min(limit, 200));
        List<EventRow> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (String type : eventTypes) statement.setString(index++, type);
            statement.setLong(index, DatabaseTime.agoMicros(sinceMillis));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new EventRow(rows.getString("event_type"), rows.getString("severity"),
                            longOrNull(rows, "user_id"), rows.getString("login_name"), rows.getString("source_ip"),
                            rows.getString("detail"), time(rows, "created_at")));
                }
            }
        }
        return result;
    }

    @Override
    public long createSecurityReport(NewSecurityReport report) throws SQLException {
        String sql = "INSERT INTO ai_security_reports (requested_by, requested_by_name, window_hours, findings_json,"
                + " finding_count) VALUES (?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            if (report.requestedBy() == null) statement.setNull(1, Types.BIGINT);
            else statement.setLong(1, report.requestedBy());
            statement.setString(2, truncate(report.requestedByName(), 100));
            statement.setInt(3, report.windowHours());
            statement.setString(4, report.findingsJson());
            statement.setInt(5, report.findingCount());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không nhận được mã báo cáo bảo mật");
                return keys.getLong(1);
            }
        }
    }

    @Override
    public void attachSecurityJob(long reportId, long jobId) throws SQLException {
        update("UPDATE ai_security_reports SET job_id = ? WHERE id = ?", jobId, reportId);
    }

    @Override
    public boolean finishSecurityReport(long reportId, String status, String riskLevel, String content, String model,
                                        String errorMessage) throws SQLException {
        String sql = "UPDATE ai_security_reports SET status = ?, risk_level = ?, content = ?, model = ?, error_message = ?,"
                + " completed_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND status = 'PENDING'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setString(2, riskLevel);
            statement.setString(3, content);
            statement.setString(4, truncate(model, 120));
            statement.setString(5, truncate(errorMessage, 500));
            statement.setLong(6, reportId);
            return statement.executeUpdate() == 1;
        }
    }

    @Override
    public Optional<SecurityReport> securityReport(long reportId) throws SQLException {
        List<SecurityReport> rows = securityReports(REPORT_SELECT + " WHERE id = ?", reportId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<SecurityReport> securityReports(int limit) throws SQLException {
        return securityReports(REPORT_SELECT + " ORDER BY created_at DESC, id DESC LIMIT "
                + Math.max(1, Math.min(limit, 500)));
    }

    private List<SecurityReport> securityReports(String sql, Object... parameters) throws SQLException {
        List<SecurityReport> result = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new SecurityReport(rows.getLong("id"), longOrNull(rows, "requested_by"),
                            rows.getString("requested_by_name"), rows.getInt("window_hours"), rows.getString("status"),
                            rows.getString("findings_json"), rows.getInt("finding_count"), rows.getString("risk_level"),
                            rows.getString("content"), rows.getString("model"), rows.getString("error_message"),
                            longOrNull(rows, "job_id"), time(rows, "created_at"), timeOrNull(rows, "completed_at")));
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ chung

    @Override
    public int failInterrupted(String message, long createdBeforeMillis) throws SQLException {
        long ago = DatabaseTime.agoMicros(createdBeforeMillis);
        int changed = 0;
        try (Connection connection = DatabaseConnection.getConnection()) {
            for (String table : new String[]{"ai_moderation_reviews", "ai_security_reports"}) {
                try (PreparedStatement statement = connection.prepareStatement("UPDATE " + table
                        + " SET status = 'FAILED', error_message = ?, completed_at = CURRENT_TIMESTAMP(3)"
                        + " WHERE status = 'PENDING' AND created_at < " + DatabaseTime.MOMENT)) {
                    statement.setString(1, truncate(message, 500));
                    statement.setLong(2, ago);
                    changed += statement.executeUpdate();
                }
            }
        }
        return changed;
    }

    @Override
    public LearningTotals learningTotals() throws SQLException {
        String sql = "SELECT (SELECT COUNT(*) FROM ai_summaries WHERE status = 'READY'),"
                + " (SELECT COUNT(*) FROM quiz_sets WHERE status = 'READY'),"
                + " (SELECT COUNT(*) FROM quiz_questions q JOIN quiz_sets s ON s.id = q.quiz_id WHERE s.status = 'READY'),"
                + " (SELECT COUNT(*) FROM flashcard_decks WHERE status = 'READY'),"
                + " (SELECT COUNT(*) FROM flashcards),"
                + " (SELECT COUNT(*) FROM quiz_attempts WHERE status = 'SUBMITTED'),"
                + " (SELECT COUNT(*) FROM flashcard_reviews)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            rows.next();
            return new LearningTotals(rows.getInt(1), rows.getInt(2), rows.getInt(3), rows.getInt(4), rows.getInt(5),
                    rows.getInt(6), rows.getInt(7));
        }
    }

    // ------------------------------------------------------------------ tiện ích

    private static int[] counts(Connection connection, String sql, long id, int columns) throws SQLException {
        int[] values = new int[columns];
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                if (rows.next()) {
                    for (int i = 0; i < columns; i++) values[i] = rows.getInt(i + 1);
                }
            }
        }
        return values;
    }

    private static void update(String sql, long first, long second) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, first);
            statement.setLong(2, second);
            statement.executeUpdate();
        }
    }

    private static String placeholders(int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static long time(ResultSet rows, String column) throws SQLException {
        Timestamp value = rows.getTimestamp(column);
        return value == null ? 0 : value.getTime();
    }

    private static Long timeOrNull(ResultSet rows, String column) throws SQLException {
        Timestamp value = rows.getTimestamp(column);
        return value == null ? null : value.getTime();
    }

    private static Long longOrNull(ResultSet rows, String column) throws SQLException {
        long value = rows.getLong(column);
        return rows.wasNull() ? null : value;
    }

    private static Integer intOrNull(ResultSet rows, String column) throws SQLException {
        int value = rows.getInt(column);
        return rows.wasNull() ? null : value;
    }
}
