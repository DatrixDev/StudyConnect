package com.studyconnect.common.protocol;

public enum ServerEventType {
    POST_CREATED,
    POST_UPDATED,
    POST_REMOVED,
    POST_LIKE_UPDATED,
    COMMENT_CREATED,
    COMMENT_REMOVED,
    ONLINE_USERS_UPDATED,
    MESSAGE_RECEIVED,
    MESSAGE_READ,
    MESSAGE_STATUS_UPDATED,
    PEER_STATUS_CHANGED,
    NOTIFICATION_CREATED,
    FOLLOW_UPDATED,
    SESSION_REVOKED,

    CALL_UPDATED,


    GROUP_MESSAGE_RECEIVED(ProtocolInfo.VERSION_GROUPS),
    GROUP_RECEIPT_UPDATED(ProtocolInfo.VERSION_GROUPS),
    GROUP_UPDATED(ProtocolInfo.VERSION_GROUPS),
    GROUP_REMOVED(ProtocolInfo.VERSION_GROUPS),
    GROUP_CALL_UPDATED(ProtocolInfo.VERSION_GROUPS),
    STUDY_GROUP_UPDATED(ProtocolInfo.VERSION_GROUPS),
    DOCUMENT_UPDATED(ProtocolInfo.VERSION_GROUPS),
    /** Vai trò/quyền của người nhận vừa thay đổi; data là {@code AccessDTO} mới. */
    PERMISSIONS_CHANGED(ProtocolInfo.VERSION_RBAC),
    /** Hàng chờ báo cáo thay đổi; gửi cho người có quyền REPORT_VIEW, data là số báo cáo đang mở. */
    MODERATION_QUEUE_CHANGED(ProtocolInfo.VERSION_RBAC),
    /** Yêu cầu Nexora AI của người nhận đổi trạng thái; data là {@code AiJobEventDTO}. */
    AI_JOB_UPDATED(ProtocolInfo.VERSION_RBAC),
    /** Giai đoạn 5: bản tóm tắt / đề trắc nghiệm / bộ thẻ / gợi ý đã đổi trạng thái (LearningEventDTO). */
    LEARNING_UPDATED(ProtocolInfo.VERSION_RBAC),
    /** Giai đoạn 6: đề xuất kiểm duyệt của Nexora đổi trạng thái; gửi cho người yêu cầu (AiReviewDTO). */
    MODERATION_AI_UPDATED(ProtocolInfo.VERSION_RBAC);

    private final int minProtocolVersion;

    ServerEventType() {
        this(ProtocolInfo.VERSION_LEGACY);
    }

    ServerEventType(int minProtocolVersion) {
        this.minProtocolVersion = minProtocolVersion;
    }

    
    public int getMinProtocolVersion() {
        return minProtocolVersion;
    }
}
