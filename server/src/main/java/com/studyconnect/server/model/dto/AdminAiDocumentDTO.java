package com.studyconnect.server.model.dto;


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
