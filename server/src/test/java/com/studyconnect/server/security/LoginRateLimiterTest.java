package com.studyconnect.server.security;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class LoginRateLimiterTest {
    private static final long WINDOW = 15 * 60_000L;
    private final AtomicLong now = new AtomicLong(10_000_000);
    private final LoginRateLimiter limiter = new LoginRateLimiter(5, 20, 50, 5, WINDOW, WINDOW, now::get);

    @Test
    void locksAnAccountFromOneAddressAfterFiveFailures() {
        for (int i = 0; i < 4; i++) {
            assertTrue(limiter.checkLogin("10.0.0.1", "an").allowed());
            assertFalse(limiter.recordFailure("10.0.0.1", "an"));
        }
        assertTrue(limiter.recordFailure("10.0.0.1", " AN "), "Lần sai thứ 5 bắt đầu chặn (không phân biệt hoa thường)");
        LoginRateLimiter.Decision decision = limiter.checkLogin("10.0.0.1", "an");
        assertFalse(decision.allowed());
        assertEquals(15, decision.retryAfterMinutes());
        assertTrue(limiter.checkLogin("10.0.0.2", "an").allowed(), "Máy khác vẫn đăng nhập được");
        assertTrue(limiter.checkLogin("10.0.0.1", "binh").allowed(), "Tài khoản khác từ cùng máy vẫn được");

        now.addAndGet(WINDOW);
        assertTrue(limiter.checkLogin("10.0.0.1", "an").allowed(), "Hết thời gian chặn");
    }

    @Test
    void failuresOutsideTheWindowAreForgotten() {
        for (int i = 0; i < 4; i++) limiter.recordFailure("10.0.0.1", "an");
        now.addAndGet(WINDOW);
        assertFalse(limiter.recordFailure("10.0.0.1", "an"));
        assertTrue(limiter.checkLogin("10.0.0.1", "an").allowed());
    }

    @Test
    void successClearsThePairButNotTheAddressCounter() {
        for (int i = 0; i < 4; i++) limiter.recordFailure("10.0.0.1", "an");
        limiter.recordSuccess("10.0.0.1", "an");
        for (int i = 0; i < 4; i++) limiter.recordFailure("10.0.0.1", "an");
        assertTrue(limiter.checkLogin("10.0.0.1", "an").allowed());

        for (int i = 0; i < 12; i++) limiter.recordFailure("10.0.0.1", "user" + i);
        assertFalse(limiter.checkLogin("10.0.0.1", "someone-else").allowed(), "Máy dò 20 lần bị chặn");
        assertTrue(limiter.checkLogin("10.0.0.9", "someone-else").allowed());
    }

    @Test
    void distributedGuessingOnOneAccountIsLimited() {
        for (int i = 0; i < 49; i++) limiter.recordFailure("10.1." + i + ".1", "victim");
        assertTrue(limiter.checkLogin("10.9.9.9", "victim").allowed());
        assertTrue(limiter.recordFailure("10.1.200.1", "victim"));
        assertFalse(limiter.checkLogin("10.9.9.9", "victim").allowed());
    }

    @Test
    void limitsRegistrationsPerAddressPerHour() {
        for (int i = 0; i < 5; i++) assertTrue(limiter.tryRegister("10.0.0.1"));
        assertFalse(limiter.tryRegister("10.0.0.1"));
        assertTrue(limiter.tryRegister("10.0.0.2"));
        assertTrue(limiter.tryRegister(null), "Không biết IP thì không chặn");
        now.addAndGet(LoginRateLimiter.REGISTER_WINDOW_MILLIS);
        assertTrue(limiter.tryRegister("10.0.0.1"));
    }

    @Test
    void forgetsExpiredKeys() {
        for (int i = 0; i < 600; i++) limiter.recordFailure("10.2.0." + (i % 250), "u" + i);
        now.addAndGet(LoginRateLimiter.REGISTER_WINDOW_MILLIS + WINDOW);
        for (int i = 0; i < 600; i++) limiter.checkLogin("10.3.0.1", "x");
        assertTrue(limiter.trackedKeys() < 10, "Khóa hết hạn phải được dọn: " + limiter.trackedKeys());
    }

    @Test
    void listsActiveBlocksAndAdminCanUnblock() {
        for (int i = 0; i < 5; i++) limiter.recordFailure("198.51.100.20", "Alice");
        var blocks = limiter.activeBlocks();
        assertEquals(1, blocks.size());
        var block = blocks.get(0);
        assertEquals("PAIR", block.kind());
        assertEquals("198.51.100.20", block.ip());
        assertEquals("alice", block.account());
        assertFalse(limiter.checkLogin("198.51.100.20", "alice").allowed());
        assertTrue(limiter.unblock(block.key()));
        assertTrue(limiter.checkLogin("198.51.100.20", "alice").allowed());
        assertTrue(limiter.activeBlocks().isEmpty());
        assertFalse(limiter.unblock(block.key()));
        for (int i = 0; i < 5; i++) assertTrue(limiter.tryRegister("198.51.100.21"));
        assertFalse(limiter.tryRegister("198.51.100.21"));
        assertEquals("REGISTER", limiter.activeBlocks().get(0).kind());
    }
}
