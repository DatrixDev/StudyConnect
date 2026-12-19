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
