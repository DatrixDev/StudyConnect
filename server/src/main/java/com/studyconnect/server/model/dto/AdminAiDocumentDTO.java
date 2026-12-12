package com.studyconnect.server.model.dto;

/** Thông tin chỉ đọc của tài liệu AI; không chứa nội dung tài liệu. */
public record AdminAiDocumentDTO(
        long id,
        long userId,
        String username,
        String originalName,
        String mimeType,
        long sizeBytes,
        String status,
        long createdAt
) {
}
