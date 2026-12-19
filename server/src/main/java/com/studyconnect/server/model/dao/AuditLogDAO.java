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

/** Bảng audit_logs (V10): chỉ ghi thêm, database chặn UPDATE/DELETE bằng trigger. */
public class AuditLogDAO {

    public record Entry(Long actorUserId, String actorType, String actorName, String action, String targetType,
                        String targetId, String result, String detail, String sourceIp) {
    }

    public record Row(long id, Long actorUserId, String actorType, String actorName, String action,
                      String targetType, String targetId, String result, String detail, String sourceIp,
                      long createdAt) {
    }

    public void insert(Entry entry) throws SQLException {
        String sql = """
                INSERT INTO audit_logs (actor_user_id, actor_type, actor_name, action, target_type, target_id,
                                        result, detail, source_ip)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (entry.actorUserId() == null) statement.setNull(1, Types.BIGINT);
            else statement.setLong(1, entry.actorUserId());
            statement.setString(2, entry.actorType());
            statement.setString(3, entry.actorName());
            statement.setString(4, entry.action());
            statement.setString(5, entry.targetType());
            statement.setString(6, entry.targetId());
            statement.setString(7, entry.result());
            statement.setString(8, entry.detail());
            statement.setString(9, entry.sourceIp());
            statement.executeUpdate();
        }
    }

    public List<Row> findRecent(int limit) throws SQLException {
        String sql = """
                SELECT id, actor_user_id, actor_type, actor_name, action, target_type, target_id, result,
                       detail, source_ip, created_at
                FROM audit_logs ORDER BY id DESC LIMIT ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, Math.min(limit, 5_000)));
            try (ResultSet result = statement.executeQuery()) {
                List<Row> rows = new ArrayList<>();
                while (result.next()) {
                    long actor = result.getLong("actor_user_id");
                    Long actorId = result.wasNull() ? null : actor;
                    Timestamp created = result.getTimestamp("created_at");
                    rows.add(new Row(result.getLong("id"), actorId, result.getString("actor_type"),
                            result.getString("actor_name"), result.getString("action"),
                            result.getString("target_type"), result.getString("target_id"),
                            result.getString("result"), result.getString("detail"), result.getString("source_ip"),
                            created == null ? 0 : created.getTime()));
                }
                return rows;
            }
        }
    }
}
