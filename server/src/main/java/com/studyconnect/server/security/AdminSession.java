package com.studyconnect.server.security;

import java.util.function.LongSupplier;

/**
 * Phiên đăng nhập quản trị trên GUI Server. Chỉ nằm trong bộ nhớ của tiến trình Server, không phải session
 * token của Client. Tự hết hạn sau {@link #IDLE_TIMEOUT_MILLIS} không thao tác.
 */
public final class AdminSession {
    public static final long IDLE_TIMEOUT_MILLIS = 30L * 60 * 1000;
    /** Ghi vào cột source_ip của nhật ký để phân biệt thao tác từ GUI Server. */
    public static final String SOURCE = "server-gui";

    private final long userId;
    private final String username;
    private final LongSupplier clock;
    private final long startedAt;
    private volatile long lastActivity;
    private volatile UserAccess access;

    AdminSession(long userId, String username, UserAccess access, LongSupplier clock) {
        this.userId = userId;
        this.username = username;
        this.access = access;
        this.clock = clock;
        this.startedAt = clock.getAsLong();
        this.lastActivity = startedAt;
    }

    public long userId() {
        return userId;
    }

    public String username() {
        return username;
    }

    public long startedAt() {
        return startedAt;
    }

    /** Quyền đọc được lần gần nhất; chỉ dùng để hiển thị. Mọi thao tác đều kiểm tra lại qua AdminConsoleService. */
    public UserAccess lastKnownAccess() {
        return access;
    }

    public AuditService.Actor actor() {
        return AuditService.Actor.user(userId, username, SOURCE);
    }

    public boolean expired() {
        return clock.getAsLong() - lastActivity >= IDLE_TIMEOUT_MILLIS;
    }

    void refreshed(UserAccess current) {
        access = current;
        lastActivity = clock.getAsLong();
    }
}
