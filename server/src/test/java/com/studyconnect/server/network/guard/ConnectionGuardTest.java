package com.studyconnect.server.network.guard;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionGuardTest {
    private final AtomicLong now = new AtomicLong(1_000_000);

    @Test
    void limitsConcurrentConnectionsPerIp() throws Exception {
        ConnectionGuard guard = new ConnectionGuard(2, 100, now::get);
        InetAddress a = InetAddress.getByName("198.51.100.7");
        InetAddress b = InetAddress.getByName("198.51.100.8");
        assertTrue(guard.tryAcquire(a).allowed());
        assertTrue(guard.tryAcquire(a).allowed());
        ConnectionGuard.Decision third = guard.tryAcquire(a);
        assertFalse(third.allowed());
        assertTrue(third.reason().contains("198.51.100.7"));
        assertTrue(guard.tryAcquire(b).allowed(), "IP khác không bị ảnh hưởng");
        guard.release(a);
        assertTrue(guard.tryAcquire(a).allowed(), "đóng một kết nối thì mở được kết nối mới");
        assertEquals(1, guard.rejectedTotal());
        assertEquals("198.51.100.7", guard.snapshot().get(0).ip());
    }

    @Test
    void limitsNewConnectionsPerMinute() throws Exception {
        ConnectionGuard guard = new ConnectionGuard(100, 3, now::get);
        InetAddress a = InetAddress.getByName("203.0.113.9");
        for (int i = 0; i < 3; i++) {
            assertTrue(guard.tryAcquire(a).allowed());
            guard.release(a);
        }
        assertFalse(guard.tryAcquire(a).allowed(), "kết nối rồi đóng liên tục vẫn bị giới hạn theo phút");
        now.addAndGet(ConnectionGuard.WINDOW_MILLIS);
        assertTrue(guard.tryAcquire(a).allowed());
        guard.release(a);
        guard.release(a);
        assertEquals(0, guard.snapshot().stream().mapToInt(ConnectionGuard.Snapshot::open).sum(),
                "release thừa không làm số kết nối âm");
    }
}
