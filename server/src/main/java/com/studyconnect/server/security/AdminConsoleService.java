package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.model.entity.User;
import com.studyconnect.server.service.AuthService;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.LongSupplier;





public final class AdminConsoleService {
    public enum Status { OK, INVALID, LOCKED, RATE_LIMITED, NO_ACCESS }

    public record LoginResult(Status status, AdminSession session, String message) {
        public boolean ok() {
            return status == Status.OK;
        }
    }


    public record BootstrapCandidate(long userId, String username) {
    }

    private final AuthService authService;
    private final UserDAO userDAO;
    private final PermissionService permissions;
    private final AuditService audit;
    private final RoleManagementService roles;
    private final LongSupplier clock;

    public AdminConsoleService(AuthService authService, UserDAO userDAO, PermissionService permissions,
                               AuditService audit, RoleManagementService roles) {
        this(authService, userDAO, permissions, audit, roles, System::currentTimeMillis);
    }

    AdminConsoleService(AuthService authService, UserDAO userDAO, PermissionService permissions,
                        AuditService audit, RoleManagementService roles, LongSupplier clock) {
        this.authService = Objects.requireNonNull(authService);
        this.userDAO = Objects.requireNonNull(userDAO);
        this.permissions = Objects.requireNonNull(permissions);
        this.audit = Objects.requireNonNull(audit);
        this.roles = Objects.requireNonNull(roles);
        this.clock = Objects.requireNonNull(clock);
    }


    public static boolean canUseConsole(UserAccess access) {
        return access != null && access.permissions().stream()
                .anyMatch(permission -> permission.getCategory() != Permission.Category.USER);
    }


    public LoginResult login(String account, char[] password) throws SQLException {
        AuthService.Authentication result;
        try {
            result = authService.authenticate(account, password == null ? null : new String(password),
                    AdminSession.SOURCE);
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
        LoginResult failure = failure(result);
        if (failure != null) return failure;

        User user = result.user();
        permissions.invalidate(user.getId());
        UserAccess access = permissions.getAccess(user.getId());
        AuditService.Actor actor = AuditService.Actor.user(user.getId(), user.getUsername(), AdminSession.SOURCE);
        if (!canUseConsole(access)) {
            audit.record(actor, "ADMIN_LOGIN", "USER", user.getId(), AuditService.RESULT_DENIED,
                    "Tài khoản không có quyền quản trị");
            audit.securityEvent("ADMIN_LOGIN_DENIED", AuditService.SEVERITY_MEDIUM, user.getId(), user.getUsername(),
                    AdminSession.SOURCE, "Đăng nhập GUI Server bằng tài khoản không có quyền quản trị");
            return new LoginResult(Status.NO_ACCESS, null, "Tài khoản này không có quyền quản trị.");
        }
        AdminSession session = new AdminSession(user.getId(), user.getUsername(), access, clock);
        audit.success(actor, "ADMIN_LOGIN", "USER", user.getId(), "Vai trò: " + String.join(", ", access.roles()));
        return new LoginResult(Status.OK, session, null);
    }

    public void logout(AdminSession session, boolean expired) {
        if (session == null) return;
        audit.success(session.actor(), expired ? "ADMIN_SESSION_EXPIRED" : "ADMIN_LOGOUT", "USER",
                session.userId(), null);
    }







    public UserAccess require(AdminSession session, Permission permission) throws SQLException {
        if (session == null) throw new SecurityException("Cần đăng nhập quản trị.");
        if (session.expired()) throw new SecurityException("Phiên quản trị đã hết hạn. Vui lòng đăng nhập lại.");
        if (!userDAO.isActive(session.userId())) {
            throw new SecurityException("Tài khoản quản trị đã bị khóa hoặc không còn tồn tại.");
        }
        UserAccess access = permissions.getAccess(session.userId());
        if (!canUseConsole(access)) {
            session.refreshed(access);
            throw new SecurityException("Tài khoản không còn quyền quản trị.");
        }
        if (permission != null && !access.has(permission)) {
            session.refreshed(access);
            audit.record(session.actor(), "ADMIN_ACTION", "PERMISSION", permission.name(),
                    AuditService.RESULT_DENIED, "Thiếu quyền " + permission.name());
            throw PermissionService.denied(permission);
        }
        session.refreshed(access);
        return access;
    }

    public boolean hasActiveSuperAdmin() throws SQLException {
        return roles.hasActiveSuperAdmin();
    }


    public BootstrapCandidate verifyBootstrapAccount(String account, char[] password) throws SQLException {
        if (!permissions.isRbacAvailable()) permissions.recheckRbac();
        if (roles.hasActiveSuperAdmin()) {
            if (password != null) Arrays.fill(password, '\0');
            throw new IllegalStateException("Hệ thống đã có SUPER_ADMIN. Hãy đăng nhập bằng tài khoản đó.");
        }
        AuthService.Authentication result;
        try {
            result = authService.authenticate(account, password == null ? null : new String(password),
                    AdminSession.SOURCE);
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
        LoginResult failure = failure(result);
        if (failure != null) throw new SecurityException(failure.message());
        return new BootstrapCandidate(result.user().getId(), result.user().getUsername());
    }


    public LoginResult completeBootstrap(BootstrapCandidate candidate, String operatorName) throws SQLException {
        roles.bootstrapSuperAdmin(AuditService.Actor.operator(operatorName), candidate.userId());
        permissions.invalidate(candidate.userId());
        UserAccess access = permissions.getAccess(candidate.userId());
        AdminSession session = new AdminSession(candidate.userId(), candidate.username(), access, clock);
        audit.success(session.actor(), "ADMIN_LOGIN", "USER", candidate.userId(), "Sau khi thiết lập SUPER_ADMIN");
        return new LoginResult(Status.OK, session, null);
    }







    public void confirmPassword(AdminSession session, char[] password, String purpose) throws SQLException {
        if (session == null) throw new SecurityException("Cần đăng nhập quản trị");
        AuthService.Authentication result;
        try {
            result = authService.authenticate(session.username(), password == null ? null : new String(password),
                    AdminSession.SOURCE);
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
        LoginResult failure = failure(result);
        if (failure == null && result.user().getId() != session.userId()) {
            failure = new LoginResult(Status.INVALID, null, "Tên đăng nhập hoặc mật khẩu không đúng.");
        }
        if (failure != null) {
            audit.record(session.actor(), "ADMIN_REAUTH", "USER", session.userId(), AuditService.RESULT_DENIED,
                    purpose + ": " + failure.message());
            throw new SecurityException("Xác nhận mật khẩu thất bại: " + failure.message());
        }
        audit.success(session.actor(), "ADMIN_REAUTH", "USER", session.userId(), purpose);
    }

    private static LoginResult failure(AuthService.Authentication result) {
        return switch (result.status()) {
            case OK -> null;
            case RATE_LIMITED -> new LoginResult(Status.RATE_LIMITED, null, AuthService.rateLimitMessage(result));
            case LOCKED -> new LoginResult(Status.LOCKED, null, "Tài khoản đã bị khóa.");
            case INVALID -> new LoginResult(Status.INVALID, null, "Tên đăng nhập hoặc mật khẩu không đúng.");
        };
    }
}
