package com.studyconnect.server.security;

import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ActionPermissionsTest {

    @Test
    void everyActionHasARule() {
        for (ActionType action : ActionType.values()) {
            ActionPermissions.Rule rule = ActionPermissions.ruleFor(action);
            assertNotNull(rule, "Chưa khai báo quyền cho " + action);
            assertEquals(rule.kind() == ActionPermissions.Kind.PERMISSION, rule.permission() != null, action.name());
        }
        assertEquals(ActionType.values().length, ActionPermissions.all().size());
    }

    @Test
    void onlyConnectionAndAuthenticationActionsArePublic() {
        Set<ActionType> publicActions = EnumSet.noneOf(ActionType.class);
        ActionPermissions.all().forEach((action, rule) -> {
            if (!rule.requiresLogin()) publicActions.add(action);
        });
        assertEquals(EnumSet.of(ActionType.PING, ActionType.CLIENT_HELLO, ActionType.REGISTER, ActionType.LOGIN,
                ActionType.RESUME_SESSION), publicActions);
    }

    @Test
    void userActionsUseOnlyPermissionsEveryUserHasByDefault() {
        Set<Permission> userPermissions = DefaultRoles.permissions(DefaultRoles.USER);
        ActionPermissions.all().forEach((action, rule) -> {
            if (action.name().startsWith("MODERATION_")) {
                assertNotNull(rule.permission(), action + " phải cần quyền kiểm duyệt");
                assertEquals(Permission.Category.MODERATION, rule.permission().getCategory(), action.name());
            } else if (rule.permission() != null) {
                assertTrue(userPermissions.contains(rule.permission()),
                        action + " cần " + rule.permission() + " nhưng USER mặc định không có");
            }
        });
    }

    @Test
    void defaultRolesAreNestedAndMatchTheMigrationSeed() throws IOException {
        Set<Permission> user = DefaultRoles.permissions(DefaultRoles.USER);
        Set<Permission> moderator = DefaultRoles.permissions(DefaultRoles.MODERATOR);
        Set<Permission> admin = DefaultRoles.permissions(DefaultRoles.ADMIN);
        Set<Permission> superAdmin = DefaultRoles.permissions(DefaultRoles.SUPER_ADMIN);
        assertTrue(moderator.containsAll(user) && moderator.size() > user.size());
        assertTrue(admin.containsAll(moderator) && admin.size() > moderator.size());
        assertEquals(EnumSet.allOf(Permission.class), superAdmin);
        assertFalse(admin.contains(Permission.ROLE_MANAGE));
        assertTrue(DefaultRoles.USER_RANK < DefaultRoles.MODERATOR_RANK
                && DefaultRoles.MODERATOR_RANK < DefaultRoles.ADMIN_RANK
                && DefaultRoles.ADMIN_RANK < DefaultRoles.SUPER_ADMIN_RANK);

        String sql;
        try (InputStream input = getClass().getResourceAsStream("/db/migration/V10__rbac_audit_security.sql")) {
            assertNotNull(input, "Thiếu migration V10 trên classpath");
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, String> seeded = new LinkedHashMap<>();
        int seedStart = sql.indexOf("INSERT INTO permissions");
        String seed = sql.substring(seedStart, sql.indexOf("ON DUPLICATE KEY", seedStart));
        Matcher matcher = Pattern.compile("\\('([A-Z_]+)', '(USER|MODERATION|ADMIN|SYSTEM)', '").matcher(seed);
        while (matcher.find()) seeded.put(matcher.group(1), matcher.group(2));
        assertEquals(Permission.values().length, seeded.size(), "Số quyền trong V10 khác enum Permission");
        for (Permission permission : Permission.values()) {
            assertEquals(permission.getCategory().name(), seeded.get(permission.name()), permission.name());
        }
        Matcher ranks = Pattern.compile("\\('(USER|MODERATOR|ADMIN|SUPER_ADMIN)', '[^']+', '[^']+', (\\d+), TRUE\\)")
                .matcher(sql);
        int found = 0;
        while (ranks.find()) {
            found++;
            assertEquals(DefaultRoles.rank(ranks.group(1)), Integer.parseInt(ranks.group(2)), ranks.group(1));
        }
        assertEquals(4, found);
    }

    @Test
    void legacyRoleMapping() {
        assertEquals(DefaultRoles.ADMIN, DefaultRoles.fromLegacyRole("ADMIN"));
        assertEquals(DefaultRoles.USER, DefaultRoles.fromLegacyRole("USER"));
        assertEquals(DefaultRoles.USER, DefaultRoles.fromLegacyRole(null));
        assertEquals("ADMIN", DefaultRoles.legacyRoleFor(java.util.List.of("USER", "SUPER_ADMIN")));
        assertEquals("USER", DefaultRoles.legacyRoleFor(java.util.List.of("USER", "MODERATOR")));
    }
}
