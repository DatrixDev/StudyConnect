package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Một báo cáo vi phạm (protocol v3). Nội dung xem trước đã được Server cắt ngắn. */
public class ReportDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String TARGET_POST = "POST";
    public static final String TARGET_COMMENT = "COMMENT";
    public static final String TARGET_DOCUMENT = "DOCUMENT";
    public static final String TARGET_USER = "USER";

    public static final String PENDING = "PENDING";
    public static final String IN_REVIEW = "IN_REVIEW";
    public static final String RESOLVED = "RESOLVED";
    public static final String DISMISSED = "DISMISSED";

    private static final Map<String, String> REASONS = new LinkedHashMap<>();
    static {
        REASONS.put("SPAM", "Spam");
        REASONS.put("INAPPROPRIATE", "Nội dung không phù hợp");
        REASONS.put("HARASSMENT", "Quấy rối");
        REASONS.put("SCAM", "Lừa đảo");
        REASONS.put("COPYRIGHT", "Vi phạm bản quyền");
        REASONS.put("MALWARE", "Tài liệu độc hại");
        REASONS.put("MISINFORMATION", "Nội dung sai lệch");
        REASONS.put("OTHER", "Lý do khác");
    }

    private long id;
    private String targetType;
    private long targetId;
    private long targetOwnerId;
    private String targetOwnerName;
    private String targetTitle;
    private String targetPreview;
    private String targetStatus;
    private long reporterId;
    private String reporterName;
    private String reason;
    private String detail;
    private String status;
    private long assignedToId;
    private String assignedToName;
    private String resolutionNote;
    private String resolvedByName;
    private int openReportsOnTarget;
    private long createdAt;
    private long updatedAt;
    private long resolvedAt;

    public static List<String> reasons() { return List.copyOf(REASONS.keySet()); }

    public static String reasonLabel(String code) {
        return code == null ? "" : REASONS.getOrDefault(code, code);
    }

    public static String targetLabel(String type) {
        if (type == null) return "";
        return switch (type) {
            case TARGET_POST -> "Bài viết";
            case TARGET_COMMENT -> "Bình luận";
            case TARGET_DOCUMENT -> "Tài liệu";
            case TARGET_USER -> "Tài khoản";
            default -> type;
        };
    }

    public static String statusLabel(String status) {
        if (status == null) return "";
        return switch (status) {
            case PENDING -> "Chờ xử lý";
            case IN_REVIEW -> "Đang xem xét";
            case RESOLVED -> "Đã xử lý";
            case DISMISSED -> "Đã bỏ qua";
            default -> status;
        };
    }

    public static boolean isOpen(String status) {
        return PENDING.equals(status) || IN_REVIEW.equals(status);
    }

    public boolean isOpen() { return isOpen(status); }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public long getTargetId() { return targetId; }
    public void setTargetId(long targetId) { this.targetId = targetId; }
    public long getTargetOwnerId() { return targetOwnerId; }
    public void setTargetOwnerId(long targetOwnerId) { this.targetOwnerId = targetOwnerId; }
    public String getTargetOwnerName() { return targetOwnerName; }
    public void setTargetOwnerName(String targetOwnerName) { this.targetOwnerName = targetOwnerName; }
    public String getTargetTitle() { return targetTitle; }
    public void setTargetTitle(String targetTitle) { this.targetTitle = targetTitle; }
    public String getTargetPreview() { return targetPreview; }
    public void setTargetPreview(String targetPreview) { this.targetPreview = targetPreview; }
    public String getTargetStatus() { return targetStatus; }
    public void setTargetStatus(String targetStatus) { this.targetStatus = targetStatus; }
    public long getReporterId() { return reporterId; }
    public void setReporterId(long reporterId) { this.reporterId = reporterId; }
    public String getReporterName() { return reporterName; }
    public void setReporterName(String reporterName) { this.reporterName = reporterName; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getAssignedToId() { return assignedToId; }
    public void setAssignedToId(long assignedToId) { this.assignedToId = assignedToId; }
    public String getAssignedToName() { return assignedToName; }
    public void setAssignedToName(String assignedToName) { this.assignedToName = assignedToName; }
    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
    public String getResolvedByName() { return resolvedByName; }
    public void setResolvedByName(String resolvedByName) { this.resolvedByName = resolvedByName; }
    public int getOpenReportsOnTarget() { return openReportsOnTarget; }
    public void setOpenReportsOnTarget(int openReportsOnTarget) { this.openReportsOnTarget = openReportsOnTarget; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public long getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(long resolvedAt) { this.resolvedAt = resolvedAt; }
}
