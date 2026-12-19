package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.UserDAO;

import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Gán/thu hồi vai trò, tạo/sửa vai trò, kiểm tra thao tác lên tài khoản quản trị.
 *
 * <p>Chống leo thang quyền:</p>
 * <ul>
 *   <li>Không tự thay đổi vai trò hay khóa tài khoản của chính mình.</li>
 *   <li>Trừ SUPER_ADMIN, chỉ thao tác với vai trò và người dùng có rank thấp hơn rank cao nhất của mình,
 *       và chỉ cấp những quyền mình đang có.</li>
 *   <li>Vai trò từ rank ADMIN trở lên, hoặc người dùng đang giữ vai trò đó, cần ADMIN_ACCOUNT_MANAGE.</li>
 *   <li>Hệ thống luôn còn ít nhất một SUPER_ADMIN đang hoạt động.</li>
 * </ul>
 */
public class RoleManagementService {
    public static final Pattern ROLE_CODE = Pattern.compile("[A-Z][A-Z0-9_]{2,49}");

    private final RbacDAO rbacDAO;
    private final UserDAO userDAO;
    private final PermissionService permissions;
    private final AuditService audit;

    public RoleManagementService(RbacDAO rbacDAO, UserDAO userDAO, PermissionService permissions, AuditService audit) {
        this.rbacDAO = Objects.requireNonNull(rbacDAO, "rbacDAO");
        this.userDAO = Objects.requireNonNull(userDAO, "userDAO");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.audit = Objects.requireNonNull(audit, "audit");
    }

    public List<RbacDAO.RoleRow> listRoles() throws SQLException {
        return rbacDAO.findRoles();
    }

    public List<RbacDAO.ElevatedUserRow> listElevatedUsers() throws SQLException {
        return rbacDAO.findElevatedUsers();
    }

    public boolean hasActiveSuperAdmin() throws SQLException {
        return rbacDAO.countActiveHolders(DefaultRoles.SUPER_ADMIN) > 0;
    }

    /** @return false nếu người dùng đã có vai trò */
    public boolean assignRole(UserAccess actor, AuditService.Actor who, long targetUserId, String roleCode)
            throws SQLException {
        String code = normalizeCode(roleCode);
        RbacDAO.RoleRow role = requireRole(code);
        try {
            checkRoleChange(actor, targetUserId, role);
            if (!role.active()) throw new IllegalStateException("Vai trò " + code + " đang bị vô hiệu hóa.");
            if (!userDAO.isActive(targetUserId)) throw new IllegalStateException("Tài khoản đang bị khóa.");
        } catch (SecurityException | IllegalStateException exception) {
            audit.record(who, "ROLE_ASSIGN", "USER", targetUserId, AuditService.RESULT_DENIED,
                    code + ": " + exception.getMessage());
            throw exception;
        }
        boolean changed = rbacDAO.assignRole(targetUserId, code, actor.userId());
        if (changed) {
            audit.success(who, "ROLE_ASSIGN", "USER", targetUserId, "Gán vai trò " + code);
            if (role.rankLevel() >= DefaultRoles.ADMIN_RANK) {
                audit.securityEvent("ADMIN_ROLE_GRANTED", AuditService.SEVERITY_HIGH, targetUserId, null,
                        who.sourceIp(), "Được gán " + code + " bởi " + who.display());
            }
            permissions.notifyChanged(List.of(targetUserId), "Bạn được gán vai trò " + role.name() + ".");
        }
        return changed;
    }

    /** @return false nếu người dùng không có vai trò này */
    public boolean revokeRole(UserAccess actor, AuditService.Actor who, long targetUserId, String roleCode)
            throws SQLException {
        String code = normalizeCode(roleCode);
        RbacDAO.RoleRow role = requireRole(code);
        boolean changed;
        try {
            checkRoleChange(actor, targetUserId, role);
            changed = rbacDAO.revokeRole(targetUserId, code, true);
        } catch (SecurityException | IllegalStateException exception) {
            audit.record(who, "ROLE_REVOKE", "USER", targetUserId, AuditService.RESULT_DENIED,
                    code + ": " + exception.getMessage());
            throw exception;
        }
        if (changed) {
            audit.success(who, "ROLE_REVOKE", "USER", targetUserId, "Thu hồi vai trò " + code);
            permissions.notifyChanged(List.of(targetUserId), "Vai trò " + role.name() + " của bạn đã bị thu hồi.");
        }
        return changed;
    }

    /**
     * Gán SUPER_ADMIN đầu tiên. Chỉ hợp lệ khi hệ thống chưa có SUPER_ADMIN đang hoạt động; người gọi
     * (GUI Server) phải đã xác minh mật khẩu của chính tài khoản được gán và xin xác nhận.
     */
    public void bootstrapSuperAdmin(AuditService.Actor operator, long targetUserId) throws SQLException {
        if (!permissions.isRbacAvailable()) {
            throw new IllegalStateException("Database chưa có bảng phân quyền. Hãy chạy migration V10 trước.");
        }
        if (hasActiveSuperAdmin()) {
            audit.record(operator, "ROLE_BOOTSTRAP", "USER", targetUserId, AuditService.RESULT_DENIED,
                    "Đã có SUPER_ADMIN");
            throw new IllegalStateException("Hệ thống đã có SUPER_ADMIN. Hãy đăng nhập bằng tài khoản đó.");
        }
        if (!userDAO.isActive(targetUserId)) throw new IllegalStateException("Tài khoản đang bị khóa.");
        rbacDAO.assignRole(targetUserId, DefaultRoles.SUPER_ADMIN, null);
        audit.success(operator, "ROLE_BOOTSTRAP", "USER", targetUserId, "Gán SUPER_ADMIN đầu tiên");
        audit.securityEvent("SUPER_ADMIN_BOOTSTRAP", AuditService.SEVERITY_CRITICAL, targetUserId, null, null,
                "SUPER_ADMIN đầu tiên được gán từ GUI Server bởi " + operator.display());
        permissions.notifyChanged(List.of(targetUserId), "Bạn được gán vai trò Quản trị viên cấp cao.");
    }

    public long createRole(UserAccess actor, AuditService.Actor who, String roleCode, String name,
                           String description, int rankLevel, Set<Permission> granted) throws SQLException {
        String code = normalizeCode(roleCode);
        Set<Permission> wanted = copy(granted);
        try {
            requirePermission(actor, Permission.PERMISSION_MANAGE);
            if (!ROLE_CODE.matcher(code).matches()) {
                throw new IllegalArgumentException("Mã vai trò gồm 3-50 ký tự A-Z, 0-9, _ và bắt đầu bằng chữ.");
            }
            if (DefaultRoles.isSystem(code)) throw new IllegalArgumentException("Không dùng mã của vai trò hệ thống.");
            validateRankAndPermissions(actor, rankLevel, wanted);
        } catch (SecurityException exception) {
            audit.record(who, "ROLE_CREATE", "ROLE", code, AuditService.RESULT_DENIED, exception.getMessage());
            throw exception;
        }
        long id = rbacDAO.createRole(code, requireName(name), cleanDescription(description), rankLevel, actor.userId());
        rbacDAO.replaceRolePermissions(code, wanted, actor.userId());
        audit.success(who, "ROLE_CREATE", "ROLE", code, "rank=" + rankLevel + ", quyền=" + wanted);
        return id;
    }

    public void updateRole(UserAccess actor, AuditService.Actor who, String roleCode, String name, String description,
                           int rankLevel, boolean active, Set<Permission> granted) throws SQLException {
        String code = normalizeCode(roleCode);
        RbacDAO.RoleRow role = requireRole(code);
        Set<Permission> wanted = copy(granted);
        try {
            requirePermission(actor, Permission.PERMISSION_MANAGE);
            if (DefaultRoles.SUPER_ADMIN.equals(code)) {
                throw new IllegalArgumentException("Vai trò SUPER_ADMIN luôn có toàn quyền và không được sửa.");
            }
            if (role.system()) {
                if (!actor.isSuperAdmin()) throw new SecurityException("Chỉ SUPER_ADMIN được sửa vai trò hệ thống.");
                if (rankLevel != role.rankLevel() || !active) {
                    throw new IllegalArgumentException("Không đổi rank hoặc vô hiệu hóa vai trò hệ thống.");
                }
            } else if (!actor.isSuperAdmin() && role.rankLevel() >= actor.maxRank()) {
                throw new SecurityException("Không thể sửa vai trò ngang hoặc cao hơn vai trò của bạn.");
            }
            validateRankAndPermissions(actor, rankLevel, wanted);
        } catch (SecurityException exception) {
            audit.record(who, "ROLE_UPDATE", "ROLE", code, AuditService.RESULT_DENIED, exception.getMessage());
            throw exception;
        }
        rbacDAO.updateRole(code, requireName(name), cleanDescription(description), rankLevel,
                active ? "ACTIVE" : "DISABLED");
        rbacDAO.replaceRolePermissions(code, wanted, actor.userId());
        Set<Permission> removed = EnumSet.noneOf(Permission.class);
        removed.addAll(role.permissions());
        removed.removeAll(wanted);
        Set<Permission> added = EnumSet.noneOf(Permission.class);
        added.addAll(wanted);
        added.removeAll(role.permissions());
        audit.success(who, "ROLE_UPDATE", "ROLE", code, "rank=" + rankLevel + ", trạng thái="
                + (active ? "ACTIVE" : "DISABLED") + ", thêm=" + added + ", bỏ=" + removed);
        permissions.notifyChanged(rbacDAO.findUserIdsWithRole(code), "Quyền của vai trò " + role.name() + " đã thay đổi.");
    }

    /**
     * Kiểm tra trước khi khóa/mở khóa tài khoản từ giao diện quản trị.
     *
     * @throws SecurityException     khi thiếu quyền hoặc tài khoản đích ngang/cao hơn
     * @throws IllegalStateException khi khóa SUPER_ADMIN đang hoạt động cuối cùng
     */
    public void checkAccountStatusChange(UserAccess actor, long targetUserId, boolean locking) throws SQLException {
        requirePermission(actor, Permission.USER_LOCK);
        if (actor.userId() == targetUserId) throw new SecurityException("Không thể tự khóa tài khoản của chính mình.");
        UserAccess target = permissions.getAccess(targetUserId);
        checkTarget(actor, target);
        if (locking && target.isSuperAdmin() && rbacDAO.countActiveHolders(DefaultRoles.SUPER_ADMIN) <= 1) {
            throw new IllegalStateException("Không thể khóa SUPER_ADMIN đang hoạt động cuối cùng.");
        }
    }

    private void checkRoleChange(UserAccess actor, long targetUserId, RbacDAO.RoleRow role) throws SQLException {
        requirePermission(actor, Permission.ROLE_MANAGE);
        if (actor.userId() == targetUserId) {
            throw new SecurityException("Không thể tự thay đổi vai trò của chính mình.");
        }
        if (!actor.isSuperAdmin()) {
            if (role.rankLevel() >= actor.maxRank()) {
                throw new SecurityException("Không thể cấp hoặc thu hồi vai trò ngang hoặc cao hơn vai trò của bạn.");
            }
            if (!actor.permissions().containsAll(role.permissions())) {
                throw new SecurityException("Vai trò " + role.code() + " có quyền mà bạn không có.");
            }
        }
        if (role.rankLevel() >= DefaultRoles.ADMIN_RANK) requirePermission(actor, Permission.ADMIN_ACCOUNT_MANAGE);
        checkTarget(actor, permissions.getAccess(targetUserId));
    }

    private void checkTarget(UserAccess actor, UserAccess target) {
        if (!actor.isSuperAdmin() && target.maxRank() >= actor.maxRank()) {
            throw new SecurityException("Không thể thao tác với tài khoản có vai trò ngang hoặc cao hơn bạn.");
        }
        if (target.maxRank() >= DefaultRoles.ADMIN_RANK) requirePermission(actor, Permission.ADMIN_ACCOUNT_MANAGE);
    }

    private void validateRankAndPermissions(UserAccess actor, int rankLevel, Set<Permission> wanted) {
        if (rankLevel < 1 || rankLevel > 99) throw new IllegalArgumentException("Rank phải trong khoảng 1 - 99.");
        if (!actor.isSuperAdmin()) {
            if (rankLevel >= actor.maxRank()) {
                throw new SecurityException("Rank phải thấp hơn rank cao nhất của bạn (" + actor.maxRank() + ").");
            }
            if (!actor.permissions().containsAll(wanted)) {
                throw new SecurityException("Không thể cấp quyền mà bạn không có.");
            }
        }
    }

    private static void requirePermission(UserAccess actor, Permission permission) {
        if (actor == null || !actor.has(permission)) throw PermissionService.denied(permission);
    }

    private RbacDAO.RoleRow requireRole(String code) throws SQLException {
        return rbacDAO.findRole(code).orElseThrow(() -> new NoSuchElementException("Không tìm thấy vai trò " + code + "."));
    }

    private static String normalizeCode(String code) {
        if (code == null || code.isBlank()) throw new IllegalArgumentException("Thiếu mã vai trò.");
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static String requireName(String name) {
        String value = name == null ? "" : name.trim();
        if (value.isEmpty() || value.length() > 100) throw new IllegalArgumentException("Tên vai trò dài 1 - 100 ký tự.");
        return value;
    }

    private static String cleanDescription(String description) {
        if (description == null || description.isBlank()) return null;
        String value = description.trim();
        if (value.length() > 500) throw new IllegalArgumentException("Mô tả tối đa 500 ký tự.");
        return value;
    }

    private static Set<Permission> copy(Set<Permission> granted) {
        EnumSet<Permission> result = EnumSet.noneOf(Permission.class);
        if (granted != null) result.addAll(granted);
        return result;
    }
}
