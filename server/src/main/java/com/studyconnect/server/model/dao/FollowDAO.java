package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.dto.AdminFollowDTO;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public class FollowDAO {

    
    public boolean follow(long followerId, long followingId) throws SQLException {
        String sql = "INSERT IGNORE INTO user_follows (follower_id, following_id) VALUES (?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, followerId);
            statement.setLong(2, followingId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean unfollow(long followerId, long followingId) throws SQLException {
        String sql = "DELETE FROM user_follows WHERE follower_id = ? AND following_id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, followerId);
            statement.setLong(2, followingId);
            return statement.executeUpdate() == 1;
        }
    }

    public int countFollowers(long userId) throws SQLException {
        return count("SELECT COUNT(*) FROM user_follows WHERE following_id = ?", userId);
    }

    public int countFollowing(long userId) throws SQLException {
        return count("SELECT COUNT(*) FROM user_follows WHERE follower_id = ?", userId);
    }

    public List<UserDTO> findFollowers(long userId) throws SQLException {
        return findUsers("""
                SELECT u.id, u.username, u.full_name, u.email, u.avatar_url
                FROM user_follows f
                INNER JOIN users u ON u.id = f.follower_id
                WHERE f.following_id = ? AND u.status = 'ACTIVE'
                ORDER BY f.created_at DESC
                """, userId);
    }

    public List<UserDTO> findFollowing(long userId) throws SQLException {
        return findUsers("""
                SELECT u.id, u.username, u.full_name, u.email, u.avatar_url
                FROM user_follows f
                INNER JOIN users u ON u.id = f.following_id
                WHERE f.follower_id = ? AND u.status = 'ACTIVE'
                ORDER BY f.created_at DESC
                """, userId);
    }

    public List<Long> findFollowerIds(long userId) throws SQLException {
        String sql = "SELECT follower_id FROM user_follows WHERE following_id = ?";
        List<Long> ids = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) ids.add(result.getLong(1));
            }
        }
        return ids;
    }

    public List<AdminFollowDTO> findAllForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT f.follower_id, COALESCE(a.full_name, a.username) AS follower_name,
                       f.following_id, COALESCE(b.full_name, b.username) AS following_name,
                       f.created_at
                FROM user_follows f
                INNER JOIN users a ON a.id = f.follower_id
                INNER JOIN users b ON b.id = f.following_id
                ORDER BY f.created_at DESC
                LIMIT ?
                """;
        List<AdminFollowDTO> follows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Timestamp createdAt = result.getTimestamp("created_at");
                    follows.add(new AdminFollowDTO(
                            result.getLong("follower_id"),
                            result.getString("follower_name"),
                            result.getLong("following_id"),
                            result.getString("following_name"),
                            createdAt == null ? 0L : createdAt.getTime()
                    ));
                }
            }
        }
        return follows;
    }

    private int count(String sql, long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    private List<UserDTO> findUsers(String sql, long userId) throws SQLException {
        List<UserDTO> users = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    users.add(new UserDTO(
                            result.getLong("id"),
                            result.getString("username"),
                            result.getString("full_name"),
                            result.getString("email"),
                            result.getString("avatar_url"),
                            false
                    ));
                }
            }
        }
        return users;
    }
}
