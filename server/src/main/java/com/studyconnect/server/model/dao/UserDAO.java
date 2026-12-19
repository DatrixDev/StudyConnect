package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.dto.UserProfileDTO;
import com.studyconnect.server.model.dto.AdminUserDTO;
import com.studyconnect.server.model.dto.AdminUserDetailDTO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.entity.User;

import java.sql.*;
import java.util.*;

public class UserDAO {

    public boolean isActive(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM users WHERE id = ? AND status = 'ACTIVE'")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public List<AdminUserDTO> findAllForAdmin() throws SQLException {
        String sql = """
                SELECT id, username, full_name, email, avatar_url,
                       role, status, last_seen, created_at
                FROM users
                ORDER BY id DESC
                """;
        List<AdminUserDTO> users = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                Timestamp lastSeen = result.getTimestamp("last_seen");
                Timestamp createdAt = result.getTimestamp("created_at");
                users.add(new AdminUserDTO(
                        result.getLong("id"),
                        result.getString("username"),
                        result.getString("full_name"),
                        result.getString("email"),
                        result.getString("avatar_url"),
                        result.getString("role"),
                        result.getString("status"),
                        false,
                        lastSeen == null ? 0L : lastSeen.getTime(),
                        createdAt == null ? 0L : createdAt.getTime()
                ));
            }
        }
        return users;
    }

    /** Số tài khoản theo trạng thái (ACTIVE, LOCKED...), dùng cho Trung tâm bảo mật. */
    public long countByStatus(String status) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM users WHERE status = ?")) {
            statement.setString(1, status);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0;
            }
        }
    }

    public long countAll() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM users"
             ); ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }

    public boolean updateStatus(long userId, String status)
            throws SQLException {
        if (userId <= 0) {
            throw new IllegalArgumentException("ID người dùng không hợp lệ");
        }
        if (!"ACTIVE".equals(status) && !"LOCKED".equals(status)) {
            throw new IllegalArgumentException("Trạng thái tài khoản không hợp lệ");
        }
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE users SET status = ? WHERE id = ?"
             )) {
            statement.setString(1, status);
            statement.setLong(2, userId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean usernameExists(String username) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE username = ? LIMIT 1";
        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            statement.setString(1, username);

            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public boolean emailExists(String email) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE email = ? LIMIT 1";

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            statement.setString(1, email);

            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public UserDTO createUser(RegisterDTO registerDTO, String passwordHash) throws SQLException {
        String sql = "INSERT INTO users (username, password_hash, full_name, email) VALUES (?, ?, ?, ?)";

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
        ) {
            statement.setString(1, registerDTO.getUsername());
            statement.setString(2, passwordHash);
            statement.setString(3, registerDTO.getFullName());
            statement.setString(4, registerDTO.getEmail());

            statement.executeUpdate();

            try (ResultSet generatedKeys = statement.getGeneratedKeys()) {
                if (!generatedKeys.next()) {
                    throw new SQLException("Không lấy được ID người dùng");
                }

                long userId = generatedKeys.getLong(1);

                return new UserDTO(userId, registerDTO.getUsername(), registerDTO.getFullName(), registerDTO.getEmail(), null, true);
            }
        }
    }

    public List<UserDTO> findByIds(Set<Long> userIds) throws SQLException {
        List<UserDTO> users = new ArrayList<>();

        if (userIds == null || userIds.isEmpty()) {
            return new ArrayList<>();
        }

        String placeholders = String.join(
                ",",
                Collections.nCopies(
                        userIds.size(),
                        "?"
                )
        );

        String sql = """
                SELECT id, username, full_name, email, avatar_url
                FROM users
                WHERE id IN (%s)
                AND status = 'ACTIVE'
                ORDER BY COALESCE(full_name, username)
                """.formatted(placeholders);

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            int index = 1;
            for (Long userId : userIds) {
                if (userId != null) {
                    statement.setLong(
                            index++,
                            userId
                    );
                }
            }

            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    UserDTO user = new UserDTO(
                            result.getLong("id"),
                            result.getString("username"),
                            result.getString("full_name"),
                            result.getString("email"),
                            result.getString("avatar_url"),
                            true
                    );

                    users.add(user);
                }
            }
        }
        return users;
    }

    public Optional<User> findByUsernameOrEmail(String account) throws SQLException {
        String sql = """
                SELECT id, username, password_hash, full_name, email, avatar_url, role, status
                FROM users
                WHERE username = ? OR email = ?
                LIMIT 1
                """;
        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            statement.setString(1, account);
            statement.setString(2, account);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();

                User user = new User();
                user.setId(result.getLong("id"));
                user.setUsername(result.getString("username"));
                user.setPasswordHash(result.getString("password_hash"));
                user.setFullname(result.getString("full_name"));
                user.setEmail(result.getString("email"));
                user.setAvatarUrl(result.getString("avatar_url"));
                user.setRole(result.getString("role"));
                user.setStatus(result.getString("status"));

                return Optional.of(user);
            }
        }
    }

    public void updateLastSeen(long userId) throws SQLException {
        String sql = """
                    UPDATE users
                    SET last_seen = CURRENT_TIMESTAMP
                    WHERE id = ?
                """;

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            statement.setLong(1, userId);
            statement.executeUpdate();
        }
    }

    public Optional<UserDTO> findById(long userId) throws SQLException {
        String sql = """
                SELECT id, username, full_name, email, avatar_url
                FROM users
                WHERE id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return Optional.of(mapUser(result));
            }
        }
    }

    public Optional<UserProfileDTO> findProfile(long userId, long viewerId) throws SQLException {
        String sql = """
                SELECT u.id, u.username, u.full_name, u.email, u.avatar_url, u.role, u.created_at,
                       (SELECT COUNT(*) FROM posts p
                         WHERE p.author_id = u.id AND p.status = 'VISIBLE') AS post_count,
                       (SELECT COUNT(*) FROM user_follows f WHERE f.following_id = u.id) AS follower_count,
                       (SELECT COUNT(*) FROM user_follows f WHERE f.follower_id = u.id) AS following_count,
                       EXISTS (SELECT 1 FROM user_follows f
                                WHERE f.follower_id = ? AND f.following_id = u.id) AS followed
                FROM users u
                WHERE u.id = ? AND u.status = 'ACTIVE'
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, viewerId);
            statement.setLong(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                Timestamp createdAt = result.getTimestamp("created_at");
                UserProfileDTO profile = new UserProfileDTO(
                        mapUser(result),
                        result.getString("role"),
                        createdAt == null ? 0L : createdAt.getTime()
                );
                profile.setPostCount(result.getInt("post_count"));
                profile.setFollowerCount(result.getInt("follower_count"));
                profile.setFollowingCount(result.getInt("following_count"));
                profile.setFollowedByCurrentUser(result.getBoolean("followed"));
                return Optional.of(profile);
            }
        }
    }

    public List<UserDTO> search(String query, long excludedUserId, int limit) throws SQLException {
        String sql = """
                SELECT id, username, full_name, email, avatar_url
                FROM users
                WHERE status = 'ACTIVE'
                  AND id <> ?
                  AND (username LIKE ? OR full_name LIKE ?)
                ORDER BY COALESCE(full_name, username)
                LIMIT ?
                """;
        String pattern = "%" + escapeLike(query) + "%";
        List<UserDTO> users = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, excludedUserId);
            statement.setString(2, pattern);
            statement.setString(3, pattern);
            statement.setInt(4, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) users.add(mapUser(result));
            }
        }
        return users;
    }

    public boolean emailUsedByOther(String email, long userId) throws SQLException {
        String sql = "SELECT 1 FROM users WHERE email = ? AND id <> ? LIMIT 1";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, email);
            statement.setLong(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public boolean updateProfile(long userId, String fullName, String email) throws SQLException {
        String sql = "UPDATE users SET full_name = ?, email = ? WHERE id = ? AND status = 'ACTIVE'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, fullName);
            statement.setString(2, email);
            statement.setLong(3, userId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean updateAvatar(long userId, String avatarUrl) throws SQLException {
        String sql = "UPDATE users SET avatar_url = ? WHERE id = ? AND status = 'ACTIVE'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, avatarUrl);
            statement.setLong(2, userId);
            return statement.executeUpdate() == 1;
        }
    }

    public Optional<String> findAvatarUrl(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT avatar_url FROM users WHERE id = ?")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.ofNullable(result.getString(1)) : Optional.empty();
            }
        }
    }

    public Optional<String> findPasswordHash(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT password_hash FROM users WHERE id = ? AND status = 'ACTIVE'")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.ofNullable(result.getString(1)) : Optional.empty();
            }
        }
    }

    public boolean updatePasswordHash(long userId, String passwordHash) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE users SET password_hash = ? WHERE id = ? AND status = 'ACTIVE'")) {
            statement.setString(1, passwordHash);
            statement.setLong(2, userId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean updateRole(long userId, String role) throws SQLException {
        if (userId <= 0) {
            throw new IllegalArgumentException("ID người dùng không hợp lệ");
        }
        if (!"USER".equals(role) && !"ADMIN".equals(role)) {
            throw new IllegalArgumentException("Vai trò tài khoản không hợp lệ");
        }
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE users SET role = ? WHERE id = ?")) {
            statement.setString(1, role);
            statement.setLong(2, userId);
            return statement.executeUpdate() == 1;
        }
    }

    /** Cột cũ users.role (USER/ADMIN); rỗng khi không có người dùng. */
    public Optional<String> findLegacyRole(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT role FROM users WHERE id = ?")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.ofNullable(result.getString(1)) : Optional.empty();
            }
        }
    }

    /** @deprecated Chỉ còn cho mã cũ; kiểm tra quyền dùng PermissionService. */
    @Deprecated
    public boolean isAdmin(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM users WHERE id = ? AND role = 'ADMIN' AND status = 'ACTIVE'")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    public AdminUserDetailDTO findAdminDetail(long userId) throws SQLException {
        String sql = """
                SELECT
                    (SELECT COUNT(*) FROM posts WHERE author_id = ? AND status = 'VISIBLE') AS visible_posts,
                    (SELECT COUNT(*) FROM posts WHERE author_id = ? AND status <> 'VISIBLE') AS hidden_posts,
                    (SELECT COUNT(*) FROM comments WHERE author_id = ?) AS comments,
                    (SELECT COUNT(*) FROM post_likes WHERE user_id = ?) AS likes_given,
                    (SELECT COUNT(*) FROM user_follows WHERE following_id = ?) AS followers,
                    (SELECT COUNT(*) FROM user_follows WHERE follower_id = ?) AS following,
                    (SELECT COUNT(*) FROM messages WHERE sender_id = ?) AS messages_sent,
                    (SELECT COUNT(*) FROM messages WHERE receiver_id = ?) AS messages_received,
                    (SELECT COUNT(*) FROM call_history WHERE caller_id = ? OR callee_id = ?) AS calls,
                    (SELECT COUNT(*) FROM post_attachments WHERE uploader_id = ?) AS attachments
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 1; index <= 11; index++) statement.setLong(index, userId);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return new AdminUserDetailDTO(
                        userId,
                        result.getLong("visible_posts"),
                        result.getLong("hidden_posts"),
                        result.getLong("comments"),
                        result.getLong("likes_given"),
                        result.getLong("followers"),
                        result.getLong("following"),
                        result.getLong("messages_sent"),
                        result.getLong("messages_received"),
                        result.getLong("calls"),
                        result.getLong("attachments")
                );
            }
        }
    }

    private UserDTO mapUser(ResultSet result) throws SQLException {
        return new UserDTO(
                result.getLong("id"),
                result.getString("username"),
                result.getString("full_name"),
                result.getString("email"),
                result.getString("avatar_url"),
                false
        );
    }

    static String escapeLike(String value) {
        String text = value == null ? "" : value.trim();
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
