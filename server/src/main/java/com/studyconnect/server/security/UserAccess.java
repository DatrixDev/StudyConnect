package com.studyconnect.server.security;

import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;










public record UserAccess(long userId, List<String> roles, int maxRank, Set<Permission> permissions,
                         boolean legacy, List<Restriction> restrictions) {


    public record Restriction(long id, Permission permission, String reason, long startsAt, long expiresAt) {
        public boolean activeAt(long now) {
            return expiresAt <= 0 || expiresAt > now;
        }
    }

    public UserAccess {
        roles = List.copyOf(roles);
        permissions = permissions.isEmpty()
                ? Collections.unmodifiableSet(EnumSet.noneOf(Permission.class))
                : Collections.unmodifiableSet(EnumSet.copyOf(permissions));
        restrictions = restrictions == null ? List.of() : List.copyOf(restrictions);
    }

    public UserAccess(long userId, List<String> roles, int maxRank, Set<Permission> permissions, boolean legacy) {
        this(userId, roles, maxRank, permissions, legacy, List.of());
    }

    public UserAccess withRestrictions(List<Restriction> newRestrictions) {
        return new UserAccess(userId, roles, maxRank, permissions, legacy, newRestrictions);
    }

    public static UserAccess legacy(long userId, String legacyRole) {
        String code = DefaultRoles.fromLegacyRole(legacyRole);
        return new UserAccess(userId, List.of(code), DefaultRoles.rank(code), DefaultRoles.permissions(code), true);
    }

    public static UserAccess none(long userId) {
        return new UserAccess(userId, List.of(), 0, EnumSet.noneOf(Permission.class), false);
    }


    public boolean has(Permission permission) {
        return hasAt(permission, System.currentTimeMillis());
    }

    public boolean hasAt(Permission permission, long now) {
        return permission != null && permissions.contains(permission) && activeRestriction(permission, now).isEmpty();
    }


    public Optional<Restriction> activeRestriction(Permission permission, long now) {
        Restriction longest = null;
        for (Restriction restriction : restrictions) {
            if (restriction.permission() != permission || !restriction.activeAt(now)) continue;
            if (longest == null || restriction.expiresAt() <= 0
                    || (longest.expiresAt() > 0 && restriction.expiresAt() > longest.expiresAt())) {
                longest = restriction;
            }
        }
        return Optional.ofNullable(longest);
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
        AccessDTO dto = new AccessDTO(userId, roles, codes);
        long now = System.currentTimeMillis();
        List<RestrictionDTO> active = new ArrayList<>();
        for (Restriction restriction : restrictions) {
            if (!restriction.activeAt(now)) continue;
            active.add(new RestrictionDTO(restriction.id(), restriction.permission().name(), restriction.reason(),
                    restriction.startsAt(), restriction.expiresAt()));
        }
        dto.setRestrictions(active);
        return dto;
    }
}
