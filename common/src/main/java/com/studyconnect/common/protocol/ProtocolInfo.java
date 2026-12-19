package com.studyconnect.common.protocol;


public final class ProtocolInfo {
    public static final int VERSION_LEGACY = 1;
    public static final int VERSION_GROUPS = 2;
    /**
     * v3: đợt nâng cấp toàn diện — phân quyền RBAC (vai trò/quyền trong AuthResponseDTO, GET_MY_PERMISSIONS,
     * PERMISSIONS_CHANGED), báo cáo vi phạm và kiểm duyệt, hạn chế quyền,
     * thống kê tài liệu và bảng xếp hạng (FEATURE_DOCUMENT_STATS). Action/sự kiện mới chỉ gửi cho Client v3.
     */
    public static final int VERSION_RBAC = 3;
    public static final int CURRENT = VERSION_RBAC;

    public static final String FEATURE_GROUP_CHAT = "GROUP_CHAT";
    public static final String FEATURE_GROUP_CALL = "GROUP_CALL";
    public static final String FEATURE_STUDY_GROUPS = "STUDY_GROUPS";
    public static final String FEATURE_DOCUMENT_LIBRARY = "DOCUMENT_LIBRARY";
    public static final String FEATURE_RBAC = "RBAC";
    public static final String FEATURE_MODERATION = "MODERATION";
    public static final String FEATURE_DOCUMENT_STATS = "DOCUMENT_STATS";

    private ProtocolInfo() {
    }
}
