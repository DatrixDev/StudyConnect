package com.studyconnect.server.model.dao;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Lưu hội thoại Nexora AI (V13). Bản JDBC: {@link AiConversationDAO}; test dùng bản trong bộ nhớ. */
public interface AiConversationStore {
    record Conversation(long id, long userId, String title, String contextType, Long contextId, String contextName,
                        int messageCount, String lastPreview, long createdAt, long updatedAt) {
    }

    record Message(long id, long conversationId, String role, String content, String status, Long jobId,
                   String analysis, String model, String sourcesJson, String attachmentType, Long attachmentId,
                   String attachmentName, String errorMessage, Long latencyMs, long createdAt, Long completedAt) {
    }

    record NewMessage(long conversationId, String role, String content, String status, String attachmentType,
                      Long attachmentId, String attachmentName) {
    }

    /** Kết quả của câu trả lời. status là COMPLETED, FAILED hoặc CANCELLED. */
    record Completion(String status, String content, String analysis, String model, String sourcesJson,
                      String errorMessage, Long latencyMs) {
    }

    Conversation create(long userId, String title, String contextType, Long contextId, String contextName)
            throws SQLException;

    Optional<Conversation> find(long id) throws SQLException;

    /** Mới cập nhật trước; query lọc theo tiêu đề (không phân biệt hoa thường). */
    List<Conversation> list(long userId, String query, int offset, int limit) throws SQLException;

    boolean rename(long id, long userId, String title) throws SQLException;

    /** Xóa cuộc hội thoại và toàn bộ tin nhắn của nó. */
    boolean delete(long id, long userId) throws SQLException;

    void setContext(long conversationId, String type, Long id, String name) throws SQLException;

    /** Thêm tin nhắn, tăng số tin và cập nhật đoạn xem trước của cuộc hội thoại. */
    Message addMessage(NewMessage message) throws SQLException;

    void setMessageJob(long messageId, long jobId) throws SQLException;

    /** Chỉ cập nhật tin còn PENDING; trả false nếu tin đã kết thúc (ví dụ đã bị hủy). */
    boolean complete(long messageId, Completion completion) throws SQLException;

    /** Tạo lại câu trả lời: đưa tin về PENDING với job mới, xóa nội dung, nguồn và lỗi cũ. */
    boolean reset(long messageId, long jobId) throws SQLException;

    Optional<Message> findMessage(long id) throws SQLException;

    /** {@code limit} tin mới nhất, xếp từ cũ đến mới. */
    List<Message> messages(long conversationId, int limit) throws SQLException;

    /** Sau khi Server khởi động lại: tin đang chờ không còn ai xử lý. */
    int failPending(String reason, long createdBeforeMillis) throws SQLException;
}
