package com.studyconnect.server.model.dto;

public record AdminPostDTO(
        long id,
        long authorId,
        String authorName,
        String title,
        String content,
        String subject,
        String status,
        long createdAt,
        long updatedAt,
        int likeCount,
        int commentCount,
        int attachmentCount
) {
}
