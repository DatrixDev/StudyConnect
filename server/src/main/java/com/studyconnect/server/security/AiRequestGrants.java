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

    /** Grant cho một câu hỏi của người dùng. */
    public static final String PURPOSE_QUERY = "QUERY";
    /** Grant cho workflow nạp một tài liệu thư viện vào Qdrant; chỉ đọc được đúng tài liệu đó. */
    public static final String PURPOSE_INDEX = "INDEX";

    /**
     * @param attachmentId   tệp đính kèm bài viết (công khai cho người đăng nhập) hoặc null
     * @param aiAttachmentId tệp người dùng tải lên riêng cho AI (chỉ chủ sở hữu) hoặc null
     * @param documentId     tài liệu thư viện mà grant được phép đọc nội dung, hoặc null
     * @param purpose        {@link #PURPOSE_QUERY} hoặc {@link #PURPOSE_INDEX}
     */
    public record Grant(String token, long userId, Long attachmentId, Long aiAttachmentId, Long documentId,
                        String purpose, long expiresAt) {
        /** Grant không gắn với một tệp cụ thể: được tra cứu mọi tài liệu người dùng có quyền xem. */
        public boolean openScope() {
            return attachmentId == null && aiAttachmentId == null && documentId == null;
        }
    }

    /** Phạm vi của grant: nhiều nhất một nguồn cụ thể. */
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
