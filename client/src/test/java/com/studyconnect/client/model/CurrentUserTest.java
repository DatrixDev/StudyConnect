package com.studyconnect.client.model;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.Permission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CurrentUserTest {
    @AfterEach
    void clear() {
        CurrentUser.clear();
    }

    private static AuthResponseDTO session(AccessDTO access) {
        AuthResponseDTO response = new AuthResponseDTO();
        response.setToken("token");
        response.setUser(new UserDTO(7, "an", "An", "an@example.invalid", null, true));
        response.setAccess(access);
        return response;
    }

    @Test
    void permissionsFromTheServerDecideWhatTheUiShows() {
        CurrentUser.setSession(session(new AccessDTO(7, List.of("MODERATOR"),
                List.of("POST_CREATE", "CONTENT_MODERATE", "UNKNOWN_FUTURE_PERMISSION"))));
        assertTrue(CurrentUser.isAccessKnown());
        assertTrue(CurrentUser.canModerateContent());
        assertTrue(CurrentUser.has(Permission.POST_CREATE));
        assertFalse(CurrentUser.has(Permission.AI_CHAT), "Không có trong danh sách thì không có quyền");
        assertEquals("Kiểm duyệt viên", CurrentUser.rolesText());

        AccessDTO reduced = new AccessDTO(7, List.of("USER"), List.of("POST_CREATE"));
        reduced.setReason("Vai trò Kiểm duyệt viên đã bị thu hồi.");
        CurrentUser.setAccess(reduced);
        assertFalse(CurrentUser.canModerateContent());
        assertEquals("Thành viên", CurrentUser.rolesText());
        CurrentUser.setAccess(null);
        assertFalse(CurrentUser.canModerateContent(), "null không xóa quyền đang có");
        assertTrue(CurrentUser.has(Permission.POST_CREATE));
    }

    @Test
    void oldServersFallBackToTheLegacyRole() {
        CurrentUser.setSession(session(null));
        assertFalse(CurrentUser.isAccessKnown());
        assertTrue(CurrentUser.has(Permission.AI_CHAT), "Server cũ không phân quyền nhóm người dùng");
        assertFalse(CurrentUser.canModerateContent());
        CurrentUser.setRole("ADMIN");
        assertTrue(CurrentUser.canModerateContent());
        assertFalse(CurrentUser.has(Permission.ROLE_MANAGE));
        assertEquals("Quản trị viên", CurrentUser.rolesText());
    }

    @Test
    void logoutClearsPermissions() {
        CurrentUser.setSession(session(new AccessDTO(7, List.of("ADMIN"), List.of("CONTENT_MODERATE"))));
        CurrentUser.clear();
        assertFalse(CurrentUser.isAccessKnown());
        assertFalse(CurrentUser.canModerateContent());
        assertTrue(CurrentUser.getRoles().isEmpty());
    }
}
