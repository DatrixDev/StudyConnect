package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.CreatePostDTO;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.dto.PostLikeDTO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.dto.AdminLikeDTO;
import com.studyconnect.server.model.dto.AdminPostDTO;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class PostDAO {
    private static final String SELECT_POST_FIELDS = """
            SELECT
                p.id,
                p.author_id,
                COALESCE(u.full_name, u.username) AS author_name,
                u.avatar_url AS author_avatar_url,
                p.title,
                p.content,
                p.subject,
                p.created_at,
                p.updated_at,
                (
                    SELECT COUNT(*)
                    FROM post_likes pl
                    WHERE pl.post_id = p.id
                ) AS like_count,
                EXISTS (
                    SELECT 1
                    FROM post_likes current_like
                    WHERE current_like.post_id = p.id
                      AND current_like.user_id = ?
                ) AS liked_by_current_user,
                (
                    SELECT COUNT(*)
                    FROM comments c
                    WHERE c.post_id = p.id
                      AND c.status = 'VISIBLE'
                ) AS comment_count
            FROM posts p
            INNER JOIN users u ON u.id = p.author_id
            """;

    private final PostAttachmentDAO attachmentDAO = new PostAttachmentDAO();

    public long countCreatedToday() throws SQLException {
        String sql = """
                SELECT COUNT(*)
                FROM posts
                WHERE status <> 'DELETED'
                  AND DATE(created_at) = CURRENT_DATE
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }

    public PostDTO create(long authorId, CreatePostDTO createPostDTO) throws SQLException {
        String sql = """
                INSERT INTO posts (
                    author_id,
                    title,
                    content,
                    subject,
                    created_at
                )
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)
                """;

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
        ) {
            statement.setLong(1, authorId);
            statement.setString(2, createPostDTO.getTitle());
            statement.setString(3, createPostDTO.getContent());
            statement.setString(4, createPostDTO.getSubject());

            int affectedRows = statement.executeUpdate();

            if (affectedRows == 0) {
                throw new SQLException("Không thể tạo bài viết.");
            }

            try (ResultSet generatedKeys = statement.getGeneratedKeys()) {
                if (!generatedKeys.next()) {
                    throw new SQLException("Không lấy được ID bài viết.");
                }

                long postId = generatedKeys.getLong(1);

                return findById(postId, authorId)
                        .orElseThrow(() ->
                                new SQLException("Không tìm thấy bài viết vừa tạo.")
                        );
            }
        }
    }

    public Optional<PostDTO> findById(long postId) throws SQLException {
        return findById(postId, 0L);
    }

    public Optional<PostDTO> findById(long postId, long viewerId) throws SQLException {
        String sql = SELECT_POST_FIELDS + """
                WHERE p.id = ?
                  AND p.status = 'VISIBLE'
                """;

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            statement.setLong(1, viewerId);
            statement.setLong(2, postId);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return Optional.of(mapPost(result));
                }
            }
        }
        return Optional.empty();
    }

    public List<PostDTO> findAll() throws SQLException {
        return findAll(0L);
    }

    public List<PostDTO> findAll(long viewerId) throws SQLException {
        String sql = SELECT_POST_FIELDS + """
                WHERE p.status = 'VISIBLE'
                ORDER BY p.created_at DESC, p.id DESC
                """;

        List<PostDTO> posts = new ArrayList<>();

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
        ) {
            statement.setLong(1, viewerId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    posts.add(mapPost(result));
                }
            }
        }

        return posts;
    }

    public List<PostDTO> findBySubject(String subject) throws SQLException {
        return findBySubject(subject, 0L);
    }

    public List<PostDTO> findBySubject(String subject, long viewerId) throws SQLException {
        String sql = SELECT_POST_FIELDS + """
                WHERE p.subject = ?
                  AND p.status = 'VISIBLE'
                ORDER BY p.created_at DESC, p.id DESC
                """;

        List<PostDTO> posts = new ArrayList<>();

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
        ) {
            statement.setLong(1, viewerId);
            statement.setString(2, subject);

            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    posts.add(mapPost(result));
                }
            }
        }

        return posts;
    }

    public PostLikeDTO setLiked(long postId, long userId, boolean liked)
            throws SQLException {
        String mutationSql = liked
                ? "INSERT IGNORE INTO post_likes (post_id, user_id) VALUES (?, ?)"
                : "DELETE FROM post_likes WHERE post_id = ? AND user_id = ?";
        String countSql = "SELECT COUNT(*) FROM post_likes WHERE post_id = ?";

        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(mutationSql)) {
                    statement.setLong(1, postId);
                    statement.setLong(2, userId);
                    statement.executeUpdate();
                }

                int likeCount;
                try (PreparedStatement statement = connection.prepareStatement(countSql)) {
                    statement.setLong(1, postId);
                    try (ResultSet result = statement.executeQuery()) {
                        likeCount = result.next() ? result.getInt(1) : 0;
                    }
                }

                connection.commit();
                return new PostLikeDTO(
                        postId,
                        userId,
                        liked,
                        likeCount,
                        System.currentTimeMillis()
                );
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public List<PostDTO> findByAuthor(long authorId, long viewerId) throws SQLException {
        String sql = SELECT_POST_FIELDS + """
                WHERE p.author_id = ?
                  AND p.status = 'VISIBLE'
                ORDER BY p.created_at DESC, p.id DESC
                """;

        List<PostDTO> posts = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, viewerId);
            statement.setLong(2, authorId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    posts.add(mapPost(result));
                }
            }
        }
        return posts;
    }

    public boolean isVisible(long postId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM posts WHERE id = ? AND status = 'VISIBLE' LIMIT 1")) {
            statement.setLong(1, postId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    
    public Optional<PostOwnership> findOwnership(long postId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT author_id, status, title FROM posts WHERE id = ?")) {
            statement.setLong(1, postId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return Optional.of(new PostOwnership(
                        postId,
                        result.getLong("author_id"),
                        result.getString("status"),
                        result.getString("title")
                ));
            }
        }
    }

    public boolean update(long postId, String title, String content, String subject) throws SQLException {
        String sql = """
                UPDATE posts
                SET title = ?, content = ?, subject = ?
                WHERE id = ? AND status = 'VISIBLE'
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, title);
            statement.setString(2, content);
            statement.setString(3, subject);
            statement.setLong(4, postId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean updateStatus(long postId, String status) throws SQLException {
        if (!"VISIBLE".equals(status) && !"HIDDEN".equals(status) && !"DELETED".equals(status)) {
            throw new IllegalArgumentException("Trạng thái bài viết không hợp lệ");
        }
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE posts SET status = ? WHERE id = ?")) {
            statement.setString(1, status);
            statement.setLong(2, postId);
            return statement.executeUpdate() == 1;
        }
    }

    public long countByStatus(String status) throws SQLException {
        String sql = status == null
                ? "SELECT COUNT(*) FROM posts"
                : "SELECT COUNT(*) FROM posts WHERE status = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (status != null) statement.setString(1, status);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    public List<AdminPostDTO> findAllForAdmin() throws SQLException {
        String sql = """
                SELECT p.id, p.author_id, COALESCE(u.full_name, u.username) AS author_name,
                       p.title, p.content, p.subject, p.status, p.created_at, p.updated_at,
                       (SELECT COUNT(*) FROM post_likes pl WHERE pl.post_id = p.id) AS like_count,
                       (SELECT COUNT(*) FROM comments c WHERE c.post_id = p.id) AS comment_count,
                       (SELECT COUNT(*) FROM post_attachments pa
                         WHERE pa.post_id = p.id AND pa.status = 'ACTIVE') AS attachment_count
                FROM posts p
                INNER JOIN users u ON u.id = p.author_id
                ORDER BY p.created_at DESC, p.id DESC
                """;
        List<AdminPostDTO> posts = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                Timestamp createdAt = result.getTimestamp("created_at");
                Timestamp updatedAt = result.getTimestamp("updated_at");
                posts.add(new AdminPostDTO(
                        result.getLong("id"),
                        result.getLong("author_id"),
                        result.getString("author_name"),
                        result.getString("title"),
                        result.getString("content"),
                        result.getString("subject"),
                        result.getString("status"),
                        createdAt == null ? 0L : createdAt.getTime(),
                        updatedAt == null ? 0L : updatedAt.getTime(),
                        result.getInt("like_count"),
                        result.getInt("comment_count"),
                        result.getInt("attachment_count")
                ));
            }
        }
        return posts;
    }

    public List<AdminLikeDTO> findLikesForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT pl.post_id, p.title, p.status, pl.user_id,
                       COALESCE(u.full_name, u.username) AS username, pl.created_at
                FROM post_likes pl
                INNER JOIN posts p ON p.id = pl.post_id
                INNER JOIN users u ON u.id = pl.user_id
                ORDER BY pl.created_at DESC
                LIMIT ?
                """;
        List<AdminLikeDTO> likes = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Timestamp createdAt = result.getTimestamp("created_at");
                    likes.add(new AdminLikeDTO(
                            result.getLong("post_id"),
                            result.getString("title"),
                            result.getString("status"),
                            result.getLong("user_id"),
                            result.getString("username"),
                            createdAt == null ? 0L : createdAt.getTime()
                    ));
                }
            }
        }
        return likes;
    }

    private PostDTO mapPost(ResultSet result) throws SQLException {
        Timestamp createdAt = result.getTimestamp("created_at");

        PostDTO post = new PostDTO(
                result.getLong("id"),
                result.getLong("author_id"),
                result.getString("author_name"),
                result.getString("author_avatar_url"),
                result.getString("title"),
                result.getString("content"),
                result.getString("subject"),
                createdAt != null ? createdAt.getTime() : 0,
                result.getInt("like_count"),
                result.getInt("comment_count")
        );

        post.setLikedByCurrentUser(
                result.getBoolean("liked_by_current_user")
        );
        Timestamp updatedAt = result.getTimestamp("updated_at");
        post.setUpdatedAt(updatedAt != null ? updatedAt.getTime() : 0);

        post.setAttachments(attachmentDAO.findByPostId(post.getId()));

        return post;
    }

    public boolean canUseAccessAttachment(
            long attachmentId,
            long userId
    ) throws SQLException {
        if(attachmentId <=0||userId<=0){
            return false;
        }
        String sql = """
                SLECT 1
                FROM post_attachments pa
                INNER JOIN posts p ON p.id = pa.post_id
                WHERE pa.id = ?
                    AND pa.status = 'ACTIVE'
                    AND pa.attachment_type = 'DOCUMENT'
                    AND p.status = 'VISIBLE'
                LIMIT 1
                """;

        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
                ) {
            statement.setLong(1,attachmentId);

            try(ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public record PostOwnership(long postId, long authorId, String status, String title) {
    }
}
