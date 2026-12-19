package com.studyconnect.server.security;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Giới hạn đăng nhập sai và đăng ký theo cửa sổ trượt, lưu trong bộ nhớ.
 *
 * <p>Ba khóa đếm độc lập cho đăng nhập sai, mỗi khóa vượt ngưỡng thì bị chặn {@code lockMillis}:</p>
 * <ul>
 *   <li>IP + tài khoản: ngưỡng thấp (mặc định 5), chặn dò mật khẩu một tài khoản từ một máy.</li>
 *   <li>IP: ngưỡng trung bình (mặc định 20), chặn một máy dò nhiều tài khoản.</li>
 *   <li>Tài khoản: ngưỡng cao (mặc định 50), chặn dò phân tán nhưng hạn chế việc người khác
 *       cố tình làm khóa đăng nhập của một tài khoản.</li>
 * </ul>
 * Đăng nhập đúng xóa bộ đếm IP + tài khoản (không xóa bộ đếm IP để tránh "rửa" bằng tài khoản của mình).
 */
public final class LoginRateLimiter {
    public static final int DEFAULT_PAIR_LIMIT = 5;
    public static final int DEFAULT_IP_LIMIT = 20;
    public static final int DEFAULT_ACCOUNT_LIMIT = 50;
    public static final int DEFAULT_REGISTER_LIMIT = 5;
    public static final long DEFAULT_WINDOW_MILLIS = 15 * 60_000L;
    public static final long DEFAULT_LOCK_MILLIS = 15 * 60_000L;
    public static final long REGISTER_WINDOW_MILLIS = 60 * 60_000L;
    private static final int MAX_KEYS = 50_000;
    private static final int SWEEP_EVERY = 512;

    private final int pairLimit;
    private final int ipLimit;
    private final int accountLimit;
    private final int registerLimit;
    private final long windowMillis;
    private final long lockMillis;
    private final LongSupplier clock;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();
    private int operations;

    private static final class Counter {
        private final Deque<Long> hits = new ArrayDeque<>();
        private long lockedUntil;
    }

    /** Kết quả kiểm tra; {@code retryAfterMillis} > 0 khi đang bị chặn. */
    public record Decision(boolean allowed, long retryAfterMillis) {
        public long retryAfterMinutes() {
            return Math.max(1, (retryAfterMillis + 59_999) / 60_000);
        }
    }

    public LoginRateLimiter() {
        this(DEFAULT_PAIR_LIMIT, DEFAULT_IP_LIMIT, DEFAULT_ACCOUNT_LIMIT, DEFAULT_REGISTER_LIMIT,
                DEFAULT_WINDOW_MILLIS, DEFAULT_LOCK_MILLIS, System::currentTimeMillis);
    }

    public LoginRateLimiter(int pairLimit, int ipLimit, int accountLimit, int registerLimit,
                            long windowMillis, long lockMillis, LongSupplier clock) {
        if (pairLimit < 1 || ipLimit < 1 || accountLimit < 1 || registerLimit < 1
                || windowMillis < 1 || lockMillis < 1) {
            throw new IllegalArgumentException("Cấu hình giới hạn đăng nhập không hợp lệ");
        }
        this.pairLimit = pairLimit;
        this.ipLimit = ipLimit;
        this.accountLimit = accountLimit;
        this.registerLimit = registerLimit;
        this.windowMillis = windowMillis;
        this.lockMillis = lockMillis;
        this.clock = clock;
    }

    /** Kiểm tra trước khi xác minh mật khẩu. Không tốn lượt. */
    public synchronized Decision checkLogin(String ip, String account) {
        long now = clock.getAsLong();
        sweepIfNeeded(now);
        long wait = Math.max(lockRemaining(pairKey(ip, account), now),
                Math.max(lockRemaining(ipKey(ip), now), lockRemaining(accountKey(account), now)));
        return new Decision(wait <= 0, Math.max(0, wait));
    }

    /**
     * Ghi một lần đăng nhập sai.
     *
     * @return true nếu lần sai này làm một khóa đếm bắt đầu bị chặn (để ghi sự kiện bảo mật đúng một lần)
     */
    public synchronized boolean recordFailure(String ip, String account) {
        long now = clock.getAsLong();
        boolean locked = hit(pairKey(ip, account), pairLimit, now);
        if (ip != null) locked |= hit(ipKey(ip), ipLimit, now);
        locked |= hit(accountKey(account), accountLimit, now);
        return locked;
    }

    public synchronized void recordSuccess(String ip, String account) {
        counters.remove(pairKey(ip, account));
    }

    /** Ghi nhận một lần đăng ký từ IP; false nếu IP đã vượt giới hạn đăng ký trong một giờ. */
    public synchronized boolean tryRegister(String ip) {
        if (ip == null) return true;
        long now = clock.getAsLong();
        sweepIfNeeded(now);
        Counter counter = counters.computeIfAbsent("reg|" + ip, key -> new Counter());
        trim(counter, now, REGISTER_WINDOW_MILLIS);
        if (counter.hits.size() >= registerLimit) return false;
        counter.hits.addLast(now);
        return true;
    }

    synchronized int trackedKeys() {
        return counters.size();
    }

    private boolean hit(String key, int limit, long now) {
        Counter counter = counters.computeIfAbsent(key, ignored -> new Counter());
        if (counter.lockedUntil > now) return false;
        trim(counter, now, windowMillis);
        counter.hits.addLast(now);
        if (counter.hits.size() >= limit) {
            counter.lockedUntil = now + lockMillis;
            counter.hits.clear();
            return true;
        }
        return false;
    }

    private long lockRemaining(String key, long now) {
        Counter counter = key == null ? null : counters.get(key);
        return counter == null ? 0 : counter.lockedUntil - now;
    }

    private void trim(Counter counter, long now, long window) {
        while (!counter.hits.isEmpty() && now - counter.hits.peekFirst() >= window) counter.hits.removeFirst();
    }

    private void sweepIfNeeded(long now) {
        if (++operations % SWEEP_EVERY != 0 && counters.size() < MAX_KEYS) return;
        Iterator<Map.Entry<String, Counter>> iterator = counters.entrySet().iterator();
        while (iterator.hasNext()) {
            Counter counter = iterator.next().getValue();
            trim(counter, now, Math.max(windowMillis, REGISTER_WINDOW_MILLIS));
            if (counter.hits.isEmpty() && counter.lockedUntil <= now) iterator.remove();
        }
        if (counters.size() >= MAX_KEYS) counters.clear();
    }

    private static String normalize(String account) {
        return account == null ? "" : account.trim().toLowerCase(Locale.ROOT);
    }

    private static String pairKey(String ip, String account) {
        return "pair|" + (ip == null ? "-" : ip) + "|" + normalize(account);
    }

    private static String ipKey(String ip) {
        return ip == null ? null : "ip|" + ip;
    }

    private static String accountKey(String account) {
        return "acct|" + normalize(account);
    }
}
