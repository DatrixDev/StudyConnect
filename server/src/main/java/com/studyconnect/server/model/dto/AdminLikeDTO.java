package com.studyconnect.server.model.dto;

public record AdminLikeDTO(
        long postId,
        String postTitle,
        String postStatus,
        long userId,
        String username,
        long createdAt
) {
}
