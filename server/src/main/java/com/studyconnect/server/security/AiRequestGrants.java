package com.studyconnect.server.security;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;






public final class AiRequestGrants {
    public static final String PREFIX = "aig_";
    private static final int MAX_ACTIVE = 10_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final AiRequestGrants SHARED = new AiRequestGrants(System::currentTimeMillis);


    public static final String PURPOSE_QUERY = "QUERY";

    public static final String PURPOSE_INDEX = "INDEX";







    public record Grant(String token, long userId, Long attachmentId, Long aiAttachmentId, Long documentId,
                        String purpose, long expiresAt) {

        public boolean openScope() {
            return attachmentId == null && aiAttachmentId == null && documentId == null;
        }
    }


    public record Scope(Long attachmentId, Long aiAttachmentId, Long documentId, String purpose) {
        public static Scope open() {
            return new Scope(null, null, null, PURPOSE_QUERY);
        }
    }

    private final Map<String, Grant> grants = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    AiRequestGrants(LongSupplier clock) {
        this.clock = clock;
    }

    public static AiRequestGrants getDefault() {
        return SHARED;
    }

    public Grant issue(long userId, Long attachmentId, Long aiAttachmentId, long ttlMillis) {
        return issue(userId, new Scope(attachmentId, aiAttachmentId, null, PURPOSE_QUERY), ttlMillis);
    }

    public Grant issue(long userId, Scope scope, long ttlMillis) {
        if (userId <= 0 || ttlMillis <= 0 || scope == null) throw new IllegalArgumentException("Grant AI không hợp lệ");
        String purpose = PURPOSE_INDEX.equals(scope.purpose()) ? PURPOSE_INDEX : PURPOSE_QUERY;
        long now = clock.getAsLong();
        if (grants.size() >= MAX_ACTIVE) purgeExpired(now);
        if (grants.size() >= MAX_ACTIVE) throw new IllegalStateException("Nexora AI đang quá tải, vui lòng thử lại sau.");
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Grant grant = new Grant(token, userId, scope.attachmentId(), scope.aiAttachmentId(), scope.documentId(),
                purpose, now + ttlMillis);
        grants.put(token, grant);
        return grant;
    }

    public Optional<Grant> find(String token) {
        if (token == null || !token.startsWith(PREFIX)) return Optional.empty();
        Grant grant = grants.get(token);
        if (grant == null) return Optional.empty();
        if (grant.expiresAt() <= clock.getAsLong()) {
            grants.remove(token, grant);
            return Optional.empty();
        }
        return Optional.of(grant);
    }

    public void revoke(String token) {
        if (token != null) grants.remove(token);
    }

    int size() {
        return grants.size();
    }

    private void purgeExpired(long now) {
        Iterator<Grant> iterator = grants.values().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().expiresAt() <= now) iterator.remove();
        }
    }
}
