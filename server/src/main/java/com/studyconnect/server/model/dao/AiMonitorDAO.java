package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.dto.AdminAiDocumentDTO;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * Truy vấn CHỈ ĐỌC cho trang quản trị Nexora AI.
 * Không ghi/sửa bảng AI và không thay đổi logic xử lý AI hiện có.
 */
public class AiMonitorDAO {

    public List<AdminAiDocumentDTO> findAiDocuments(int limit) throws SQLException {
        String sql = """
                SELECT a.id, a.user_id, COALESCE(u.full_name, u.username) AS username,
                       a.original_name, a.mime_type, a.size_bytes, a.status, a.created_at
                FROM ai_attachments a
                LEFT JOIN users u ON u.id = a.user_id
                ORDER BY a.created_at DESC, a.id DESC
                LIMIT ?
                """;
        List<AdminAiDocumentDTO> documents = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            connection.setReadOnly(true);
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Timestamp createdAt = result.getTimestamp("created_at");
                    documents.add(new AdminAiDocumentDTO(
                            result.getLong("id"),
                            result.getLong("user_id"),
                            result.getString("username"),
                            result.getString("original_name"),
                            result.getString("mime_type"),
                            result.getLong("size_bytes"),
                            result.getString("status"),
                            createdAt == null ? 0L : createdAt.getTime()
                    ));
                }
            }
        }
        return documents;
    }

    /** Số tài liệu PDF đang hiển thị trên bài viết có thể dùng để hỏi AI. */
    public long countPostPdfDocuments() throws SQLException {
        String sql = """
                SELECT COUNT(*)
                FROM post_attachments pa
                INNER JOIN posts p ON p.id = pa.post_id
                WHERE pa.status = 'ACTIVE'
                  AND pa.attachment_type = 'DOCUMENT'
                  AND LOWER(pa.original_name) LIKE '%.pdf'
                  AND p.status = 'VISIBLE'
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            connection.setReadOnly(true);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }
}
