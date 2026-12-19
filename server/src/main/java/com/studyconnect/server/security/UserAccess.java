package com.studyconnect.server.security;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.protocol.Permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Quyền hiệu lực của một người dùng tại một thời điểm.
 *
 * @param roles       mã vai trò đang hiệu lực (chỉ vai trò ACTIVE)
 * @param maxRank     rank_level cao nhất trong các vai trò, dùng chống leo thang quyền
 * @param permissions hợp các quyền của các vai trò
 * @param legacy      true khi được suy ra từ cột cũ {@code users.role}
 */
public record UserAccess(long userId, List<String> roles, int maxRank, Set<Permission> permissions,
                         boolean legacy) {

    public UserAccess {
        roles = List.copyOf(roles);
        permissions = permissions.isEmpty()
                ? Collections.unmodifiableSet(EnumSet.noneOf(Permission.class))
                : Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }

    public static UserAccess legacy(long userId, String legacyRole) {
        String code = DefaultRoles.fromLegacyRole(legacyRole);
        return new UserAccess(userId, List.of(code), DefaultRoles.rank(code), DefaultRoles.permissions(code), true);
    }

    public static UserAccess none(long userId) {
        return new UserAccess(userId, List.of(), 0, EnumSet.noneOf(Permission.class), false);
    }

    public boolean has(Permission permission) {
        return permission != null && permissions.contains(permission);
    }

    public boolean hasRole(String code) {
        return code != null && roles.stream().anyMatch(code::equalsIgnoreCase);
    }

    public boolean isSuperAdmin() {
        return hasRole(DefaultRoles.SUPER_ADMIN);
    }

    public AccessDTO toDTO() {
        List<String> codes = new ArrayList<>(permissions.size());
        for (Permission permission : permissions) codes.add(permission.name());
        return new AccessDTO(userId, roles, codes);
    }
}
