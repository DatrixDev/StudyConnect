package com.studyconnect.server.model.dto;

public record AdminUserDTO(
        long id,
        String username,
        String fullName,
        String email,
        String avatarUrl,
        String role,
        String status,
        boolean online,
        long lastSeen,
        long createdAt
) {
    public AdminUserDTO withOnline(boolean currentOnline) {
        return new AdminUserDTO(
                id,
                username,
                fullName,
                email,
                avatarUrl,
                role,
                status,
                currentOnline,
                lastSeen,
                createdAt
        );
    }
}
