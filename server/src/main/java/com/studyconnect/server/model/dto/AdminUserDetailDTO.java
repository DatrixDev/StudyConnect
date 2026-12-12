package com.studyconnect.server.model.dto;

/** Số liệu hoạt động của một tài khoản, đếm trực tiếp từ database. */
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
