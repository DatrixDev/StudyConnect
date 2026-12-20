package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Đề xuất kiểm duyệt của Nexora cho một báo cáo vi phạm (Giai đoạn 6). AI chỉ gợi ý: Server không tự ẩn, xóa nội dung hay
 * hạn chế tài khoản theo đề xuất này. Quyết định cuối cùng là thao tác của kiểm duyệt viên trên báo cáo (lịch sử kiểm
 * duyệt), được đối chiếu lại ở các trường {@code decision*}.
 */
public class AiReviewDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String PENDING = "PENDING";
    public static final String READY = "READY";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    /** Mức độ nội dung có trong tài liệu gửi cho AI. */
    public static final String COVERAGE_FULL = "FULL";
    public static final String COVERAGE_EXCERPT = "EXCERPT";
    public static final String COVERAGE_METADATA = "METADATA";

    public static final String CATEGORY_CLEAN = "CLEAN";
    public static final String SEVERITY_NONE = "NONE";

    public static final String ACTION_NONE = "NONE";
    public static final String ACTION_WARN = "WARN";
    public static final String ACTION_HIDE = "HIDE";
    public static final String ACTION_DELETE = "DELETE";
    public static final String ACTION_RESTRICT = "RESTRICT";

    /** Quyết định của kiểm duyệt viên, suy ra từ lịch sử kiểm duyệt của báo cáo. */
    public static final String DECISION_DISMISS = "DISMISS";
    public static final String DECISION_RESOLVE = "RESOLVE";
    public static final String DECISION_HIDE = "HIDE";
    public static final String DECISION_DELETE = "DELETE";
    public static final String DECISION_WARN = "WARN";
    public static final String DECISION_RESTRICT = "RESTRICT";

    private static final Map<String, String> CATEGORIES = new LinkedHashMap<>();
    private static final Map<String, String> SEVERITIES = new LinkedHashMap<>();
    private static final Map<String, String> ACTIONS = new LinkedHashMap<>();
    private static final Map<String, String> DECISIONS = new LinkedHashMap<>();

    static {
        CATEGORIES.put(CATEGORY_CLEAN, "Không thấy vi phạm");
        CATEGORIES.put("SPAM", "Spam / quảng cáo");
        CATEGORIES.put("INAPPROPRIATE", "Nội dung không phù hợp");
        CATEGORIES.put("HARASSMENT", "Quấy rối / xúc phạm");
        CATEGORIES.put("SCAM", "Lừa đảo");
        CATEGORIES.put("COPYRIGHT", "Vi phạm bản quyền");
        CATEGORIES.put("MALWARE", "Tệp độc hại / liên kết nguy hiểm");
        CATEGORIES.put("MISINFORMATION", "Thông tin sai lệch");
        CATEGORIES.put("OTHER", "Khác");
        SEVERITIES.put(SEVERITY_NONE, "Không");
        SEVERITIES.put("LOW", "Thấp");
        SEVERITIES.put("MEDIUM", "Trung bình");
        SEVERITIES.put("HIGH", "Cao");
        SEVERITIES.put("CRITICAL", "Nghiêm trọng");
        ACTIONS.put(ACTION_NONE, "Không cần xử lý (bỏ qua báo cáo)");
        ACTIONS.put(ACTION_WARN, "Cảnh báo chủ sở hữu");
        ACTIONS.put(ACTION_HIDE, "Ẩn nội dung");
        ACTIONS.put(ACTION_DELETE, "Xóa nội dung");
        ACTIONS.put(ACTION_RESTRICT, "Hạn chế quyền có thời hạn");
        DECISIONS.put(DECISION_DISMISS, "Bỏ qua báo cáo");
        DECISIONS.put(DECISION_RESOLVE, "Đánh dấu đã xử lý");
        DECISIONS.put(DECISION_HIDE, "Ẩn nội dung");
        DECISIONS.put(DECISION_DELETE, "Xóa nội dung");
        DECISIONS.put(DECISION_WARN, "Cảnh báo chủ sở hữu");
        DECISIONS.put(DECISION_RESTRICT, "Hạn chế quyền");
    }

    private long id;
    private long reportId;
    private String targetType;
    private long targetId;
    private String status;
    private long requestedById;
    private String requestedByName;
    private String category;
    private String severity;
    private Integer confidence;
    private String summary;
    private String explanation;
    private String suggestedAction;
    /** Dấu hiệu do Server đếm bằng dữ liệu thật (số báo cáo, tần suất đăng...), không phải do AI đoán. */
    private List<String> signals = new ArrayList<>();
    private String coverage;
    private String model;
    private String errorMessage;
    private long createdAt;
    private Long completedAt;
    private String decision;
    private String decidedByName;
    private Long decidedAt;

    public static List<String> categories() { return new ArrayList<>(CATEGORIES.keySet()); }
    public static List<String> severities() { return new ArrayList<>(SEVERITIES.keySet()); }
    public static List<String> actions() { return new ArrayList<>(ACTIONS.keySet()); }

    public static String categoryLabel(String value) { return label(CATEGORIES, value); }
    public static String severityLabel(String value) { return label(SEVERITIES, value); }
    public static String actionLabel(String value) { return label(ACTIONS, value); }
    public static String decisionLabel(String value) { return label(DECISIONS, value); }

    public static String statusLabel(String value) {
        if (PENDING.equals(value)) return "Đang phân tích";
        if (READY.equals(value)) return "Đã có đề xuất";
        if (FAILED.equals(value)) return "Thất bại";
        if (CANCELLED.equals(value)) return "Đã hủy";
        return value == null ? "" : value;
    }

    public static String coverageLabel(String value) {
        if (COVERAGE_FULL.equals(value)) return "AI đã đọc toàn bộ nội dung được báo cáo";
        if (COVERAGE_EXCERPT.equals(value)) return "AI chỉ đọc một phần nội dung (trích đoạn)";
        if (COVERAGE_METADATA.equals(value)) return "AI chỉ thấy thông tin mô tả, chưa đọc nội dung tệp";
        return "";
    }

    /**
     * Quyết định của người kiểm duyệt có trùng đề xuất không; null khi chưa có quyết định hoặc chưa có đề xuất.
     * "Đánh dấu đã xử lý" không kèm thao tác nào chỉ được coi là trùng khi AI cũng cho rằng có vi phạm nhưng không đề xuất
     * xử lý cụ thể (hiếm), nên được tính là không trùng với mọi đề xuất khác.
     */
    public Boolean agreed() {
        if (decision == null || !READY.equals(status) || suggestedAction == null) return null;
        return switch (suggestedAction) {
            case ACTION_NONE -> DECISION_DISMISS.equals(decision);
            case ACTION_WARN -> DECISION_WARN.equals(decision);
            case ACTION_HIDE -> DECISION_HIDE.equals(decision);
            case ACTION_DELETE -> DECISION_DELETE.equals(decision);
            case ACTION_RESTRICT -> DECISION_RESTRICT.equals(decision);
            default -> false;
        };
    }

    private static String label(Map<String, String> labels, String value) {
        if (value == null) return "";
        return labels.getOrDefault(value, value);
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getReportId() { return reportId; }
    public void setReportId(long reportId) { this.reportId = reportId; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public long getTargetId() { return targetId; }
    public void setTargetId(long targetId) { this.targetId = targetId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getRequestedById() { return requestedById; }
    public void setRequestedById(long requestedById) { this.requestedById = requestedById; }
    public String getRequestedByName() { return requestedByName; }
    public void setRequestedByName(String requestedByName) { this.requestedByName = requestedByName; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public Integer getConfidence() { return confidence; }
    public void setConfidence(Integer confidence) { this.confidence = confidence; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }
    public String getSuggestedAction() { return suggestedAction; }
    public void setSuggestedAction(String suggestedAction) { this.suggestedAction = suggestedAction; }
    public List<String> getSignals() { return signals == null ? new ArrayList<>() : signals; }
    public void setSignals(List<String> signals) { this.signals = signals == null ? new ArrayList<>() : new ArrayList<>(signals); }
    public String getCoverage() { return coverage; }
    public void setCoverage(String coverage) { this.coverage = coverage; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public Long getCompletedAt() { return completedAt; }
    public void setCompletedAt(Long completedAt) { this.completedAt = completedAt; }
    public String getDecision() { return decision; }
    public void setDecision(String decision) { this.decision = decision; }
    public String getDecidedByName() { return decidedByName; }
    public void setDecidedByName(String decidedByName) { this.decidedByName = decidedByName; }
    public Long getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Long decidedAt) { this.decidedAt = decidedAt; }
}
