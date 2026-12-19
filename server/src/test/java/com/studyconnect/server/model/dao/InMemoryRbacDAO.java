package com.studyconnect.server.model.dao;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.security.DefaultRoles;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/** RbacDAO trong bộ nhớ, cùng ràng buộc với bản MySQL (vai trò cuối cùng, SUPER_ADMIN cuối cùng). */
public class InMemoryRbacDAO extends RbacDAO {
    private final InMemoryUserDAO users;
    private final Map<String, RoleRow> roles = new LinkedHashMap<>();
    private final Map<Long, Set<String>> userRoles = new LinkedHashMap<>();
    private long nextRoleId = 1;
    public volatile boolean missingTables;
    public volatile int accessQueries;

    public InMemoryRbacDAO(InMemoryUserDAO users) {
        this.users = users;
        for (String code : DefaultRoles.SYSTEM_CODES) {
            roles.put(code, new RoleRow(nextRoleId++, code, code, null, DefaultRoles.rank(code), true, "ACTIVE",
                    DefaultRoles.permissions(code), 0));
        }
    }

    /** Thêm vai trò tùy chỉnh trực tiếp (dữ liệu dựng sẵn cho test). */
    public synchronized void putRole(String code, int rank, Set<Permission> permissions) {
        roles.put(code, new RoleRow(nextRoleId++, code, code, null, rank, false, "ACTIVE",
                permissions.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(permissions), 0));
    }

    public synchronized void grant(long userId, String... codes) {
        userRoles.computeIfAbsent(userId, id -> new LinkedHashSet<>()).addAll(List.of(codes));
    }

    private void checkTables() throws SQLException {
        if (missingTables) throw new SQLException("Table 'studyconnect.user_roles' doesn't exist", "42S02", 1146);
    }

    @Override
    public synchronized Optional<AccessRow> findAccess(long userId) throws SQLException {
        checkTables();
        accessQueries++;
        Set<String> held = userRoles.get(userId);
        if (held == null || held.isEmpty()) return Optional.empty();
        List<String> active = new ArrayList<>();
        EnumSet<Permission> permissions = EnumSet.noneOf(Permission.class);
        int maxRank = 0;
        for (String code : held) {
            RoleRow role = roles.get(code);
            if (role == null || !role.active()) continue;
            active.add(code);
            permissions.addAll(role.permissions());
            maxRank = Math.max(maxRank, role.rankLevel());
        }
        active.sort(Comparator.comparingInt((String code) -> roles.get(code).rankLevel()).reversed());
        return Optional.of(new AccessRow(active, maxRank, permissions));
    }

    @Override
    public synchronized List<RoleRow> findRoles() throws SQLException {
        checkTables();
        List<RoleRow> list = new ArrayList<>();
        for (RoleRow role : roles.values()) list.add(withCount(role));
        list.sort(Comparator.comparingInt(RoleRow::rankLevel).reversed());
        return list;
    }

    @Override
    public synchronized Optional<RoleRow> findRole(String code) throws SQLException {
        checkTables();
        RoleRow role = roles.get(code);
        return role == null ? Optional.empty() : Optional.of(withCount(role));
    }

    private RoleRow withCount(RoleRow role) {
        int count = 0;
        for (Set<String> held : userRoles.values()) if (held.contains(role.code())) count++;
        return new RoleRow(role.id(), role.code(), role.name(), role.description(), role.rankLevel(), role.system(),
                role.status(), role.permissions(), count);
    }

    @Override
    public synchronized List<String> findRoleCodes(long userId) throws SQLException {
        checkTables();
        return new ArrayList<>(userRoles.getOrDefault(userId, Set.of()));
    }

    @Override
    public synchronized int countActiveHolders(String roleCode) throws SQLException {
        checkTables();
        RoleRow role = roles.get(roleCode);
        if (role == null || !role.active()) return 0;
        int count = 0;
        for (Map.Entry<Long, Set<String>> entry : userRoles.entrySet()) {
            if (entry.getValue().contains(roleCode) && users.isActive(entry.getKey())) count++;
        }
        return count;
    }

    @Override
    public synchronized List<Long> findUserIdsWithRole(String roleCode) throws SQLException {
        checkTables();
        List<Long> ids = new ArrayList<>();
        for (Map.Entry<Long, Set<String>> entry : userRoles.entrySet()) {
            if (entry.getValue().contains(roleCode)) ids.add(entry.getKey());
        }
        return ids;
    }

    @Override
    public synchronized void ensureDefaultRole(long userId) throws SQLException {
        checkTables();
        userRoles.computeIfAbsent(userId, id -> new LinkedHashSet<>(List.of(DefaultRoles.USER)));
    }

    @Override
    public synchronized boolean assignRole(long userId, String roleCode, Long assignedBy) throws SQLException {
        checkTables();
        requireUser(userId);
        if (!roles.containsKey(roleCode)) throw new NoSuchElementException("Không tìm thấy vai trò " + roleCode + ".");
        materialize(userId);
        return userRoles.get(userId).add(roleCode);
    }

    @Override
    public synchronized boolean revokeRole(long userId, String roleCode, boolean keepActiveSuperAdmin)
            throws SQLException {
        checkTables();
        requireUser(userId);
        if (!roles.containsKey(roleCode)) throw new NoSuchElementException("Không tìm thấy vai trò " + roleCode + ".");
        materialize(userId);
        Set<String> held = userRoles.get(userId);
        if (!held.contains(roleCode)) return false;
        if (held.size() == 1) throw new IllegalStateException("Người dùng phải còn ít nhất một vai trò.");
        if (keepActiveSuperAdmin && DefaultRoles.SUPER_ADMIN.equals(roleCode)) {
            int others = 0;
            for (Map.Entry<Long, Set<String>> entry : userRoles.entrySet()) {
                if (entry.getKey() != userId && entry.getValue().contains(DefaultRoles.SUPER_ADMIN)
                        && users.isActive(entry.getKey())) others++;
            }
            if (others == 0) throw new IllegalStateException("Không thể thu hồi SUPER_ADMIN cuối cùng của hệ thống.");
        }
        held.remove(roleCode);
        return true;
    }

    @Override
    public synchronized long createRole(String code, String name, String description, int rankLevel, Long createdBy)
            throws SQLException {
        checkTables();
        if (roles.containsKey(code)) throw new IllegalStateException("Mã vai trò đã tồn tại.");
        long id = nextRoleId++;
        roles.put(code, new RoleRow(id, code, name, description, rankLevel, false, "ACTIVE",
                EnumSet.noneOf(Permission.class), 0));
        return id;
    }

    @Override
    public synchronized boolean updateRole(String code, String name, String description, int rankLevel,
                                           String status) throws SQLException {
        checkTables();
        RoleRow role = roles.get(code);
        if (role == null) return false;
        roles.put(code, new RoleRow(role.id(), code, name, description, rankLevel, role.system(), status,
                role.permissions(), 0));
        return true;
    }

    @Override
    public synchronized void replaceRolePermissions(String roleCode, Set<Permission> permissions, Long grantedBy)
            throws SQLException {
        checkTables();
        RoleRow role = roles.get(roleCode);
        if (role == null) throw new NoSuchElementException("Không tìm thấy vai trò " + roleCode + ".");
        roles.put(roleCode, new RoleRow(role.id(), role.code(), role.name(), role.description(), role.rankLevel(),
                role.system(), role.status(),
                permissions.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(permissions), 0));
    }

    private void requireUser(long userId) {
        if (users.findById(userId).isEmpty()) throw new NoSuchElementException("Không tìm thấy người dùng.");
    }

    private void materialize(long userId) {
        Set<String> held = userRoles.computeIfAbsent(userId, id -> new LinkedHashSet<>());
        if (held.isEmpty()) {
            held.add(DefaultRoles.fromLegacyRole(users.findLegacyRole(userId).orElse("USER")));
        }
    }
}
