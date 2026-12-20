package com.studyconnect.server.model.dao;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.security.DefaultRoles;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * Truy cập các bảng RBAC của migration V10 (roles, permissions, role_permissions, user_roles).
 * Mọi thay đổi vai trò của người dùng đồng bộ lại cột cũ {@code users.role} trong cùng transaction.
 */
public class RbacDAO {

    /** Một vai trò kèm quyền và số người dùng đang giữ. */
    public record RoleRow(long id, String code, String name, String description, int rankLevel, boolean system,
                          String status, Set<Permission> permissions, int memberCount) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    /** Dữ liệu RBAC của một người dùng; {@code roles} chỉ gồm vai trò ACTIVE. */
    public record AccessRow(List<String> roles, int maxRank, Set<Permission> permissions) {
    }

    /** Người dùng có ít nhất một vai trò khác USER. */
    public record ElevatedUserRow(long userId, String username, String fullName, String accountStatus,
                                  List<String> roles) {
    }

    /** True khi lỗi là do chưa chạy migration V10 (bảng không tồn tại). */
    public static boolean isMissingTable(SQLException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql
                    && ("42S02".equals(sql.getSQLState()) || sql.getErrorCode() == 1146)) {
                return true;
            }
            if (cause.getCause() == cause) break;
        }
        return false;
    }

    /**
     * Vai trò và quyền của người dùng. Rỗng khi người dùng chưa có dòng user_roles nào
     * (khi đó PermissionService dùng cột cũ users.role).
     */
    public Optional<AccessRow> findAccess(long userId) throws SQLException {
        String sql = """
                SELECT r.code, r.rank_level, r.status, p.code AS permission_code
                FROM user_roles ur
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN role_permissions rp ON rp.role_id = r.id
                LEFT JOIN permissions p ON p.id = rp.permission_id
                WHERE ur.user_id = ?
                ORDER BY r.rank_level DESC, r.code
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                boolean any = false;
                Set<String> roles = new LinkedHashSet<>();
                EnumSet<Permission> permissions = EnumSet.noneOf(Permission.class);
                int maxRank = 0;
                while (result.next()) {
                    any = true;
                    if (!"ACTIVE".equals(result.getString("status"))) continue;
                    roles.add(result.getString("code"));
                    maxRank = Math.max(maxRank, result.getInt("rank_level"));
                    Permission permission = Permission.fromCode(result.getString("permission_code"));
                    if (permission != null) permissions.add(permission);
                }
                if (!any) return Optional.empty();
                return Optional.of(new AccessRow(new ArrayList<>(roles), maxRank, permissions));
            }
        }
    }

    public List<RoleRow> findRoles() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findRoles(connection, null);
        }
    }

    public Optional<RoleRow> findRole(String code) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            List<RoleRow> rows = findRoles(connection, code);
            return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
        }
    }

    private List<RoleRow> findRoles(Connection connection, String onlyCode) throws SQLException {
        String sql = """
                SELECT r.id, r.code, r.name, r.description, r.rank_level, r.is_system, r.status,
                       (SELECT COUNT(*) FROM user_roles ur WHERE ur.role_id = r.id) AS member_count,
                       p.code AS permission_code
                FROM roles r
                LEFT JOIN role_permissions rp ON rp.role_id = r.id
                LEFT JOIN permissions p ON p.id = rp.permission_id
                """ + (onlyCode == null ? "" : "WHERE r.code = ?\n") + """
                ORDER BY r.rank_level DESC, r.code
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            if (onlyCode != null) statement.setString(1, onlyCode);
            try (ResultSet result = statement.executeQuery()) {
                Map<Long, RoleRow> rows = new LinkedHashMap<>();
                Map<Long, EnumSet<Permission>> permissions = new LinkedHashMap<>();
                while (result.next()) {
                    long id = result.getLong("id");
                    EnumSet<Permission> set = permissions.computeIfAbsent(id, key -> EnumSet.noneOf(Permission.class));
                    Permission permission = Permission.fromCode(result.getString("permission_code"));
                    if (permission != null) set.add(permission);
                    rows.putIfAbsent(id, new RoleRow(id, result.getString("code"), result.getString("name"),
                            result.getString("description"), result.getInt("rank_level"),
                            result.getBoolean("is_system"), result.getString("status"), set,
                            result.getInt("member_count")));
                }
                List<RoleRow> list = new ArrayList<>(rows.size());
                for (RoleRow row : rows.values()) {
                    list.add(new RoleRow(row.id(), row.code(), row.name(), row.description(), row.rankLevel(),
                            row.system(), row.status(), Set.copyOf(permissions.get(row.id())), row.memberCount()));
                }
                return list;
            }
        }
    }

    /** Mã mọi vai trò (kể cả DISABLED) mà người dùng đang được gán. */
    public List<String> findRoleCodes(long userId) throws SQLException {
        String sql = """
                SELECT r.code FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                WHERE ur.user_id = ? ORDER BY r.rank_level DESC, r.code
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                List<String> codes = new ArrayList<>();
                while (result.next()) codes.add(result.getString(1));
                return codes;
            }
        }
    }

    public List<ElevatedUserRow> findElevatedUsers() throws SQLException {
        String sql = """
                SELECT u.id, u.username, u.full_name, u.status, r.code
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                WHERE u.id IN (SELECT ur2.user_id FROM user_roles ur2 JOIN roles r2 ON r2.id = ur2.role_id
                               WHERE r2.code <> 'USER')
                ORDER BY u.username, r.rank_level DESC
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            Map<Long, ElevatedUserRow> rows = new LinkedHashMap<>();
            while (result.next()) {
                long id = result.getLong("id");
                ElevatedUserRow row = rows.get(id);
                if (row == null) {
                    row = new ElevatedUserRow(id, result.getString("username"), result.getString("full_name"),
                            result.getString("status"), new ArrayList<>());
                    rows.put(id, row);
                }
                row.roles().add(result.getString("code"));
            }
            List<ElevatedUserRow> list = new ArrayList<>(rows.size());
            for (ElevatedUserRow row : rows.values()) {
                list.add(new ElevatedUserRow(row.userId(), row.username(), row.fullName(), row.accountStatus(),
                        List.copyOf(row.roles())));
            }
            return list;
        }
    }

    /** Số tài khoản ACTIVE đang giữ vai trò (vai trò phải ACTIVE). */
    public int countActiveHolders(String roleCode) throws SQLException {
        String sql = """
                SELECT COUNT(*) FROM user_roles ur
                JOIN roles r ON r.id = ur.role_id
                JOIN users u ON u.id = ur.user_id
                WHERE r.code = ? AND r.status = 'ACTIVE' AND u.status = 'ACTIVE'
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, roleCode);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    public List<Long> findUserIdsWithRole(String roleCode) throws SQLException {
        String sql = "SELECT ur.user_id FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.code = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, roleCode);
            try (ResultSet result = statement.executeQuery()) {
                List<Long> ids = new ArrayList<>();
                while (result.next()) ids.add(result.getLong(1));
                return ids;
            }
        }
    }

    /** Gán vai trò mặc định USER cho tài khoản mới; không làm gì nếu đã có vai trò. */
    public void ensureDefaultRole(long userId) throws SQLException {
        String sql = """
                INSERT INTO user_roles (user_id, role_id)
                SELECT ?, r.id FROM roles r
                WHERE r.code = 'USER'
                  AND NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.executeUpdate();
        }
    }

    /**
     * Gán vai trò. Nếu người dùng chưa có dòng user_roles nào thì trước tiên ghi vai trò suy ra từ
     * users.role để không làm mất quyền cũ.
     *
     * @return false nếu người dùng đã có vai trò này
     */
    public boolean assignRole(long userId, String roleCode, Long assignedBy) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                requireUser(connection, userId);
                long roleId = requireRoleId(connection, roleCode);
                materializeLegacyRole(connection, userId);
                int inserted;
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT IGNORE INTO user_roles (user_id, role_id, assigned_by) VALUES (?, ?, ?)")) {
                    statement.setLong(1, userId);
                    statement.setLong(2, roleId);
                    setNullableLong(statement, 3, assignedBy);
                    inserted = statement.executeUpdate();
                }
                syncLegacyRole(connection, userId);
                connection.commit();
                return inserted == 1;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    /**
     * Thu hồi vai trò trong một transaction có khóa dòng.
     *
     * @param keepActiveSuperAdmin nếu true, từ chối khi thao tác làm hệ thống không còn SUPER_ADMIN ACTIVE
     * @return false nếu người dùng không có vai trò này
     * @throws IllegalStateException khi vi phạm ràng buộc (vai trò cuối cùng, SUPER_ADMIN cuối cùng)
     */
    public boolean revokeRole(long userId, String roleCode, boolean keepActiveSuperAdmin) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                requireUser(connection, userId);
                long roleId = requireRoleId(connection, roleCode);
                materializeLegacyRole(connection, userId);
                List<Long> held = new ArrayList<>();
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT role_id FROM user_roles WHERE user_id = ? FOR UPDATE")) {
                    statement.setLong(1, userId);
                    try (ResultSet result = statement.executeQuery()) {
                        while (result.next()) held.add(result.getLong(1));
                    }
                }
                if (!held.contains(roleId)) {
                    connection.rollback();
                    return false;
                }
                if (held.size() == 1) {
                    throw new IllegalStateException("Người dùng phải còn ít nhất một vai trò.");
                }
                if (keepActiveSuperAdmin && DefaultRoles.SUPER_ADMIN.equals(roleCode)
                        && countOtherActiveSuperAdmins(connection, userId) == 0) {
                    throw new IllegalStateException("Không thể thu hồi SUPER_ADMIN cuối cùng của hệ thống.");
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM user_roles WHERE user_id = ? AND role_id = ?")) {
                    statement.setLong(1, userId);
                    statement.setLong(2, roleId);
                    statement.executeUpdate();
                }
                syncLegacyRole(connection, userId);
                connection.commit();
                return true;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    /** Số SUPER_ADMIN ACTIVE khác {@code excludedUserId}, có khóa dòng để tránh hai thao tác đồng thời. */
    private int countOtherActiveSuperAdmins(Connection connection, long excludedUserId) throws SQLException {
        String sql = """
                SELECT ur.user_id FROM user_roles ur
                JOIN roles r ON r.id = ur.role_id
                JOIN users u ON u.id = ur.user_id
                WHERE r.code = 'SUPER_ADMIN' AND r.status = 'ACTIVE' AND u.status = 'ACTIVE' AND ur.user_id <> ?
                FOR UPDATE
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, excludedUserId);
            try (ResultSet result = statement.executeQuery()) {
                int count = 0;
                while (result.next()) count++;
                return count;
            }
        }
    }

    public long createRole(String code, String name, String description, int rankLevel, Long createdBy)
            throws SQLException {
        String sql = """
                INSERT INTO roles (code, name, description, rank_level, is_system, created_by)
                VALUES (?, ?, ?, ?, FALSE, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, code);
            statement.setString(2, name);
            statement.setString(3, description);
            statement.setInt(4, rankLevel);
            setNullableLong(statement, 5, createdBy);
            try {
                statement.executeUpdate();
            } catch (SQLException exception) {
                if (exception.getErrorCode() == 1062) throw new IllegalStateException("Mã vai trò đã tồn tại.");
                throw exception;
            }
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID vai trò");
                return keys.getLong(1);
            }
        }
    }

    public boolean updateRole(String code, String name, String description, int rankLevel, String status)
            throws SQLException {
        String sql = "UPDATE roles SET name = ?, description = ?, rank_level = ?, status = ? WHERE code = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            statement.setString(2, description);
            statement.setInt(3, rankLevel);
            statement.setString(4, status);
            statement.setString(5, code);
            return statement.executeUpdate() == 1;
        }
    }

    /** Thay toàn bộ quyền của vai trò trong một transaction. */
    public void replaceRolePermissions(String roleCode, Set<Permission> permissions, Long grantedBy)
            throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                long roleId = requireRoleId(connection, roleCode);
                try (PreparedStatement delete = connection.prepareStatement(
                        "DELETE FROM role_permissions WHERE role_id = ?")) {
                    delete.setLong(1, roleId);
                    delete.executeUpdate();
                }
                if (!permissions.isEmpty()) {
                    try (PreparedStatement insert = connection.prepareStatement("""
                            INSERT INTO role_permissions (role_id, permission_id, granted_by)
                            SELECT ?, p.id, ? FROM permissions p WHERE p.code = ?
                            """)) {
                        for (Permission permission : permissions) {
                            insert.setLong(1, roleId);
                            setNullableLong(insert, 2, grantedBy);
                            insert.setString(3, permission.name());
                            insert.addBatch();
                        }
                        insert.executeBatch();
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    private static void requireUser(Connection connection, long userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM users WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new NoSuchElementException("Không tìm thấy người dùng.");
            }
        }
    }

    private static long requireRoleId(Connection connection, String roleCode) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT id FROM roles WHERE code = ?")) {
            statement.setString(1, roleCode);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new NoSuchElementException("Không tìm thấy vai trò " + roleCode + ".");
                return result.getLong(1);
            }
        }
    }

    private static void materializeLegacyRole(Connection connection, long userId) throws SQLException {
        String sql = """
                INSERT INTO user_roles (user_id, role_id)
                SELECT u.id, r.id FROM users u JOIN roles r ON r.code = u.role COLLATE utf8mb4_unicode_ci
                WHERE u.id = ? AND NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = ?)
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.executeUpdate();
        }
    }

    private static void syncLegacyRole(Connection connection, long userId) throws SQLException {
        String sql = """
                UPDATE users SET role = IF(EXISTS(
                    SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                    WHERE ur.user_id = ? AND r.status = 'ACTIVE' AND r.code IN ('ADMIN', 'SUPER_ADMIN')),
                    'ADMIN', 'USER')
                WHERE id = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.executeUpdate();
        }
    }

    private static void setNullableLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) statement.setNull(index, Types.BIGINT);
        else statement.setLong(index, value);
    }
}
