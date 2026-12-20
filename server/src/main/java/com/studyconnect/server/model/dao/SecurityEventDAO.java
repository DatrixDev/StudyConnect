package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/** Bảng security_events (V10). */
public class SecurityEventDAO {

    public record Entry(String eventType, String severity, Long userId, String loginName, String sourceIp,
                        String detail) {
    }

    public record Row(long id, String eventType, String severity, Long userId, String loginName, String sourceIp,
                      String detail, long createdAt) {
    }

    public void insert(Entry entry) throws SQLException {
        String sql = """
                INSERT INTO security_events (event_type, severity, user_id, login_name, source_ip, detail)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entry.eventType());
            statement.setString(2, entry.severity());
            if (entry.userId() == null) statement.setNull(3, Types.BIGINT);
            else statement.setLong(3, entry.userId());
            statement.setString(4, entry.loginName());
            statement.setString(5, entry.sourceIp());
            statement.setString(6, entry.detail());
            statement.executeUpdate();
        }
    }

    /**
     * Tìm phía Server cho Trung tâm bảo mật: chữ cần tìm (loại, tài khoản, IP, chi tiết), từ thời điểm
     * {@code sinceMillis} (0 = mọi lúc), mức độ (null = mọi mức). Dùng LIKE có tham số, không ghép chuỗi SQL.
     */
    public List<Row> search(String text, long sinceMillis, String severity, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT id, event_type, severity, user_id, login_name, source_ip, detail, created_at "
                        + "FROM security_events WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        if (sinceMillis > 0) {
            sql.append(" AND created_at >= ?");
            parameters.add(new Timestamp(sinceMillis));
        }
        if (severity != null && !severity.isBlank()) {
            sql.append(" AND severity = ?");
            parameters.add(severity);
        }
        if (text != null && !text.isBlank()) {
            String like = "%" + escapeLike(text.trim()) + "%";
            sql.append(" AND (event_type LIKE ? OR login_name LIKE ? OR source_ip LIKE ? OR detail LIKE ?)");
            for (int i = 0; i < 4; i++) parameters.add(like);
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        parameters.add(Math.max(1, Math.min(limit, 5_000)));
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            for (int i = 0; i < parameters.size(); i++) statement.setObject(i + 1, parameters.get(i));
            try (ResultSet result = statement.executeQuery()) {
                return readRows(result);
            }
        }
    }

    /** Thoát ký tự đại diện của LIKE (MySQL dùng dấu gạch ngược làm ký tự thoát mặc định). */
    static String escapeLike(String text) {
        StringBuilder escaped = new StringBuilder(text.length() + 8);
        for (char c : text.toCharArray()) {
            if (c == '\\' || c == '%' || c == '_') escaped.append('\\');
            escaped.append(c);
        }
        return escaped.toString();
    }

    /** Số sự kiện theo loại kể từ {@code sinceMillis}; key là event_type. */
    public java.util.Map<String, Long> countByType(long sinceMillis) throws SQLException {
        return count("event_type", sinceMillis);
    }

    /** Số sự kiện theo mức độ kể từ {@code sinceMillis}; key là severity. */
    public java.util.Map<String, Long> countBySeverity(long sinceMillis) throws SQLException {
        return count("severity", sinceMillis);
    }

    private java.util.Map<String, Long> count(String column, long sinceMillis) throws SQLException {
        String sql = "SELECT " + column + ", COUNT(*) FROM security_events WHERE created_at >= ? GROUP BY " + column;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, new Timestamp(sinceMillis));
            try (ResultSet result = statement.executeQuery()) {
                java.util.Map<String, Long> counts = new java.util.LinkedHashMap<>();
                while (result.next()) counts.put(result.getString(1), result.getLong(2));
                return counts;
            }
        }
    }

    private static List<Row> readRows(ResultSet result) throws SQLException {
        List<Row> rows = new ArrayList<>();
        while (result.next()) {
            long user = result.getLong("user_id");
            Long userId = result.wasNull() ? null : user;
            Timestamp created = result.getTimestamp("created_at");
            rows.add(new Row(result.getLong("id"), result.getString("event_type"),
                    result.getString("severity"), userId, result.getString("login_name"),
                    result.getString("source_ip"), result.getString("detail"),
                    created == null ? 0 : created.getTime()));
        }
        return rows;
    }

    public List<Row> findRecent(int limit) throws SQLException {
        String sql = """
                SELECT id, event_type, severity, user_id, login_name, source_ip, detail, created_at
                FROM security_events ORDER BY id DESC LIMIT ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, Math.min(limit, 5_000)));
            try (ResultSet result = statement.executeQuery()) {
                List<Row> rows = new ArrayList<>();
                while (result.next()) {
                    long user = result.getLong("user_id");
                    Long userId = result.wasNull() ? null : user;
                    Timestamp created = result.getTimestamp("created_at");
                    rows.add(new Row(result.getLong("id"), result.getString("event_type"),
                            result.getString("severity"), userId, result.getString("login_name"),
                            result.getString("source_ip"), result.getString("detail"),
                            created == null ? 0 : created.getTime()));
                }
                return rows;
            }
        }
    }
}
