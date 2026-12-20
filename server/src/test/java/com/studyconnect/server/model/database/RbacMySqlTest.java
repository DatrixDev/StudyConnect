package com.studyconnect.server.model.database;

import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.AuditLogDAO;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.SecurityEventDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.security.AdminConsoleService;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.DefaultRoles;
import com.studyconnect.server.security.RoleManagementService;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.util.PasswordUtils;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.util.ServerConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm tra SQL của RbacDAO/AuditLogDAO/SecurityEventDAO trên MySQL thật đã chạy V10.
 * GHI DỮ LIỆU (tạo rồi xóa tài khoản thử) nên chỉ chạy khi chỉ định rõ một database localhost:
 * <pre>
 * mvn test -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect
 *          -Dtest=RbacMySqlTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * Tùy chọn: -Dstudyconnect.test.mysql.rbac.user (mặc định root), mật khẩu qua biến môi trường
 * STUDYCONNECT_DB_PASSWORD. Không bao giờ trỏ vào database production.
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class RbacMySqlTest {
    private static final List<Long> created = new ArrayList<>();
    private static final String PREFIX = "rbt_" + UUID.randomUUID().toString().substring(0, 8);

    @BeforeAll
    static void configure() {
        ServerConfig config = ServerConfig.current().copy();
        config.set("db.url", System.getProperty("studyconnect.test.mysql.rbac.url"));
        config.set("db.username", System.getProperty("studyconnect.test.mysql.rbac.user", "root"));
        config.setDbPassword(null, true);
        DatabaseConnection.configure(config);
    }

    @AfterAll
    static void cleanup() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("DELETE FROM users WHERE id = ?")) {
            for (long id : created) {
                statement.setLong(1, id);
                statement.executeUpdate();
            }
        } finally {
            DatabaseConnection.configure(ServerConfig.current());
        }
    }

    private static long newUser(String suffix) throws SQLException {
        return newUser(suffix, "1:AAAA:AAAA");
    }

    private static long newUser(String suffix, String passwordHash) throws SQLException {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(PREFIX + suffix);
        dto.setEmail(PREFIX + suffix + "@example.invalid");
        dto.setFullName("RBAC test " + suffix);
        long id = new UserDAO().createUser(dto, passwordHash).getId();
        created.add(id);
        return id;
    }

    @Test
    void schemaLedgerReportsV10() throws Exception {
        SchemaStatus.Result status = SchemaStatus.read();
        assertFalse(status.ledgerMissing());
        assertTrue(status.version() >= SchemaStatus.REQUIRED_VERSION, status.describe());
        assertTrue(status.upToDate());
    }

    /** Spec §35: nhật ký kiểm toán chỉ ghi thêm; database chặn mọi lệnh sửa/xóa kể cả khi đi vòng qua ứng dụng. */
    @Test
    void auditLogRejectsUpdateAndDeleteAtTheDatabase() throws Exception {
        String marker = PREFIX + "-append-only";
        new AuditLogDAO().insert(new AuditLogDAO.Entry(null, "SYSTEM", "rbac-mysql-test", "TEST_APPEND_ONLY",
                null, null, "SUCCESS", marker, null));
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE audit_logs SET detail = 'sửa' WHERE detail = ?");
             PreparedStatement delete = connection.prepareStatement("DELETE FROM audit_logs WHERE detail = ?")) {
            update.setString(1, marker);
            SQLException updateBlocked = assertThrows(SQLException.class, update::executeUpdate);
            assertTrue(updateBlocked.getMessage().contains("chi cho phep ghi them"), updateBlocked.getMessage());
            delete.setString(1, marker);
            SQLException deleteBlocked = assertThrows(SQLException.class, delete::executeUpdate);
            assertTrue(deleteBlocked.getMessage().contains("chi cho phep ghi them"), deleteBlocked.getMessage());
        }
        assertTrue(new AuditLogDAO().findRecent(500).stream().anyMatch(row -> marker.equals(row.detail())),
                "dòng nhật ký vẫn còn nguyên");
    }

    @Test
    void serverGuiAdminLoginUsesRolesAndWritesTheAuditLog() throws Exception {
        RbacDAO rbac = new RbacDAO();
        UserDAO users = new UserDAO();
        PermissionService permissions = new PermissionService(rbac, users);
        AuditService audit = AuditService.getDefault();
        RoleManagementService roles = new RoleManagementService(rbac, users, permissions, audit);
        AdminConsoleService console = new AdminConsoleService(new AuthService(users, SessionManager.getInstance()),
                users, permissions, audit, roles);
        String hash = PasswordUtils.hash("gui-test-password");
        long adminId = newUser("g", hash);
        long memberId = newUser("h", hash);
        rbac.assignRole(adminId, DefaultRoles.ADMIN, null);
        rbac.ensureDefaultRole(memberId);

        AdminConsoleService.LoginResult admin = console.login(PREFIX + "g", "gui-test-password".toCharArray());
        assertTrue(admin.ok(), String.valueOf(admin.message()));
        assertTrue(console.require(admin.session(), Permission.USER_LOCK).has(Permission.USER_LOCK));
        assertThrows(SecurityException.class, () -> console.require(admin.session(), Permission.AUDIT_LOG_VIEW));
        assertEquals(AdminConsoleService.Status.NO_ACCESS,
                console.login(PREFIX + "h", "gui-test-password".toCharArray()).status());

        List<AuditLogDAO.Row> rows = new AuditLogDAO().findRecent(200);
        assertTrue(rows.stream().anyMatch(row -> "ADMIN_LOGIN".equals(row.action()) && Long.valueOf(adminId)
                .equals(row.actorUserId()) && "SUCCESS".equals(row.result()) && "server-gui".equals(row.sourceIp())));
        assertTrue(rows.stream().anyMatch(row -> "ADMIN_ACTION".equals(row.action()) && Long.valueOf(adminId)
                .equals(row.actorUserId()) && "DENIED".equals(row.result())));
        assertTrue(rows.stream().anyMatch(row -> "ADMIN_LOGIN".equals(row.action()) && Long.valueOf(memberId)
                .equals(row.actorUserId()) && "DENIED".equals(row.result())));

        if (roles.hasActiveSuperAdmin()) {
            assertThrows(IllegalStateException.class,
                    () -> console.verifyBootstrapAccount(PREFIX + "h", "gui-test-password".toCharArray()));
        } else {
            AdminConsoleService.BootstrapCandidate candidate =
                    console.verifyBootstrapAccount(PREFIX + "h", "gui-test-password".toCharArray());
            AdminConsoleService.LoginResult boss = console.completeBootstrap(candidate, "os:rbac-mysql-test");
            assertTrue(boss.session().lastKnownAccess().isSuperAdmin());
            assertEquals("ADMIN", users.findLegacyRole(memberId).orElseThrow());
            assertTrue(new SecurityEventDAO().findRecent(50).stream().anyMatch(event ->
                    "SUPER_ADMIN_BOOTSTRAP".equals(event.eventType()) && Long.valueOf(memberId).equals(event.userId())));
            assertThrows(IllegalStateException.class,
                    () -> console.verifyBootstrapAccount(PREFIX + "g", "gui-test-password".toCharArray()));
        }
    }

    @Test
    void roleAssignmentKeepsLegacyColumnInSync() throws Exception {
        RbacDAO rbac = new RbacDAO();
        UserDAO users = new UserDAO();
        long id = newUser("a");
        assertTrue(rbac.findAccess(id).isEmpty(), "Tài khoản mới chưa có dòng user_roles");
        rbac.ensureDefaultRole(id);
        rbac.ensureDefaultRole(id);
        assertEquals(List.of(DefaultRoles.USER), rbac.findRoleCodes(id));

        assertTrue(rbac.assignRole(id, DefaultRoles.ADMIN, null));
        assertFalse(rbac.assignRole(id, DefaultRoles.ADMIN, null));
        assertEquals("ADMIN", users.findLegacyRole(id).orElseThrow());
        RbacDAO.AccessRow access = rbac.findAccess(id).orElseThrow();
        assertEquals(DefaultRoles.ADMIN_RANK, access.maxRank());
        assertEquals(DefaultRoles.permissions(DefaultRoles.ADMIN), access.permissions());

        assertTrue(rbac.revokeRole(id, DefaultRoles.ADMIN, true));
        assertEquals("USER", users.findLegacyRole(id).orElseThrow());
        assertThrows(IllegalStateException.class, () -> rbac.revokeRole(id, DefaultRoles.USER, true));
        assertFalse(rbac.revokeRole(id, DefaultRoles.MODERATOR, true));
        assertThrows(java.util.NoSuchElementException.class, () -> rbac.assignRole(id, "NO_SUCH_ROLE", null));
    }

    @Test
    void legacyAdminIsMaterializedBeforeAChange() throws Exception {
        RbacDAO rbac = new RbacDAO();
        long id = newUser("b");
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?")) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
        PermissionService permissions = new PermissionService(rbac, new UserDAO());
        assertTrue(permissions.getAccess(id).legacy());
        assertTrue(permissions.has(id, Permission.USER_LOCK));
        assertTrue(rbac.assignRole(id, DefaultRoles.MODERATOR, null));
        assertEquals(List.of(DefaultRoles.ADMIN, DefaultRoles.MODERATOR), rbac.findRoleCodes(id),
                "Vai trò ADMIN cũ được giữ khi gán thêm vai trò");
    }

    @Test
    void customRolePermissionsAndElevatedUsers() throws Exception {
        RbacDAO rbac = new RbacDAO();
        String code = PREFIX.toUpperCase() + "_ROLE";
        long id = newUser("c");
        rbac.ensureDefaultRole(id);
        try {
            rbac.createRole(code, "Vai trò thử", null, 15, null);
            assertThrows(IllegalStateException.class, () -> rbac.createRole(code, "x", null, 15, null));
            rbac.replaceRolePermissions(code, EnumSet.of(Permission.REPORT_VIEW, Permission.REPORT_HANDLE), null);
            rbac.assignRole(id, code, null);
            assertTrue(rbac.findAccess(id).orElseThrow().permissions().contains(Permission.REPORT_HANDLE));
            assertTrue(rbac.findElevatedUsers().stream().anyMatch(row -> row.userId() == id));
            assertTrue(rbac.findUserIdsWithRole(code).contains(id));
            rbac.updateRole(code, "Vai trò thử", null, 15, "DISABLED");
            assertFalse(rbac.findAccess(id).orElseThrow().permissions().contains(Permission.REPORT_HANDLE));
            assertEquals(0, rbac.countActiveHolders(code));
            assertEquals(1, rbac.findRole(code).orElseThrow().memberCount());
            assertTrue(rbac.findRoles().size() >= 5);
        } finally {
            try (Connection connection = DatabaseConnection.getConnection()) {
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE ur FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.code = ?")) {
                    statement.setString(1, code);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement("DELETE FROM roles WHERE code = ?")) {
                    statement.setString(1, code);
                    statement.executeUpdate();
                }
            }
        }
    }

    @Test
    void lastActiveSuperAdminIsProtected() throws Exception {
        RbacDAO rbac = new RbacDAO();
        int before = rbac.countActiveHolders(DefaultRoles.SUPER_ADMIN);
        long first = newUser("d");
        long second = newUser("e");
        rbac.ensureDefaultRole(first);
        rbac.ensureDefaultRole(second);
        rbac.assignRole(first, DefaultRoles.SUPER_ADMIN, null);
        rbac.assignRole(second, DefaultRoles.SUPER_ADMIN, null);
        assertEquals(before + 2, rbac.countActiveHolders(DefaultRoles.SUPER_ADMIN));
        assertTrue(rbac.revokeRole(second, DefaultRoles.SUPER_ADMIN, true));
        if (before == 0) {
            assertThrows(IllegalStateException.class, () -> rbac.revokeRole(first, DefaultRoles.SUPER_ADMIN, true));
        }
        assertTrue(rbac.revokeRole(first, DefaultRoles.SUPER_ADMIN, false));
    }

    @Test
    void auditLogIsAppendOnlyAndEventsAreReadable() throws Exception {
        long actor = newUser("f");
        String action = "TEST_" + PREFIX.toUpperCase();
        new AuditLogDAO().insert(new AuditLogDAO.Entry(actor, "USER", PREFIX, action, "USER", "1", "SUCCESS",
                "kiểm thử", "127.0.0.1"));
        AuditLogDAO.Row row = new AuditLogDAO().findRecent(50).stream()
                .filter(candidate -> action.equals(candidate.action())).findFirst().orElseThrow();
        assertEquals(actor, row.actorUserId());
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement update = connection.prepareStatement("UPDATE audit_logs SET detail = 'x' WHERE id = ?")) {
                update.setLong(1, row.id());
                assertThrows(SQLException.class, update::executeUpdate);
            }
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM audit_logs WHERE id = ?")) {
                delete.setLong(1, row.id());
                assertThrows(SQLException.class, delete::executeUpdate);
            }
        }
        new SecurityEventDAO().insert(new SecurityEventDAO.Entry("TEST_EVENT", "INFO", actor, PREFIX,
                "127.0.0.1", "kiểm thử"));
        assertTrue(new SecurityEventDAO().findRecent(50).stream()
                .anyMatch(event -> PREFIX.equals(event.loginName())));
    }
}
