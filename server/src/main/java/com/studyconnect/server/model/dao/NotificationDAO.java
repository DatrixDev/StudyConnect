package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.NotificationDTO;
import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class NotificationDAO {
    private static final String SELECT_FIELDS = """
            SELECT n.id, n.user_id, n.actor_id, n.type, n.reference_type, n.reference_id,
                   n.content, n.is_read, n.created_at,
                   COALESCE(a.full_name, a.username) AS actor_name,
                   a.avatar_url AS actor_avatar_url
            FROM notifications n
            LEFT JOIN users a ON a.id = n.actor_id
            """;

    public NotificationDTO create(long userId, Long actorId, String type,
                                  String referenceType, String referenceId, String content)
            throws SQLException {
        String sql = """
                INSERT INTO notifications (user_id, actor_id, type, reference_type, reference_id, content)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            if (actorId == null) statement.setNull(2, Types.BIGINT);
            else statement.setLong(2, actorId);
            statement.setString(3, type);
            statement.setString(4, referenceType);
            statement.setString(5, referenceId);
            statement.setString(6, content);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID thông báo");
                return findById(connection, keys.getLong(1));
            }
        }
    }

    /** Đã có thông báo chưa đọc giống hệt (cùng người làm, loại, đối tượng) hay chưa. */
    public boolean existsUnread(long userId, Long actorId, String type, String referenceId) throws SQLException {
        String sql = """
                SELECT 1 FROM notifications
                WHERE user_id = ? AND actor_id <=> ? AND type = ? AND reference_id <=> ? AND is_read = FALSE
                LIMIT 1
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            if (actorId == null) statement.setNull(2, Types.BIGINT);
            else statement.setLong(2, actorId);
            statement.setString(3, type);
            statement.setString(4, referenceId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public List<NotificationDTO> findByUser(long userId, int limit) throws SQLException {
        String sql = SELECT_FIELDS + """
                WHERE n.user_id = ?
                ORDER BY n.created_at DESC, n.id DESC
                LIMIT ?
                """;
        List<NotificationDTO> notifications = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setInt(2, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) notifications.add(map(result));
            }
        }
        return notifications;
    }

    public int countUnread(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = FALSE")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    /** Chỉ đánh dấu thông báo thuộc chính người dùng; danh sách rỗng nghĩa là tất cả. */
    public int markRead(long userId, List<Long> notificationIds) throws SQLException {
        List<Long> ids = notificationIds == null ? List.of() : notificationIds.stream()
                .filter(id -> id != null && id > 0).distinct().toList();
        String sql = "UPDATE notifications SET is_read = TRUE, read_at = CURRENT_TIMESTAMP "
                + "WHERE user_id = ? AND is_read = FALSE"
                + (ids.isEmpty() ? "" : " AND id IN (" + String.join(",", Collections.nCopies(ids.size(), "?")) + ")");
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setLong(index++, userId);
            for (Long id : ids) statement.setLong(index++, id);
            return statement.executeUpdate();
        }
    }

    private NotificationDTO findById(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SELECT_FIELDS + " WHERE n.id = ?")) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("Không tìm thấy thông báo vừa tạo");
                return map(result);
            }
        }
    }

    private NotificationDTO map(ResultSet result) throws SQLException {
        NotificationDTO notification = new NotificationDTO();
        Timestamp createdAt = result.getTimestamp("created_at");
        notification.setId(result.getLong("id"));
        notification.setUserId(result.getLong("user_id"));
        notification.setActorId(result.getObject("actor_id", Long.class));
        notification.setActorName(result.getString("actor_name"));
        notification.setActorAvatarUrl(result.getString("actor_avatar_url"));
        notification.setType(result.getString("type"));
        notification.setReferenceType(result.getString("reference_type"));
        notification.setReferenceId(result.getString("reference_id"));
        notification.setContent(result.getString("content"));
        notification.setRead(result.getBoolean("is_read"));
        notification.setCreatedAt(createdAt == null ? 0L : createdAt.getTime());
        return notification;
    }
}
