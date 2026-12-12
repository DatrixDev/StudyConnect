package com.studyconnect.server.network.session;

import com.studyconnect.server.util.ServerConfig;

import java.util.UUID;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

public final class SessionManager {
    private static final SessionManager INSTANCE = new SessionManager();

    private final ConcurrentMap<String, Session> sessions = new ConcurrentHashMap<>();
    private volatile long timeoutMillis;
    private final LongSupplier clock;

    private SessionManager() {
        this(TimeUnit.MINUTES.toMillis(ServerConfig.current().getSessionTimeoutMinutes()),
                System::currentTimeMillis);
    }

    SessionManager(long timeoutMillis, LongSupplier clock) {
        if (timeoutMillis <= 0 || clock == null) {
            throw new IllegalArgumentException("Cấu hình thời hạn phiên không hợp lệ");
        }
        this.timeoutMillis = timeoutMillis;
        this.clock = clock;
    }

    public static SessionManager getInstance() {
        return INSTANCE;
    }

    /** Thời hạn mới áp dụng cho mọi phiên, tính từ lúc phiên được tạo. */
    public void setTimeoutMinutes(long minutes) {
        if (minutes <= 0) throw new IllegalArgumentException("Thời hạn phiên phải lớn hơn 0");
        timeoutMillis = TimeUnit.MINUTES.toMillis(minutes);
    }

    public long getTimeoutMinutes() {
        return TimeUnit.MILLISECONDS.toMinutes(timeoutMillis);
    }

    public synchronized int getSessionCount() {
        removeExpiredSessions();
        return sessions.size();
    }

    /** Thời điểm tạo phiên của token, 0 nếu token không còn tồn tại. */
    public synchronized long getCreatedAt(String token) {
        Session session = token == null ? null : sessions.get(token);
        return session == null ? 0L : session.createdAt();
    }

    public synchronized String createSession(long userId) {
        if (userId <= 0) throw new IllegalArgumentException("ID người dùng không hợp lệ");
        removeExpiredSessions();
        String token = UUID.randomUUID().toString();
        sessions.put(token, new Session(userId, clock.getAsLong()));

        return token;
    }

    public synchronized Long getUserId(String token) {
        if (token == null || token.isBlank()) return null;

        Session session = sessions.get(token);
        if (session == null) return null;
        if (isExpired(session)) {
            sessions.remove(token, session);
            return null;
        }
        return session.userId();
    }

    public boolean isValid(String token) {
        return getUserId(token) != null;
    }

    public synchronized void removeSession(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    public synchronized Set<Long> getActiveUserIds() {
        removeExpiredSessions();
        Set<Long> userIds = new HashSet<>();
        for (Session session : sessions.values()) userIds.add(session.userId());
        return Set.copyOf(userIds);
    }

    public synchronized void removeUserSessions(long userId) {
        sessions.entrySet().removeIf(entry -> entry.getValue().userId() == userId);
    }

    /** Thu hồi các phiên khác của user, giữ lại phiên đang thao tác (ví dụ sau khi đổi mật khẩu). */
    public synchronized void removeOtherUserSessions(long userId, String keptToken) {
        sessions.entrySet().removeIf(entry -> entry.getValue().userId() == userId
                && !entry.getKey().equals(keptToken));
    }

    public synchronized void removeExpiredSessions() {
        sessions.entrySet().removeIf(entry -> isExpired(entry.getValue()));
    }

    private boolean isExpired(Session session) {
        // Hạn tuyệt đối: request kiểm tra token không tự kéo dài phiên đăng nhập.
        return clock.getAsLong() - session.createdAt() >= timeoutMillis;
    }

    private record Session(long userId, long createdAt) {
    }

}
