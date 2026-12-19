package com.studyconnect.server.model.dto;


public record AdminUserDetailDTO(
        long userId,
        long visiblePosts,
        long hiddenPosts,
        long comments,
        long likesGiven,
        long followers,
        long following,
        long messagesSent,
        long messagesReceived,
        long calls,
        long attachments
) {
}
