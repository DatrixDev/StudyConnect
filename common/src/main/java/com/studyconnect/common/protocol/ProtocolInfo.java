package com.studyconnect.common.protocol;


public final class ProtocolInfo {
    public static final int VERSION_LEGACY = 1;
    public static final int VERSION_GROUPS = 2;
    /**
     * v3: đợt nâng cấp toàn diện — phân quyền RBAC (vai trò/quyền trong AuthResponseDTO, GET_MY_PERMISSIONS,
     * PERMISSIONS_CHANGED), báo cáo vi phạm và kiểm duyệt, hạn chế quyền,
     * thống kê tài liệu và bảng xếp hạng (FEATURE_DOCUMENT_STATS), hội thoại Nexora AI (FEATURE_AI_CONVERSATIONS).
     * Action/sự kiện mới chỉ gửi cho Client v3.
     */
    public static final int VERSION_RBAC = 3;
    /**
     * Client biết mã hóa media UDP ({@link MediaCrypto}). Server chỉ cấp khóa media cho cuộc gọi khi mọi người tham gia
     * đều đạt phiên bản này; nếu không, cuộc gọi chạy dạng rõ như trước để Client cũ vẫn gọi được.
     */
    public static final int VERSION_MEDIA_CRYPTO = 4;
    public static final int CURRENT = VERSION_MEDIA_CRYPTO;

    public static final String FEATURE_GROUP_CHAT = "GROUP_CHAT";
    public static final String FEATURE_GROUP_CALL = "GROUP_CALL";
    public static final String FEATURE_STUDY_GROUPS = "STUDY_GROUPS";
    public static final String FEATURE_DOCUMENT_LIBRARY = "DOCUMENT_LIBRARY";
    public static final String FEATURE_RBAC = "RBAC";
    public static final String FEATURE_MODERATION = "MODERATION";
    public static final String FEATURE_DOCUMENT_STATS = "DOCUMENT_STATS";
    /** Giai đoạn 4: hội thoại Nexora AI lưu ở Server, kết quả đẩy qua AI_JOB_UPDATED, hủy/tạo lại câu trả lời. */
    public static final String FEATURE_AI_CONVERSATIONS = "AI_CONVERSATIONS";
    /**
     * Giai đoạn 5: trang Học tập (tóm tắt, trắc nghiệm chấm ở Server, thẻ ghi nhớ ôn ngắt quãng, gợi ý tài liệu).
     * Bật khi database có V14; từng chức năng tạo bằng AI có dùng được hay không thì hỏi LEARNING_STATUS.
     */
    public static final String FEATURE_AI_LEARNING = "AI_LEARNING";
    /**
     * Giai đoạn 6: Nexora gợi ý cho kiểm duyệt viên (phân tích báo cáo vi phạm, chỉ để tham khảo). Bật khi database có
     * V15 và Server đã cấu hình workflow kiểm duyệt.
     */
    public static final String FEATURE_AI_MODERATION = "AI_MODERATION";

    private ProtocolInfo() {
    }
}
