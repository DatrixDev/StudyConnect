package com.studyconnect.client.model;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.Permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class CurrentUser {
    private static volatile String token;
    private static volatile UserDTO user;
    
    private static volatile String role;
    private static volatile Set<Permission> permissions = Set.of();
    private static volatile List<String> roles = List.of();
    /** Hạn chế quyền đang hiệu lực (kiểm duyệt viên đặt); quyền tự khôi phục khi hết hạn. */
    private static volatile List<RestrictionDTO> restrictions = List.of();
    /** False khi Server cũ (giao thức &lt; 3) không gửi danh sách quyền. */
    private static volatile boolean accessKnown;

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
        applyAccess(authResponse.getAccess());
    }

    /** Cập nhật quyền khi Server gửi PERMISSIONS_CHANGED hoặc trả lời GET_MY_PERMISSIONS. */
    public static void setAccess(AccessDTO access) {
        if (access != null) applyAccess(access);
    }

    private static void applyAccess(AccessDTO access) {
        if (access == null) {
            permissions = Set.of();
            roles = List.of();
            restrictions = List.of();
            accessKnown = false;
            return;
        }
        permissions = Collections.unmodifiableSet(access.permissionSet());
        roles = List.copyOf(access.getRoles());
        restrictions = List.copyOf(access.getRestrictions());
        accessKnown = true;
    }

    /** Các hạn chế còn hiệu lực tại thời điểm hiện tại. */
    public static List<RestrictionDTO> activeRestrictions() {
        long now = System.currentTimeMillis();
        return restrictions.stream().filter(restriction -> restriction.isActiveAt(now)).toList();
    }

    /** Hạn chế đang chặn quyền này (hạn chế kéo dài nhất), nếu có. */
    public static Optional<RestrictionDTO> restriction(Permission permission) {
        if (permission == null) return Optional.empty();
        long now = System.currentTimeMillis();
        RestrictionDTO longest = null;
        for (RestrictionDTO restriction : restrictions) {
            if (!permission.name().equals(restriction.getPermission()) || !restriction.isActiveAt(now)) continue;
            if (longest == null || restriction.isIndefinite()
                    || (!longest.isIndefinite() && restriction.getExpiresAt() > longest.getExpiresAt())) {
                longest = restriction;
            }
        }
        return Optional.ofNullable(longest);
    }

    /** Câu giải thích khi quyền bị hạn chế, hoặc null. */
    public static String restrictionMessage(Permission permission) {
        return restriction(permission).map(restriction -> restriction.message(System.currentTimeMillis()))
                .orElse(null);
    }

    /**
     * Quyền của tài khoản hiện tại, chỉ dùng để ẩn/hiện giao diện; Server luôn kiểm tra lại.
     * Với Server cũ không có phân quyền: mọi người có quyền nhóm người dùng, tài khoản ADMIN cũ có thêm
     * quyền kiểm duyệt và quản trị (không có quyền hệ thống).
     */
    public static boolean has(Permission permission) {
        if (permission == null) return false;
        if (accessKnown) return permissions.contains(permission) && restriction(permission).isEmpty();
        if (permission.getCategory() == Permission.Category.USER) return true;
        return isAdmin() && permission.getCategory() != Permission.Category.SYSTEM;
    }

    public static boolean canModerateContent() {
        return has(Permission.CONTENT_MODERATE);
    }

    public static boolean isAccessKnown() {
        return accessKnown;
    }

    public static List<String> getRoles() {
        return roles;
    }

    /** Tên vai trò hiển thị, ví dụ "Kiểm duyệt viên, Thành viên". */
    public static String rolesText() {
        if (!accessKnown) return isAdmin() ? "Quản trị viên" : "Thành viên";
        List<String> labels = new ArrayList<>();
        for (String code : roles) labels.add(roleLabel(code));
        return labels.isEmpty() ? "Thành viên" : String.join(", ", labels);
    }

    public static String roleLabel(String code) {
        if (code == null) return "";
        return switch (code) {
            case "SUPER_ADMIN" -> "Quản trị viên cấp cao";
            case "ADMIN" -> "Quản trị viên";
            case "MODERATOR" -> "Kiểm duyệt viên";
            case "USER" -> "Thành viên";
            default -> code;
        };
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

    /** Vai trò cũ (cột users.role) lấy từ hồ sơ; chỉ dùng khi Server không gửi danh sách quyền. */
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
        applyAccess(null);
    }
}
