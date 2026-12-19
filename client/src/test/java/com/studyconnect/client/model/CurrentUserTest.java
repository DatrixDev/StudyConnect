package com.studyconnect.client.model;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.RestrictionDTO;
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

    @Test
    void activeRestrictionsBlockOnlyThatPermissionAndExplainWhy() {
        AccessDTO access = new AccessDTO(7, List.of("USER"), List.of("POST_CREATE", "COMMENT_CREATE"));
        long now = System.currentTimeMillis();
        access.setRestrictions(List.of(
                new RestrictionDTO(1, "COMMENT_CREATE", "Spam bình luận", now - 1000, now + 90 * 60_000L),
                new RestrictionDTO(2, "POST_CREATE", "Đã hết hạn", now - 10_000, now - 1000)));
        CurrentUser.setSession(session(access));

        assertFalse(CurrentUser.has(Permission.COMMENT_CREATE));
        assertTrue(CurrentUser.has(Permission.POST_CREATE), "hạn chế đã hết hạn không còn tác dụng");
        assertEquals(1, CurrentUser.activeRestrictions().size());
        String message = CurrentUser.restrictionMessage(Permission.COMMENT_CREATE);
        assertNotNull(message);
        assertTrue(message.contains("Spam bình luận") && message.contains("còn 1 giờ"), message);
        assertNull(CurrentUser.restrictionMessage(Permission.POST_CREATE));

        AccessDTO lifted = new AccessDTO(7, List.of("USER"), List.of("POST_CREATE", "COMMENT_CREATE"));
        CurrentUser.setAccess(lifted);
        assertTrue(CurrentUser.has(Permission.COMMENT_CREATE));
        assertTrue(CurrentUser.activeRestrictions().isEmpty());
    }

    @Test
    void indefiniteRestrictionWinsOverATimedOne() {
        AccessDTO access = new AccessDTO(7, List.of("USER"), List.of("MESSAGE_SEND"));
        long now = System.currentTimeMillis();
        access.setRestrictions(List.of(new RestrictionDTO(1, "MESSAGE_SEND", "Lần 1", now, now + 60_000L),
                new RestrictionDTO(2, "MESSAGE_SEND", "Lần 2", now, 0)));
        CurrentUser.setSession(session(access));
        assertEquals(2, CurrentUser.restriction(Permission.MESSAGE_SEND).orElseThrow().getId());
        assertTrue(CurrentUser.restrictionMessage(Permission.MESSAGE_SEND).contains("vô thời hạn"));
    }
}
