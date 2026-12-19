package com.studyconnect.server.model.dto;

public record AdminCommentDTO(
        long id,
        long postId,
        String postTitle,
        long authorId,
        String authorName,
        String content,
        Long parentCommentId,
        String status,
        long createdAt
) {
}
