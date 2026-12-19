package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.protocol.Permission.Category;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Bốn vai trò hệ thống, khớp dữ liệu khởi tạo của migration V10. Dùng khi database chưa có
 * bảng RBAC (chế độ tương thích đọc {@code users.role}) và khi người dùng chưa có dòng
 * {@code user_roles} (ví dụ tài khoản do Server bản cũ tạo sau khi chạy V10).
 */
public final class DefaultRoles {
    public static final String USER = "USER";
    public static final String MODERATOR = "MODERATOR";
    public static final String ADMIN = "ADMIN";
    public static final String SUPER_ADMIN = "SUPER_ADMIN";

    public static final int USER_RANK = 10;
    public static final int MODERATOR_RANK = 40;
    public static final int ADMIN_RANK = 70;
    public static final int SUPER_ADMIN_RANK = 100;

    public static final List<String> SYSTEM_CODES = List.of(USER, MODERATOR, ADMIN, SUPER_ADMIN);

    private DefaultRoles() {
    }

    public static boolean isSystem(String code) {
        return code != null && SYSTEM_CODES.contains(code.toUpperCase(Locale.ROOT));
    }

    public static int rank(String code) {
        if (code == null) return 0;
        return switch (code.toUpperCase(Locale.ROOT)) {
            case USER -> USER_RANK;
            case MODERATOR -> MODERATOR_RANK;
            case ADMIN -> ADMIN_RANK;
            case SUPER_ADMIN -> SUPER_ADMIN_RANK;
            default -> 0;
        };
    }

    public static Set<Permission> permissions(String code) {
        if (code == null) return EnumSet.noneOf(Permission.class);
        return switch (code.toUpperCase(Locale.ROOT)) {
            case USER -> Permission.inCategories(Category.USER);
            case MODERATOR -> Permission.inCategories(Category.USER, Category.MODERATION);
            case ADMIN -> Permission.inCategories(Category.USER, Category.MODERATION, Category.ADMIN);
            case SUPER_ADMIN -> EnumSet.allOf(Permission.class);
            default -> EnumSet.noneOf(Permission.class);
        };
    }

    /** Vai trò tương ứng với cột cũ {@code users.role} (chỉ có USER/ADMIN). */
    public static String fromLegacyRole(String legacyRole) {
        return "ADMIN".equalsIgnoreCase(legacyRole) ? ADMIN : USER;
    }

    /** Giá trị đồng bộ ngược vào {@code users.role} để Server/Client bản cũ vẫn hiểu. */
    public static String legacyRoleFor(Iterable<String> roleCodes) {
        for (String code : roleCodes) {
            if (ADMIN.equalsIgnoreCase(code) || SUPER_ADMIN.equalsIgnoreCase(code)) return "ADMIN";
        }
        return "USER";
    }
}
