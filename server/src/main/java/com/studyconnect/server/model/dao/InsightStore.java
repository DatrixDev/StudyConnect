package com.studyconnect.server.model.dao;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Dữ liệu cho Nexora hỗ trợ quản trị (Giai đoạn 6, migration V15): bằng chứng của một báo cáo vi phạm, đề xuất kiểm
 * duyệt của AI, số liệu sự kiện bảo mật và báo cáo phân tích bảo mật. Mọi số liệu đọc thẳng từ database.
 */
public interface InsightStore {
    String PENDING = "PENDING";
    String READY = "READY";
    String FAILED = "FAILED";
    String CANCELLED = "CANCELLED";

    // ------------------------------------------------------------------ bằng chứng kiểm duyệt

    record ReportContext(long id, String targetType, long targetId, Long ownerId, long reporterId, String reason,
                         String detail, String status, long createdAt) {
        public boolean open() {
            return "PENDING".equals(status) || "IN_REVIEW".equals(status);
        }
    }

    /** Mọi báo cáo về cùng một nội dung. */
    record ReportStats(int total, int open, int distinctReporters, Map<String, Integer> reasons) {
    }

    record OwnerProfile(long id, String username, String fullName, String status, long createdAt) {
    }

    /** Hoạt động và lịch sử kiểm duyệt của chủ nội dung. duplicates7d: số bài/bình luận khác trùng y nội dung. */
    record OwnerActivity(int posts24h, int comments24h, int posts7d, int comments7d, int duplicates7d, int warnings,
                         int restrictions, int contentRemovals, int activeRestrictions, int reportsAgainst90d,
                         int reportersAgainst90d) {
    }

    /** Nội dung bị báo cáo. Với tài liệu chỉ có thông tin mô tả; indexed cho biết workflow có thể đọc trích đoạn. */
    record ContentSnapshot(String title, String body, String subject, String fileName, String extension,
                           String fileKind, Long sizeBytes, boolean hasAttachment, String status, long createdAt,
                           String parentTitle, boolean indexed) {
    }

    record OwnerItem(String kind, long id, String title, String excerpt, String status, long createdAt) {
    }

    // ------------------------------------------------------------------ đề xuất kiểm duyệt

    record NewReview(long reportId, String targetType, long targetId, long requestedBy, String signalsJson) {
    }

    record ReviewResult(String category, String severity, Integer confidence, String summary, String explanation,
                        String suggestedAction, String coverage, String model) {
    }

    /** Quyết định của kiểm duyệt viên suy ra từ lịch sử kiểm duyệt; null khi báo cáo còn mở. */
    record Decision(String decision, String decidedByName, Long decidedAt) {
    }

    record Review(long id, long reportId, String targetType, long targetId, Long requestedBy, String requestedByName,
                  String status, String category, String severity, Integer confidence, String summary,
                  String explanation, String suggestedAction, String signalsJson, String coverage, String model,
                  String errorMessage, Long jobId, long createdAt, Long completedAt, Decision decision) {
    }

    Optional<ReportContext> report(long reportId) throws SQLException;

    ReportStats reportStats(String targetType, long targetId) throws SQLException;

    Optional<OwnerProfile> owner(long userId) throws SQLException;

    /**
     * @param targetType loại nội dung bị báo cáo (để đếm nội dung trùng cùng loại); USER/DOCUMENT thì không đếm trùng
     * @param targetId   mã nội dung bị báo cáo (loại khỏi phép đếm trùng)
     */
    OwnerActivity ownerActivity(long userId, String targetType, long targetId) throws SQLException;

    Optional<ContentSnapshot> content(String targetType, long targetId) throws SQLException;

    /** Bài viết và bình luận gần nhất của một tài khoản (khi báo cáo nhắm vào tài khoản). */
    List<OwnerItem> recentItems(long userId, int limit) throws SQLException;

    long createReview(NewReview review) throws SQLException;

    void attachReviewJob(long reviewId, long jobId) throws SQLException;

    /** Chỉ cập nhật đề xuất đang PENDING; trả về false nếu đã kết thúc trước đó. */
    boolean finishReview(long reviewId, String status, ReviewResult result, String errorMessage) throws SQLException;

    Optional<Review> review(long reviewId) throws SQLException;

    List<Review> reviewsForReport(long reportId, int limit) throws SQLException;

    List<Review> recentReviews(int limit) throws SQLException;

    boolean hasPendingReview(long reportId) throws SQLException;

    int countReviewsSince(long userId, long sinceMillis) throws SQLException;

    // ------------------------------------------------------------------ phân tích bảo mật

    record EventCount(String eventType, String severity, int count, long lastAt) {
    }

    /** Gom sự kiện theo một khóa (IP hoặc tên đăng nhập); distinctOther: số tên/IP khác nhau đi kèm. */
    record SourceCount(String key, int count, int distinctOther, long firstAt, long lastAt) {
    }

    record EventRow(String eventType, String severity, Long userId, String loginName, String sourceIp, String detail,
                    long createdAt) {
    }

    /** Đăng nhập thành công vào tài khoản có vai trò quản trị từ IP chưa thấy trong khoảng tham chiếu trước đó. */
    record NewIpLogin(long userId, String loginName, String sourceIp, long at) {
    }

    record NewSecurityReport(Long requestedBy, String requestedByName, int windowHours, String findingsJson,
                             int findingCount) {
    }

    record SecurityReport(long id, Long requestedBy, String requestedByName, int windowHours, String status,
                          String findingsJson, int findingCount, String riskLevel, String content, String model,
                          String errorMessage, Long jobId, long createdAt, Long completedAt) {
    }

    List<EventCount> eventCounts(long sinceMillis) throws SQLException;

    List<SourceCount> eventsByIp(List<String> eventTypes, long sinceMillis, int minimum) throws SQLException;

    List<SourceCount> eventsByLogin(List<String> eventTypes, long sinceMillis, int minimum) throws SQLException;

    List<SourceCount> eventsByUser(List<String> eventTypes, long sinceMillis, int minimum) throws SQLException;

    /** Cặp IP + tài khoản đăng nhập thành công sau ít nhất minimumFailures lần sai trong cửa sổ. */
    List<SourceCount> successAfterFailures(long sinceMillis, int minimumFailures) throws SQLException;

    List<NewIpLogin> adminLoginsFromNewIp(long sinceMillis, int lookbackDays) throws SQLException;

    List<EventRow> events(List<String> eventTypes, long sinceMillis, int limit) throws SQLException;

    long createSecurityReport(NewSecurityReport report) throws SQLException;

    void attachSecurityJob(long reportId, long jobId) throws SQLException;

    boolean finishSecurityReport(long reportId, String status, String riskLevel, String content, String model,
                                 String errorMessage) throws SQLException;

    Optional<SecurityReport> securityReport(long reportId) throws SQLException;

    List<SecurityReport> securityReports(int limit) throws SQLException;

    // ------------------------------------------------------------------ chung

    /** Sau khi Server khởi động lại: đề xuất/báo cáo còn PENDING tạo trước mốc khởi động thành FAILED. */
    int failInterrupted(String message, long createdBeforeMillis) throws SQLException;

    /** Số đề trắc nghiệm, bộ thẻ, thẻ và bản tóm tắt đã tạo (V14); null nếu chưa có V14. */
    record LearningTotals(int summaries, int quizzes, int quizQuestions, int decks, int cards, int quizAttempts,
                          int cardReviews) {
    }

    LearningTotals learningTotals() throws SQLException;
}
