package com.studyconnect.server.service.ai;

import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.service.DocumentService;

import java.sql.SQLException;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Kiểm tra một người dùng có được đưa một nguồn tài liệu cho Nexora AI hay không. Đây là nơi duy nhất quyết định
 * phạm vi tài liệu của AI: khi gửi câu hỏi, khi n8n lọc kết quả tìm kiếm Qdrant ({@code /internal/ai/rag/filter})
 * và khi Server kiểm lại nguồn trích dẫn trong câu trả lời. Tên nguồn trả về lấy từ database, không từ model.
 */
public interface AiAccess {
    record Source(String type, long id, String name, String mimeType) {
    }

    /** Rỗng nếu không tồn tại, đã ẩn/xóa hoặc người dùng không có quyền (không phân biệt để tránh dò mã). */
    Optional<Source> find(long userId, String sourceType, long id) throws SQLException;

    static AiAccess create(PostAttachmentDAO posts, AiAttachmentDAO aiAttachments, DocumentService documents) {
        return (userId, sourceType, id) -> {
            if (userId <= 0 || id <= 0 || sourceType == null) return Optional.empty();
            switch (sourceType) {
                case AiCommandDTO.SOURCE_AI_ATTACHMENT -> {
                    return aiAttachments.findUsable(id, userId)
                            .map(file -> new Source(sourceType, id, file.originalName(), file.mimeType()));
                }
                case AiCommandDTO.SOURCE_POST_ATTACHMENT -> {
                    if (!posts.canUserAccessAttachment(id, userId) || !posts.isVisibleDocument(id)) {
                        return Optional.empty();
                    }
                    return posts.findAiDocumentMetadata(id)
                            .map(file -> new Source(sourceType, id, file.fileName(), file.mimeType()));
                }
                case AiCommandDTO.SOURCE_DOCUMENT -> {
                    if (documents == null) return Optional.empty();
                    try {
                        DocumentDTO document = documents.get(userId, id);
                        if (!DocumentDTO.ACTIVE.equals(document.getStatus())) return Optional.empty();
                        return Optional.of(new Source(sourceType, id, document.getTitle(), document.getMimeType()));
                    } catch (NoSuchElementException | SecurityException | IllegalArgumentException denied) {
                        return Optional.empty();
                    }
                }
                default -> {
                    return Optional.empty();
                }
            }
        };
    }
}
