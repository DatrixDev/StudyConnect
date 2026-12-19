package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoleManagementServiceTest {
    private static final long ROOT = 1, ROOT2 = 2, ADMIN = 3, MOD = 4, USER = 5, OTHER = 6;

    private final InMemoryUserDAO users = new InMemoryUserDAO();
    private final InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
    private final PermissionService permissions = new PermissionService(rbac, users);
    private final RoleManagementService roles = new RoleManagementService(rbac, users, permissions,
            AuditService.logOnly());
    private final List<String> changes = new ArrayList<>();

    RoleManagementServiceTest() {
        for (long id = 1; id <= 6; id++) users.add(id, "u" + id, "User " + id);
        rbac.grant(ROOT, DefaultRoles.USER, DefaultRoles.SUPER_ADMIN);
        rbac.grant(ADMIN, DefaultRoles.USER, DefaultRoles.ADMIN);
        rbac.grant(MOD, DefaultRoles.USER, DefaultRoles.MODERATOR);
        rbac.grant(USER, DefaultRoles.USER);
        rbac.grant(OTHER, DefaultRoles.USER);
        rbac.grant(ROOT2, DefaultRoles.USER);
        permissions.setChangeListener((ids, reason) -> changes.add(ids + ":" + reason));
    }

    private UserAccess access(long id) throws Exception {
        return permissions.getAccess(id);
    }

    private AuditService.Actor who(long id) {
        return AuditService.Actor.user(id, "u" + id, "127.0.0.1");
    }

    @Test
    void superAdminAssignsAndRevokesAndClientsAreNotified() throws Exception {
        assertTrue(roles.assignRole(access(ROOT), who(ROOT), USER, "moderator"));
        assertFalse(roles.assignRole(access(ROOT), who(ROOT), USER, DefaultRoles.MODERATOR), "Đã có vai trò");
        assertTrue(permissions.has(USER, Permission.CONTENT_MODERATE), "Cache được xóa sau khi đổi vai trò");
        assertEquals(1, changes.size());
        assertTrue(roles.revokeRole(access(ROOT), who(ROOT), USER, DefaultRoles.MODERATOR));
        assertFalse(permissions.has(USER, Permission.CONTENT_MODERATE));
        assertEquals(2, changes.size());
    }

    @Test
    void adminWithoutRoleManageCannotChangeRoles() {
        assertThrows(PermissionDeniedException.class,
                () -> roles.assignRole(access(ADMIN), who(ADMIN), USER, DefaultRoles.MODERATOR));
        assertThrows(PermissionDeniedException.class,
                () -> roles.assignRole(access(MOD), who(MOD), USER, DefaultRoles.MODERATOR));
        assertTrue(changes.isEmpty());
    }

    @Test
    void delegatedRoleManagerCannotEscalate() throws Exception {
        rbac.putRole("ROLE_OFFICER", 60, EnumSet.of(Permission.ROLE_MANAGE, Permission.REPORT_VIEW,
                Permission.CONTENT_MODERATE));
        rbac.grant(OTHER, "ROLE_OFFICER");
        UserAccess officer = access(OTHER);
        assertThrows(SecurityException.class, () -> roles.assignRole(officer, who(OTHER), USER, DefaultRoles.ADMIN),
                "Không cấp vai trò cao hơn mình");
        assertThrows(SecurityException.class,
                () -> roles.assignRole(officer, who(OTHER), USER, DefaultRoles.MODERATOR),
                "MODERATOR có quyền mà officer không có");
        rbac.putRole("HELPER", 20, EnumSet.of(Permission.REPORT_VIEW));
        assertTrue(roles.assignRole(officer, who(OTHER), USER, "HELPER"));
        assertThrows(SecurityException.class, () -> roles.revokeRole(officer, who(OTHER), ADMIN, DefaultRoles.ADMIN),
                "Không thao tác với người có rank cao hơn");
        assertThrows(SecurityException.class, () -> roles.assignRole(officer, who(OTHER), OTHER, "HELPER"),
                "Không tự đổi vai trò của mình");
    }

    @Test
    void cannotRemoveTheLastActiveSuperAdminOrLastRole() throws Exception {
        assertThrows(SecurityException.class,
                () -> roles.revokeRole(access(ROOT), who(ROOT), ROOT, DefaultRoles.SUPER_ADMIN));
        assertTrue(roles.assignRole(access(ROOT), who(ROOT), ROOT2, DefaultRoles.SUPER_ADMIN));
        assertTrue(roles.revokeRole(access(ROOT2), who(ROOT2), ROOT, DefaultRoles.SUPER_ADMIN));
        assertThrows(PermissionDeniedException.class,
                () -> roles.revokeRole(access(ROOT), who(ROOT), ROOT2, DefaultRoles.SUPER_ADMIN),
                "ROOT không còn là SUPER_ADMIN nên không có ROLE_MANAGE");
        assertThrows(IllegalStateException.class,
                () -> roles.revokeRole(access(ROOT2), who(ROOT2), USER, DefaultRoles.USER), "Vai trò cuối cùng");
    }

    @Test
    void lockedSuperAdminDoesNotCountAsActive() throws Exception {
        assertTrue(roles.assignRole(access(ROOT), who(ROOT), ROOT2, DefaultRoles.SUPER_ADMIN));
        users.lock(ROOT2);
        assertThrows(IllegalStateException.class, () -> roles.checkAccountStatusChange(access(ROOT2), ROOT, true));
        assertThrows(IllegalStateException.class,
                () -> roles.revokeRole(access(ROOT2), who(ROOT2), ROOT, DefaultRoles.SUPER_ADMIN));
    }

    @Test
    void accountStatusChangesRespectRank() throws Exception {
        assertDoesNotThrow(() -> roles.checkAccountStatusChange(access(ADMIN), USER, true));
        assertDoesNotThrow(() -> roles.checkAccountStatusChange(access(ADMIN), MOD, true));
        assertThrows(SecurityException.class, () -> roles.checkAccountStatusChange(access(ADMIN), ROOT, true));
        assertThrows(SecurityException.class, () -> roles.checkAccountStatusChange(access(ADMIN), ADMIN, true));
        assertThrows(PermissionDeniedException.class, () -> roles.checkAccountStatusChange(access(MOD), USER, true));
        assertThrows(PermissionDeniedException.class,
                () -> roles.checkAccountStatusChange(access(ROOT2), ROOT, true),
                "ROOT2 chỉ là USER: thiếu quyền trước khi tới kiểm tra SUPER_ADMIN cuối cùng");
    }

    @Test
    void bootstrapOnlyWhenNoActiveSuperAdmin() throws Exception {
        AuditService.Actor operator = AuditService.Actor.operator("vps-operator");
        assertThrows(IllegalStateException.class, () -> roles.bootstrapSuperAdmin(operator, USER));
        users.lock(ROOT);
        roles.bootstrapSuperAdmin(operator, USER);
        assertTrue(access(USER).isSuperAdmin());
        assertThrows(IllegalStateException.class, () -> roles.bootstrapSuperAdmin(operator, OTHER));
    }

    @Test
    void customRolesAreValidatedAndSystemRolesProtected() throws Exception {
        UserAccess root = access(ROOT);
        roles.createRole(root, who(ROOT), "report_team", "Đội báo cáo", null, 30,
                EnumSet.of(Permission.REPORT_VIEW, Permission.REPORT_HANDLE));
        assertEquals(EnumSet.of(Permission.REPORT_VIEW, Permission.REPORT_HANDLE),
                rbac.findRole("REPORT_TEAM").orElseThrow().permissions());
        assertThrows(IllegalArgumentException.class,
                () -> roles.createRole(root, who(ROOT), "ADMIN", "x", null, 30, EnumSet.noneOf(Permission.class)));
        assertThrows(IllegalArgumentException.class,
                () -> roles.createRole(root, who(ROOT), "x!", "x", null, 30, EnumSet.noneOf(Permission.class)));
        assertThrows(IllegalArgumentException.class,
                () -> roles.updateRole(root, who(ROOT), DefaultRoles.SUPER_ADMIN, "x", null, 100, true,
                        EnumSet.noneOf(Permission.class)));
        assertThrows(IllegalArgumentException.class,
                () -> roles.updateRole(root, who(ROOT), DefaultRoles.USER, "Người dùng", null, 10, false,
                        DefaultRoles.permissions(DefaultRoles.USER)));
        assertThrows(PermissionDeniedException.class,
                () -> roles.createRole(access(ADMIN), who(ADMIN), "MINE", "x", null, 10, EnumSet.noneOf(Permission.class)));

        rbac.grant(USER, "REPORT_TEAM");
        changes.clear();
        roles.updateRole(root, who(ROOT), "REPORT_TEAM", "Đội báo cáo", null, 30, true,
                EnumSet.of(Permission.REPORT_VIEW));
        assertFalse(permissions.has(USER, Permission.REPORT_HANDLE));
        assertEquals(1, changes.size(), "Người giữ vai trò được báo đổi quyền");
    }
}
