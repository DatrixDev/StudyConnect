package com.studyconnect.server.model.dto;

public record AdminFollowDTO(
        long followerId,
        String followerName,
        long followingId,
        String followingName,
        long createdAt
) {
}
