package com.studyconnect.server.network.session;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class SessionManagerTest {
    @Test
    void expiresAtDeadlineWithoutExtendingOnRead() {
        AtomicLong now = new AtomicLong(1000);
        SessionManager sessions = new SessionManager(100, now::get);
        String token = sessions.createSession(1);
        now.set(1099);
        assertEquals(1L, sessions.getUserId(token));
        now.set(1100);
        assertNull(sessions.getUserId(token));
        assertTrue(sessions.getActiveUserIds().isEmpty());
    }

    @Test
    void revokeRemovesEveryTokenForOnlyTheSelectedUser() {
        SessionManager sessions = new SessionManager(1000, () -> 0);
        String first = sessions.createSession(1);
        String second = sessions.createSession(1);
        String other = sessions.createSession(2);
        sessions.removeUserSessions(1);
        assertNull(sessions.getUserId(first));
        assertNull(sessions.getUserId(second));
        assertEquals(2L, sessions.getUserId(other));
        sessions.removeSession(other);
        assertFalse(sessions.isValid(other));
    }

    @Test
    void activeUsersExcludeExpiredSessionsEvenWithoutARequest() {
        AtomicLong now = new AtomicLong();
        SessionManager sessions = new SessionManager(100, now::get);
        sessions.createSession(1);
        now.set(50);
        sessions.createSession(2);
        now.set(100);
        assertEquals(java.util.Set.of(2L), sessions.getActiveUserIds());
    }

    @Test
    void concurrentSessionCreationAndRevocationRemainConsistent() throws Exception {
        SessionManager sessions = new SessionManager(1000, () -> 0);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> tokens = new ArrayList<>();
            for (int index = 0; index < 64; index++) tokens.add(pool.submit(() -> sessions.createSession(1)));
            List<String> created = new ArrayList<>();
            for (Future<String> token : tokens) created.add(token.get(3, TimeUnit.SECONDS));
            assertEquals(64, new java.util.HashSet<>(created).size());
            sessions.removeUserSessions(1);
            for (String token : created) assertFalse(sessions.isValid(token));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsInvalidUserOrTimeoutAndUnknownTokens() {
        assertThrows(IllegalArgumentException.class, () -> new SessionManager(0, () -> 0));
        SessionManager sessions = new SessionManager(100, () -> 0);
        assertThrows(IllegalArgumentException.class, () -> sessions.createSession(0));
        assertNull(sessions.getUserId(null));
        assertNull(sessions.getUserId(""));
        assertNull(sessions.getUserId("unknown"));
    }
}
