package com.studyconnect.server.security;

import java.util.function.LongSupplier;





public final class AdminSession {
    public static final long IDLE_TIMEOUT_MILLIS = 30L * 60 * 1000;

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
