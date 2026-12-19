package com.studyconnect.server.model.dto;

public record AdminFileDTO(
        long id,
        Long postId,
        String postStatus,
        long uploaderId,
        String uploaderName,
        String originalName,
        String mimeType,
        String attachmentType,
        long sizeBytes,
        String storagePath,
        String status,
        long createdAt
) {
}
