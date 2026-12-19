package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.*;
import java.util.Optional;

public class AiAttachmentDAO {
    public long create(
            long userId,
            String originalName,
            String mimeType,
            long sizeBytes,
            String storagePath
    ) throws SQLException {

        String sql = """
            INSERT INTO ai_attachments (
                user_id,
                original_name,
                mime_type,
                size_bytes,
                storage_path,
                status
            )
            VALUES (?, ?, ?, ?, ?, 'UPLOADED')
            """;

        try (
                Connection connection = DatabaseConnection.getConnection();

                PreparedStatement statement = connection.prepareStatement(
                        sql,
                        Statement.RETURN_GENERATED_KEYS
                )
        ) {
            statement.setLong(1, userId);
            statement.setString(2, originalName);
            statement.setString(3, mimeType);
            statement.setLong(4, sizeBytes);
            statement.setString(5, storagePath);

            int affectedRows = statement.executeUpdate();

            if (affectedRows != 1) {
                throw new SQLException("Không thể lưu tài liệu AI");
            }

            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }

                throw new SQLException("Không lấy được ID tài liệu AI");
            }
        }
    }

    public boolean belongsToUser(long attachmentId, long userId) throws SQLException{
        String sql = """
                SELECT 1 FROM ai_attachments WHERE id = ? AND user_id = ? LIMIT 1
                """;
        try(
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
                ) {
            statement.setLong(1,attachmentId);
            statement.setLong(2,userId);

            try(ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public boolean updateStatus(long attachmentId,String status) throws  SQLException {
        String sql = """
                UPDATE ai_attachments SET status = ? WHERE id = ?
                """;
        try (
                Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
                ) {
            statement.setString(1,status);
            statement.setLong(2,attachmentId);

            int affectedRows = statement.executeUpdate();
            return  affectedRows == 1;
        }
    }

    /** Tệp người dùng tải lên cho Nexora AI (bảng ai_attachments, V4). */
    public record AiAttachment(long id, long userId, String originalName, String mimeType, long sizeBytes,
                               String storagePath, String status) {
    }

    public Optional<AiAttachment> findById(long attachmentId) throws SQLException {
        String sql = """
                SELECT id, user_id, original_name, mime_type, size_bytes, storage_path, status
                FROM ai_attachments WHERE id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, attachmentId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return Optional.of(new AiAttachment(result.getLong("id"), result.getLong("user_id"),
                        result.getString("original_name"), result.getString("mime_type"),
                        result.getLong("size_bytes"), result.getString("storage_path"), result.getString("status")));
            }
        }
    }

    /** Tệp AI của chính người dùng, chưa lỗi xử lý. */
    public Optional<AiAttachment> findUsable(long attachmentId, long userId) throws SQLException {
        return findById(attachmentId)
                .filter(attachment -> attachment.userId() == userId)
                .filter(attachment -> !"FAILED".equals(attachment.status()));
    }
}
