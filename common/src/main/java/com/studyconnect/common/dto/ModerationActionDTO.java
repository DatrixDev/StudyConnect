package com.studyconnect.common.dto;

import java.io.Serializable;

/** Một dòng lịch sử kiểm duyệt (protocol v3). */
public class ModerationActionDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private String actorName;
    private String action;
    private String targetType;
    private long targetId;
    private long targetUserId;
    private String targetUserName;
    private long reportId;
    private String reason;
    private String detail;
    private long createdAt;

    public static String actionLabel(String action) {
        if (action == null) return "";
        return switch (action) {
            case "REPORT_CLAIM" -> "Nhận xử lý báo cáo";
            case "REPORT_RELEASE" -> "Trả báo cáo về hàng chờ";
            case "REPORT_RESOLVE" -> "Đánh dấu đã xử lý";
            case "REPORT_DISMISS" -> "Bỏ qua báo cáo";
            case "REPORT_REOPEN" -> "Mở lại báo cáo";
            case "CONTENT_HIDE" -> "Ẩn nội dung";
            case "CONTENT_RESTORE" -> "Khôi phục nội dung";
            case "CONTENT_DELETE" -> "Xóa nội dung";
            case "USER_WARN" -> "Cảnh báo người dùng";
            case "USER_RESTRICT" -> "Hạn chế quyền";
            case "RESTRICTION_LIFT" -> "Gỡ hạn chế";
            case "RESTRICTION_EXPIRE" -> "Hạn chế hết hạn";
            default -> action;
        };
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getActorName() { return actorName; }
    public void setActorName(String actorName) { this.actorName = actorName; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public long getTargetId() { return targetId; }
    public void setTargetId(long targetId) { this.targetId = targetId; }
    public long getTargetUserId() { return targetUserId; }
    public void setTargetUserId(long targetUserId) { this.targetUserId = targetUserId; }
    public String getTargetUserName() { return targetUserName; }
    public void setTargetUserName(String targetUserName) { this.targetUserName = targetUserName; }
    public long getReportId() { return reportId; }
    public void setReportId(long reportId) { this.reportId = reportId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
