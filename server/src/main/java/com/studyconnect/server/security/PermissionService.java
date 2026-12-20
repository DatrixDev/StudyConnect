package com.studyconnect.server.security;

import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.ModerationDAO;
import com.studyconnect.server.model.dao.ModerationStore;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.UserDAO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/**
 * Nơi duy nhất Server quyết định một người dùng có quyền gì.
 *
 * <ul>
 *   <li>Đọc vai trò/quyền từ bảng RBAC (V10), lưu cache ngắn hạn theo người dùng.</li>
 *   <li>Khi database chưa có bảng RBAC, hoặc người dùng chưa có dòng user_roles, dùng cột cũ
 *       {@code users.role}: ADMIN → vai trò ADMIN, còn lại → USER (chế độ tương thích).</li>
 *   <li>Hạn chế quyền có thời hạn (V11) được tải cùng quyền và so thời hạn ở mỗi lần kiểm tra, nên quyền
 *       tự khôi phục đúng lúc hết hạn mà không cần chờ tác vụ nền.</li>
 *   <li>Thay đổi vai trò hoặc hạn chế phải gọi {@link #notifyChanged} để xóa cache và báo cho Client.</li>
 * </ul>
 */
public class PermissionService {
    static final long CACHE_TTL_MILLIS = 30_000;
    static final long RBAC_RECHECK_MILLIS = 60_000;
    private static final int CACHE_LIMIT = 20_000;

    private static volatile PermissionService shared;


    private final RbacDAO rbacDAO;
    private final UserDAO userDAO;
    private volatile ModerationStore restrictionStore;
    private volatile long restrictionsUnavailableUntil;
    private final LongSupplier clock;
    private final Map<Long, Cached> cache = new ConcurrentHashMap<>();
    private volatile long rbacUnavailableUntil;
    private volatile boolean rbacMissingLogged;
    private volatile BiConsumer<Collection<Long>, String> changeListener;

    private record Cached(UserAccess access, long loadedAt) {
    }

    public PermissionService(RbacDAO rbacDAO, UserDAO userDAO) {
        this(rbacDAO, userDAO, System::currentTimeMillis);
    }

    /** {@code clock} cho phép test điều khiển thời gian (hết hạn hạn chế, cache). */
    public PermissionService(RbacDAO rbacDAO, UserDAO userDAO, LongSupplier clock) {
        this.rbacDAO = rbacDAO;
        this.userDAO = Objects.requireNonNull(userDAO, "userDAO");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Phiên bản dùng chung giữa RequestRouter, File Server và GUI quản trị. */
    public static PermissionService getDefault() {
        PermissionService current = shared;
        if (current == null) {
            synchronized (PermissionService.class) {
                if (shared == null) {
                    PermissionService service = new PermissionService(new RbacDAO(), new UserDAO());
                    service.useRestrictionStore(new ModerationDAO());
                    shared = service;
                }
                current = shared;
            }
        }
        return current;
    }

    public UserAccess getAccess(long userId) throws SQLException {
        if (userId <= 0) return UserAccess.none(userId);
        long now = clock.getAsLong();
        Cached cached = cache.get(userId);
        if (cached != null && now - cached.loadedAt() < CACHE_TTL_MILLIS) return cached.access();
        UserAccess access = load(userId, now);
        if (cache.size() >= CACHE_LIMIT) cache.clear();
        cache.put(userId, new Cached(access, now));
        return access;
    }

    /** Nguồn hạn chế quyền (V11); null = không áp dụng hạn chế. */
    public void useRestrictionStore(ModerationStore store) {
        this.restrictionStore = store;
        restrictionsUnavailableUntil = 0;
        cache.clear();
    }

    public boolean has(long userId, Permission permission) throws SQLException {
        return getAccess(userId).hasAt(permission, clock.getAsLong());
    }

    public boolean allows(UserAccess access, Permission permission) {
        return access != null && access.hasAt(permission, clock.getAsLong());
    }

    /** @throws SecurityException khi thiếu quyền (RequestRouter trả FORBIDDEN cho token hợp lệ) */
    public void require(long userId, Permission permission) throws SQLException {
        UserAccess access = getAccess(userId);
        if (!allows(access, permission)) throw denial(access, permission);
    }

    /** Lỗi từ chối phù hợp: nêu lý do và thời gian còn lại nếu quyền đang bị hạn chế. */
    public PermissionDeniedException denial(UserAccess access, Permission permission) {
        long now = clock.getAsLong();
        if (access != null && permission != null && access.permissions().contains(permission)) {
            Optional<UserAccess.Restriction> restriction = access.activeRestriction(permission, now);
            if (restriction.isPresent()) {
                return new PermissionDeniedException(permission, restrictionMessage(restriction.get(), now));
            }
        }
        return denied(permission);
    }

    public static String restrictionMessage(UserAccess.Restriction restriction, long now) {
        return RestrictionDTO.message(restriction.permission().getDescription(), restriction.reason(),
                restriction.expiresAt(), now);
    }

    public static PermissionDeniedException denied(Permission permission) {
        return new PermissionDeniedException(permission);
    }

    /** False khi database chưa chạy migration V10 (đang ở chế độ tương thích). */
    public boolean isRbacAvailable() {
        return clock.getAsLong() >= rbacUnavailableUntil;
    }

    /** Kiểm tra lại ngay bảng RBAC (sau khi chủ dự án vừa chạy migration). */
    public void recheckRbac() {
        rbacUnavailableUntil = 0;
        restrictionsUnavailableUntil = 0;
        cache.clear();
    }

    public void invalidate(long userId) {
        cache.remove(userId);
    }

    public void invalidateAll() {
        cache.clear();
    }

    /** Đăng ký nơi nhận thông báo đổi quyền (RequestRouter đang chạy). Ghi đè listener trước. */
    public void setChangeListener(BiConsumer<Collection<Long>, String> listener) {
        this.changeListener = listener;
    }

    public void clearChangeListener(BiConsumer<Collection<Long>, String> listener) {
        if (changeListener == listener) changeListener = null;
    }

    /** Xóa cache của các người dùng và báo cho listener (đẩy PERMISSIONS_CHANGED tới Client). */
    public void notifyChanged(Collection<Long> userIds, String reason) {
        if (userIds == null) {
            cache.clear();
        } else {
            for (Long id : userIds) if (id != null) cache.remove(id);
        }
        BiConsumer<Collection<Long>, String> listener = changeListener;
        if (listener != null) {
            try {
                listener.accept(userIds == null ? List.of() : List.copyOf(userIds), reason);
            } catch (RuntimeException exception) {
                System.err.println("[RBAC] Không thể gửi thông báo đổi quyền: " + exception.getMessage());
            }
        }
    }

    /** Gán vai trò USER cho tài khoản mới; bỏ qua khi chưa chạy V10. */
    public void onUserRegistered(long userId) {
        if (rbacDAO == null || !isRbacAvailable()) return;
        try {
            rbacDAO.ensureDefaultRole(userId);
        } catch (SQLException exception) {
            if (RbacDAO.isMissingTable(exception)) markRbacMissing();
            else System.err.println("[RBAC] Không thể gán vai trò USER cho #" + userId + ": " + exception.getMessage());
        }
    }

    private UserAccess load(long userId, long now) throws SQLException {
        UserAccess access = loadRoles(userId, now);
        List<UserAccess.Restriction> restrictions = loadRestrictions(userId, now);
        return restrictions.isEmpty() ? access : access.withRestrictions(restrictions);
    }

    private List<UserAccess.Restriction> loadRestrictions(long userId, long now) throws SQLException {
        ModerationStore store = restrictionStore;
        if (store == null || now < restrictionsUnavailableUntil) return List.of();
        try {
            List<UserAccess.Restriction> result = new ArrayList<>();
            for (RestrictionDTO row : store.findActiveRestrictions(userId)) {
                Permission permission = Permission.fromCode(row.getPermission());
                if (permission == null) continue;
                result.add(new UserAccess.Restriction(row.getId(), permission, row.getReason(), row.getStartsAt(),
                        row.getExpiresAt()));
            }
            return result;
        } catch (SQLException exception) {
            if (!RbacDAO.isMissingTable(exception)) throw exception;
            restrictionsUnavailableUntil = now + RBAC_RECHECK_MILLIS;
            return List.of();
        }
    }

    private UserAccess loadRoles(long userId, long now) throws SQLException {
        if (rbacDAO != null && now >= rbacUnavailableUntil) {
            try {
                Optional<RbacDAO.AccessRow> row = rbacDAO.findAccess(userId);
                if (rbacMissingLogged) {
                    rbacMissingLogged = false;
                    System.out.println("[RBAC] Đã phát hiện bảng phân quyền V10, dùng RBAC.");
                }
                if (row.isPresent()) {
                    RbacDAO.AccessRow access = row.get();
                    return new UserAccess(userId, access.roles(), access.maxRank(), access.permissions(), false);
                }
            } catch (SQLException exception) {
                if (!RbacDAO.isMissingTable(exception)) throw exception;
                markRbacMissing();
            }
        }
        Optional<String> legacyRole = userDAO.findLegacyRole(userId);
        return legacyRole.map(role -> UserAccess.legacy(userId, role)).orElseGet(() -> UserAccess.none(userId));
    }

    private void markRbacMissing() {
        rbacUnavailableUntil = clock.getAsLong() + RBAC_RECHECK_MILLIS;
        if (!rbacMissingLogged) {
            rbacMissingLogged = true;
            System.err.println("[RBAC] Chưa có bảng phân quyền (chưa chạy migration V10). "
                    + "Đang dùng chế độ tương thích theo cột users.role.");
        }
    }
}
