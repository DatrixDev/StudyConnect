package com.studyconnect.common.protocol;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Danh mục quyền của StudyConnect. Mã ({@link #name()}) khớp cột {@code permissions.code}
 * trong migration V10. Server là nơi quyết định quyền; Client chỉ dùng danh sách này để
 * ẩn/hiện giao diện.
 */
public enum Permission {
    PROFILE_UPDATE(Category.USER, "Sửa hồ sơ cá nhân và ảnh đại diện"),
    USER_FOLLOW(Category.USER, "Theo dõi người dùng khác"),
    POST_CREATE(Category.USER, "Đăng bài viết và tệp đính kèm"),
    POST_UPDATE_OWN(Category.USER, "Sửa bài viết của mình"),
    POST_LIKE(Category.USER, "Thích bài viết"),
    COMMENT_CREATE(Category.USER, "Bình luận bài viết"),
    CONTENT_REPORT(Category.USER, "Báo cáo nội dung vi phạm"),
    MESSAGE_SEND(Category.USER, "Gửi tin nhắn 1-1"),
    AUDIO_CALL(Category.USER, "Gọi thoại 1-1"),
    VIDEO_CALL(Category.USER, "Gọi video 1-1"),
    GROUP_CREATE(Category.USER, "Tạo nhóm chat"),
    GROUP_MESSAGE_SEND(Category.USER, "Gửi tin nhắn nhóm"),
    GROUP_CALL(Category.USER, "Bắt đầu hoặc tham gia cuộc gọi nhóm"),
    STUDY_GROUP_CREATE(Category.USER, "Tạo nhóm học tập"),
    STUDY_GROUP_POST_CREATE(Category.USER, "Đăng bài thảo luận trong nhóm học tập"),
    DOCUMENT_UPLOAD(Category.USER, "Tải tài liệu lên thư viện và sửa tài liệu của mình"),
    DOCUMENT_DOWNLOAD(Category.USER, "Tải về và xem trước tài liệu"),
    AI_CHAT(Category.USER, "Hỏi đáp với Nexora AI"),
    AI_GENERATE_QUIZ(Category.USER, "Tạo đề trắc nghiệm bằng Nexora AI"),
    AI_GENERATE_FLASHCARD(Category.USER, "Tạo flashcard bằng Nexora AI"),

    CONTENT_MODERATE(Category.MODERATION, "Ẩn, khôi phục, xóa bài viết, bình luận, tài liệu của người khác"),
    REPORT_VIEW(Category.MODERATION, "Xem danh sách báo cáo vi phạm"),
    REPORT_HANDLE(Category.MODERATION, "Xử lý báo cáo vi phạm"),
    USER_WARN(Category.MODERATION, "Cảnh báo người dùng"),
    USER_RESTRICT(Category.MODERATION, "Hạn chế quyền của người dùng có thời hạn"),
    MODERATION_HISTORY_VIEW(Category.MODERATION, "Xem lịch sử kiểm duyệt"),

    DASHBOARD_VIEW(Category.ADMIN, "Xem Dashboard và thống kê"),
    USER_VIEW(Category.ADMIN, "Xem danh sách, chi tiết và vai trò người dùng"),
    USER_LOCK(Category.ADMIN, "Khóa và mở khóa tài khoản"),
    SESSION_MANAGE(Category.ADMIN, "Quản lý phiên đăng nhập, ngắt kết nối Client"),
    GROUP_MANAGE(Category.ADMIN, "Quản lý nhóm chat và nhóm học tập"),
    DOCUMENT_MANAGE(Category.ADMIN, "Quản lý tài liệu và tệp toàn hệ thống"),
    CALL_MANAGE(Category.ADMIN, "Theo dõi và kết thúc cuộc gọi"),
    NETWORK_MONITOR(Category.ADMIN, "Theo dõi mạng TCP/UDP"),
    AI_MONITOR(Category.ADMIN, "Theo dõi hoạt động Nexora AI"),
    SECURITY_VIEW(Category.ADMIN, "Xem sự kiện bảo mật"),

    ROLE_MANAGE(Category.SYSTEM, "Gán và thu hồi vai trò"),
    PERMISSION_MANAGE(Category.SYSTEM, "Tạo, sửa vai trò và phân quyền"),
    ADMIN_ACCOUNT_MANAGE(Category.SYSTEM, "Quản lý tài khoản có vai trò quản trị"),
    SYSTEM_CONFIG(Category.SYSTEM, "Thay đổi cấu hình hệ thống"),
    BACKUP_MANAGE(Category.SYSTEM, "Sao lưu và khôi phục dữ liệu"),
    SECURITY_MANAGE(Category.SYSTEM, "Quản lý bảo mật cấp cao"),
    AUDIT_LOG_VIEW(Category.SYSTEM, "Xem nhật ký kiểm toán");

    /** Nhóm quyền, khớp cột {@code permissions.category}. */
    public enum Category {
        USER("Người dùng"),
        MODERATION("Kiểm duyệt"),
        ADMIN("Quản trị"),
        SYSTEM("Hệ thống");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final Category category;
    private final String description;

    Permission(Category category, String description) {
        this.category = category;
        this.description = description;
    }

    public Category getCategory() {
        return category;
    }

    public String getDescription() {
        return description;
    }

    /** Trả về null khi mã không thuộc danh mục (ví dụ quyền do Server mới hơn thêm vào). */
    public static Permission fromCode(String code) {
        if (code == null || code.isBlank()) return null;
        try {
            return valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    public static Set<Permission> inCategories(Category... categories) {
        EnumSet<Permission> result = EnumSet.noneOf(Permission.class);
        for (Permission permission : values()) {
            for (Category category : categories) {
                if (permission.category == category) result.add(permission);
            }
        }
        return result;
    }
}
