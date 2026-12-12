package com.studyconnect.client.model;

import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.UserDTO;

public final class CurrentUser {
    private static volatile String token;
    private static volatile UserDTO user;
    
    private static volatile String role;

    private CurrentUser() {
    }

    public static void setSession(AuthResponseDTO authResponse) {
        if (authResponse == null) {
            clear();
            return;
        }

        token = authResponse.getToken();
        user = authResponse.getUser();
        role = null;
    }

    public static String getToken() {
        return token;
    }

    public static UserDTO getUser() {
        return user;
    }

    
    public static void setUser(UserDTO updatedUser) {
        if (updatedUser != null) {
            user = updatedUser;
        }
    }

    public static long getUserId() {
        UserDTO current = user;
        return current == null ? 0L : current.getId();
    }

    public static void setRole(String newRole) {
        role = newRole;
    }

    public static boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }

    public static boolean isLoggedIn() {
        return token != null && !token.isBlank() && user != null;
    }

    public static void clear() {
        token = null;
        user = null;
        role = null;
    }
}
