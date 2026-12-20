package com.studyconnect.server.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SecurityEventThrottleTest {

    @Test
    void recordsFirstEventPerWindowAndCountsTheRest() {
        AtomicLong now = new AtomicLong(1_000);
        SecurityEventThrottle throttle = new SecurityEventThrottle(60_000, now::get);
        SecurityEventThrottle.Decision first = throttle.check("UPLOAD_REJECTED|10.0.0.5");
        assertTrue(first.record());
        assertEquals(0, first.suppressed());
        for (int i = 0; i < 4; i++) assertFalse(throttle.check("UPLOAD_REJECTED|10.0.0.5").record());
        assertTrue(throttle.check("UPLOAD_REJECTED|10.0.0.6").record(), "Khóa khác không bị gộp");

        now.addAndGet(60_000);
        SecurityEventThrottle.Decision next = throttle.check("UPLOAD_REJECTED|10.0.0.5");
        assertTrue(next.record());
        assertEquals(4, next.suppressed(), "Số lần đã gộp được cộng vào lần ghi kế tiếp");
        assertEquals(0, throttle.check("UPLOAD_REJECTED|10.0.0.6").suppressed());
    }

    @Test
    void suppressedCountIsAppendedToDetail() {
        assertEquals("Tệp quá lớn", SecurityEventThrottle.withSuppressed("Tệp quá lớn", 0));
        assertEquals("Tệp quá lớn (+3 lần tương tự trước đó chưa ghi riêng)",
                SecurityEventThrottle.withSuppressed("Tệp quá lớn", 3));
        assertEquals("(+2 lần tương tự trước đó chưa ghi riêng)", SecurityEventThrottle.withSuppressed(null, 2));
    }
}
