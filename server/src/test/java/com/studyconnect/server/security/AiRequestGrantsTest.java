package com.studyconnect.server.security;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AiRequestGrantsTest {
    private final AtomicLong now = new AtomicLong(5_000_000);
    private final AiRequestGrants grants = new AiRequestGrants(now::get);

    @Test
    void grantsAreRandomScopedAndExpire() {
        AiRequestGrants.Grant grant = grants.issue(7, 11L, null, 1_000);
        assertTrue(grant.token().startsWith(AiRequestGrants.PREFIX));
        assertTrue(grant.token().length() > 40);
        AiRequestGrants.Grant found = grants.find(grant.token()).orElseThrow();
        assertEquals(7, found.userId());
        assertEquals(11L, found.attachmentId());
        assertNull(found.aiAttachmentId());

        now.addAndGet(1_000);
        assertTrue(grants.find(grant.token()).isEmpty(), "Hết hạn");
        assertEquals(0, grants.size(), "Grant hết hạn được dọn khi tra cứu");
    }

    @Test
    void revokedAndForeignTokensAreRejected() {
        AiRequestGrants.Grant grant = grants.issue(7, null, 3L, 60_000);
        grants.revoke(grant.token());
        assertTrue(grants.find(grant.token()).isEmpty());
        assertTrue(grants.find("2f1c9a3e-session-token").isEmpty(), "Session token không phải grant");
        assertTrue(grants.find(null).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> grants.issue(0, null, null, 1000));
    }

    @Test
    void tokensAreUnique() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 500; i++) tokens.add(grants.issue(1, null, null, 60_000).token());
        assertEquals(500, tokens.size());
    }
}
