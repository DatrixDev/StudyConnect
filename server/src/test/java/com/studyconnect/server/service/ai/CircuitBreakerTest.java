package com.studyconnect.server.service.ai;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircuitBreakerTest {
    private final AtomicLong now = new AtomicLong(1_000);
    private final CircuitBreaker breaker = new CircuitBreaker("CHAT", 3, 10_000, now::get);

    @Test
    void opensAfterConsecutiveFailuresAndLetsOneTrialThroughLater() {
        for (int i = 0; i < 2; i++) {
            assertTrue(breaker.tryAcquire());
            breaker.onFailure();
        }
        assertEquals(CircuitBreaker.State.CLOSED, breaker.state(), "Chưa đủ 3 lỗi liên tiếp");
        assertTrue(breaker.tryAcquire());
        breaker.onFailure();
        assertEquals(CircuitBreaker.State.OPEN, breaker.state());
        assertFalse(breaker.tryAcquire(), "Đang ngắt thì từ chối ngay");
        assertEquals(10_000, breaker.retryAfterMillis());

        now.addAndGet(10_000);
        assertEquals(CircuitBreaker.State.HALF_OPEN, breaker.state());
        assertTrue(breaker.tryAcquire(), "Hết thời gian ngắt: cho một yêu cầu thử");
        assertFalse(breaker.tryAcquire(), "Chỉ một yêu cầu thử cùng lúc");
        breaker.onFailure();
        assertEquals(CircuitBreaker.State.OPEN, breaker.state(), "Thử thất bại thì ngắt tiếp");
        assertEquals(2, breaker.totalOpens());

        now.addAndGet(10_000);
        assertTrue(breaker.tryAcquire());
        breaker.onSuccess();
        assertEquals(CircuitBreaker.State.CLOSED, breaker.state());
        assertEquals(0, breaker.consecutiveFailures());
    }

    @Test
    void successResetsTheCountAndCancelledTrialFreesTheSlot() {
        breaker.onFailure();
        breaker.onFailure();
        breaker.onSuccess();
        breaker.onFailure();
        breaker.onFailure();
        assertEquals(CircuitBreaker.State.CLOSED, breaker.state(), "Lỗi không liên tiếp thì không ngắt");

        breaker.onFailure();
        now.addAndGet(10_001);
        assertTrue(breaker.tryAcquire());
        breaker.release();
        assertTrue(breaker.tryAcquire(), "Yêu cầu thử bị hủy thì cho yêu cầu khác thử");
    }
}
