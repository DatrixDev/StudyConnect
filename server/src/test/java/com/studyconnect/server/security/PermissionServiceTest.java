package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class PermissionServiceTest {
    private final AtomicLong now = new AtomicLong(1_000_000);
    private final InMemoryUserDAO users = new InMemoryUserDAO();
    private final InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
    private final PermissionService service = new PermissionService(rbac, users, now::get);

    PermissionServiceTest() {
        users.add(1, "an", "An");
        users.add(2, "binh", "Bình");
        users.add(3, "chi", "Chi");
    }

    @Test
    void readsRolesFromRbacTables() throws Exception {
        rbac.grant(1, DefaultRoles.USER, DefaultRoles.MODERATOR);
        UserAccess access = service.getAccess(1);
        assertFalse(access.legacy());
        assertEquals(List.of(DefaultRoles.MODERATOR, DefaultRoles.USER), access.roles());
        assertEquals(DefaultRoles.MODERATOR_RANK, access.maxRank());
        assertTrue(access.has(Permission.CONTENT_MODERATE));
        assertFalse(access.has(Permission.USER_LOCK));
        assertThrows(PermissionDeniedException.class, () -> service.require(1, Permission.USER_LOCK));
    }

    @Test
    void usersWithoutRoleRowsFallBackToLegacyColumn() throws Exception {
        users.setLegacyRole(2, "ADMIN");
        UserAccess admin = service.getAccess(2);
        assertTrue(admin.legacy());
        assertEquals(DefaultRoles.permissions(DefaultRoles.ADMIN), admin.permissions());
        UserAccess user = service.getAccess(3);
        assertEquals(List.of(DefaultRoles.USER), user.roles());
        assertTrue(user.has(Permission.AI_CHAT));
        assertFalse(user.has(Permission.CONTENT_MODERATE));
        assertTrue(service.getAccess(999).permissions().isEmpty(), "Người dùng không tồn tại không có quyền");
    }

    @Test
    void missingTablesUseCompatibilityModeAndRecheckLater() throws Exception {
        rbac.missingTables = true;
        users.setLegacyRole(1, "ADMIN");
        assertTrue(service.getAccess(1).has(Permission.USER_LOCK));
        assertFalse(service.isRbacAvailable());

        rbac.missingTables = false;
        rbac.grant(1, DefaultRoles.USER);
        service.invalidate(1);
        assertTrue(service.getAccess(1).legacy(), "Chưa tới lúc kiểm tra lại bảng RBAC");
        now.addAndGet(PermissionService.RBAC_RECHECK_MILLIS);
        service.invalidate(1);
        UserAccess access = service.getAccess(1);
        assertFalse(access.legacy());
        assertFalse(access.has(Permission.USER_LOCK), "RBAC thắng cột cũ khi đã có dữ liệu");
        assertTrue(service.isRbacAvailable());
    }

    @Test
    void disabledRolesGrantNothing() throws Exception {
        rbac.putRole("HELPER", 20, EnumSet.of(Permission.REPORT_VIEW));
        rbac.grant(1, DefaultRoles.USER, "HELPER");
        assertTrue(service.has(1, Permission.REPORT_VIEW));
        rbac.updateRole("HELPER", "HELPER", null, 20, "DISABLED");
        service.invalidate(1);
        assertFalse(service.has(1, Permission.REPORT_VIEW));
        assertEquals(List.of(DefaultRoles.USER), service.getAccess(1).roles());
    }

    @Test
    void cachesForAShortTimeAndNotifyChangedInvalidates() throws Exception {
        rbac.grant(1, DefaultRoles.USER);
        service.getAccess(1);
        service.getAccess(1);
        assertEquals(1, rbac.accessQueries);
        now.addAndGet(PermissionService.CACHE_TTL_MILLIS);
        service.getAccess(1);
        assertEquals(2, rbac.accessQueries);

        List<Collection<Long>> notified = new ArrayList<>();
        service.setChangeListener((ids, reason) -> notified.add(ids));
        rbac.grant(1, DefaultRoles.MODERATOR);
        service.notifyChanged(List.of(1L), "test");
        assertTrue(service.has(1, Permission.CONTENT_MODERATE));
        assertEquals(List.of(List.of(1L)), notified);
    }

    @Test
    void registeredUsersGetTheUserRole() throws Exception {
        service.onUserRegistered(3);
        assertEquals(List.of(DefaultRoles.USER), rbac.findRoleCodes(3));
        rbac.missingTables = true;
        assertDoesNotThrow(() -> service.onUserRegistered(2));
    }
}
