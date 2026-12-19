package com.studyconnect.server.security;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Mã ủy quyền ngắn hạn cho một yêu cầu Nexora AI. Server gửi mã này cho n8n thay vì session token
 * đăng nhập của người dùng: n8n chỉ dùng được mã trong lúc yêu cầu đang xử lý, chỉ cho đúng người dùng
 * và đúng tài liệu đã được Server kiểm tra quyền, và không thể dùng để gọi các chức năng khác.
 */
public final class AiRequestGrants {
    public static final String PREFIX = "aig_";
    private static final int MAX_ACTIVE = 10_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final AiRequestGrants SHARED = new AiRequestGrants(System::currentTimeMillis);

    /**
     * @param attachmentId   tệp đính kèm bài viết (công khai cho người đăng nhập) hoặc null
     * @param aiAttachmentId tệp người dùng tải lên riêng cho AI (chỉ chủ sở hữu) hoặc null
     */
    public record Grant(String token, long userId, Long attachmentId, Long aiAttachmentId, long expiresAt) {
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
        if (userId <= 0 || ttlMillis <= 0) throw new IllegalArgumentException("Grant AI không hợp lệ");
        long now = clock.getAsLong();
        if (grants.size() >= MAX_ACTIVE) purgeExpired(now);
        if (grants.size() >= MAX_ACTIVE) throw new IllegalStateException("Nexora AI đang quá tải, vui lòng thử lại sau.");
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Grant grant = new Grant(token, userId, attachmentId, aiAttachmentId, now + ttlMillis);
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
