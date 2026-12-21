package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class AdminConsoleServiceTest {
    private static final long ADMIN = 11, MOD = 12, MEMBER = 13, OTHER = 14;
    private static List<Driver> originalDrivers;
    private static final Driver NO_DATABASE = new Driver() {
        @Override
        public Connection connect(String url, Properties info) {
            throw new AssertionError("AdminConsoleServiceTest must not open a JDBC connection");
        }

        @Override
        public boolean acceptsURL(String url) { return true; }

        @Override
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
            return new DriverPropertyInfo[0];
        }

        @Override
        public int getMajorVersion() { return 1; }

        @Override
        public int getMinorVersion() { return 0; }

        @Override
        public boolean jdbcCompliant() { return false; }

        @Override
        public Logger getParentLogger() { return Logger.getGlobal(); }
    };

    @BeforeAll
    static void forbidDatabaseConnections() throws SQLException {
        originalDrivers = Collections.list(DriverManager.getDrivers());
        for (Driver driver : originalDrivers) DriverManager.deregisterDriver(driver);
        DriverManager.registerDriver(NO_DATABASE);
    }

    @AfterAll
    static void restoreDrivers() throws SQLException {
        DriverManager.deregisterDriver(NO_DATABASE);
        for (Driver driver : originalDrivers) DriverManager.registerDriver(driver);
    }

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final InMemoryUserDAO users = new InMemoryUserDAO();
    private final InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
    private final PermissionService permissions = new PermissionService(rbac, users, now::get);
    private final AuditService audit = AuditService.logOnly();
    private final RoleManagementService roles = new RoleManagementService(rbac, users, permissions, audit);
    private AdminConsoleService console;

    @BeforeEach
    void setUp() {
        for (long id : new long[]{ADMIN, MOD, MEMBER, OTHER}) {
            users.add(id, "user" + id, "Người dùng " + id);
            users.setPassword(id, "mat-khau-" + id);
        }
        rbac.grant(ADMIN, DefaultRoles.ADMIN);
        rbac.grant(MOD, DefaultRoles.MODERATOR);
        rbac.grant(MEMBER, DefaultRoles.USER);
        rbac.grant(OTHER, DefaultRoles.USER);
        AuthService auth = new AuthService(users, SessionManager.getInstance(), new LoginRateLimiter(), audit);
        console = new AdminConsoleService(auth, users, permissions, audit, roles, now::get);
    }

    @Test
    void onlyAccountsWithAdministrativePermissionsCanOpenTheConsole() throws Exception {
        AdminConsoleService.LoginResult admin = console.login("user11", "mat-khau-11".toCharArray());
        assertTrue(admin.ok());
        assertEquals("user11", admin.session().username());
        assertTrue(admin.session().lastKnownAccess().has(Permission.USER_LOCK));

        AdminConsoleService.LoginResult moderator = console.login("user12", "mat-khau-12".toCharArray());
        assertTrue(moderator.ok(), "MODERATOR được vào để kiểm duyệt");
        assertFalse(moderator.session().lastKnownAccess().has(Permission.USER_VIEW));

        AdminConsoleService.LoginResult member = console.login("user13", "mat-khau-13".toCharArray());
        assertEquals(AdminConsoleService.Status.NO_ACCESS, member.status());
        assertNull(member.session());

        assertEquals(AdminConsoleService.Status.INVALID,
                console.login("user11", "sai".toCharArray()).status());
        assertEquals(AdminConsoleService.Status.INVALID,
                console.login("khong-ton-tai", "x".toCharArray()).status());
    }

    @Test
    void passwordArrayIsWipedAndRepeatedFailuresAreLimited() throws Exception {
        char[] password = "mat-khau-11".toCharArray();
        console.login("user11", password);
        assertArrayEquals(new char[password.length], password);

        for (int i = 0; i < 5; i++) console.login("user11", "sai".toCharArray());
        AdminConsoleService.LoginResult limited = console.login("user11", "mat-khau-11".toCharArray());
        assertEquals(AdminConsoleService.Status.RATE_LIMITED, limited.status());
        assertTrue(limited.message().contains("phút"));
    }

    @Test
    void sensitiveActionsRequireTheSameAdminToRetypeThePassword() throws Exception {
        AdminSession session = console.login("user11", "mat-khau-11".toCharArray()).session();
        char[] typed = "mat-khau-11".toCharArray();
        console.confirmPassword(session, typed, "Khôi phục thử");
        assertArrayEquals(new char[typed.length], typed, "mật khẩu nhập lại được xóa khỏi bộ nhớ");
        SecurityException wrong = assertThrows(SecurityException.class,
                () -> console.confirmPassword(session, "mat-khau-12".toCharArray(), "Khôi phục"));
        assertTrue(wrong.getMessage().startsWith("Xác nhận mật khẩu thất bại"));
        assertThrows(SecurityException.class, () -> console.confirmPassword(null, "x".toCharArray(), "Khôi phục"));
    }

    @Test
    void lockedAccountIsRejectedAfterThePasswordCheck() throws Exception {
        users.lock(ADMIN);
        assertEquals(AdminConsoleService.Status.INVALID, console.login("user11", "sai".toCharArray()).status());
        assertEquals(AdminConsoleService.Status.LOCKED, console.login("user11", "mat-khau-11".toCharArray()).status());
    }

    @Test
    void everyActionRechecksTheSession() throws Exception {
        AdminSession session = console.login("user11", "mat-khau-11".toCharArray()).session();
        assertTrue(console.require(session, Permission.USER_LOCK).has(Permission.USER_LOCK));
        assertThrows(PermissionDeniedException.class, () -> console.require(session, Permission.AUDIT_LOG_VIEW),
                "ADMIN không xem được nhật ký kiểm toán");
        assertThrows(SecurityException.class, () -> console.require(null, null));

        now.addAndGet(AdminSession.IDLE_TIMEOUT_MILLIS - 1);
        console.require(session, null);
        now.addAndGet(AdminSession.IDLE_TIMEOUT_MILLIS - 1);
        console.require(session, null);
        assertFalse(session.expired(), "Mỗi thao tác gia hạn phiên");
        now.addAndGet(AdminSession.IDLE_TIMEOUT_MILLIS);
        assertTrue(session.expired());
        SecurityException expired = assertThrows(SecurityException.class, () -> console.require(session, null));
        assertTrue(expired.getMessage().startsWith("Phiên quản trị"));
    }

    @Test
    void revokedOrLockedAdminsLoseTheConsoleImmediately() throws Exception {
        AdminSession session = console.login("user11", "mat-khau-11".toCharArray()).session();
        rbac.grant(ADMIN, DefaultRoles.USER);
        rbac.revokeRole(ADMIN, DefaultRoles.ADMIN, true);
        permissions.invalidate(ADMIN);
        SecurityException lost = assertThrows(SecurityException.class, () -> console.require(session, null));
        assertTrue(lost.getMessage().startsWith("Tài khoản không còn quyền quản trị"));

        AdminSession moderator = console.login("user12", "mat-khau-12".toCharArray()).session();
        users.lock(MOD);
        SecurityException locked = assertThrows(SecurityException.class, () -> console.require(moderator, null));
        assertTrue(locked.getMessage().startsWith("Tài khoản quản trị"));
    }

    @Test
    void firstSuperAdminNeedsTheTargetPasswordAndOnlyWorksOnce() throws Exception {
        assertFalse(console.hasActiveSuperAdmin());
        assertThrows(SecurityException.class, () -> console.verifyBootstrapAccount("user13", "sai".toCharArray()));

        AdminConsoleService.BootstrapCandidate candidate =
                console.verifyBootstrapAccount("user13", "mat-khau-13".toCharArray());
        assertEquals(MEMBER, candidate.userId());
        AdminConsoleService.LoginResult result = console.completeBootstrap(candidate, "os:tester");
        assertTrue(result.ok());
        assertTrue(result.session().lastKnownAccess().isSuperAdmin());
        assertTrue(console.hasActiveSuperAdmin());
        assertTrue(console.require(result.session(), Permission.AUDIT_LOG_VIEW).has(Permission.AUDIT_LOG_VIEW));

        assertThrows(IllegalStateException.class,
                () -> console.verifyBootstrapAccount("user14", "mat-khau-14".toCharArray()));
        assertThrows(IllegalStateException.class, () -> console.completeBootstrap(
                new AdminConsoleService.BootstrapCandidate(OTHER, "user14"), "os:tester"));
        assertFalse(permissions.getAccess(OTHER).isSuperAdmin());
    }
}
