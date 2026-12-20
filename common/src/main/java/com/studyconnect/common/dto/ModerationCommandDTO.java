package com.studyconnect.common.dto;

import java.io.Serializable;

/**
 * Lệnh của các action báo cáo/kiểm duyệt (protocol v3). Mỗi action chỉ đọc các trường liên quan:
 * <ul>
 *   <li>CONTENT_REPORT: targetType, targetId, reason, detail</li>
 *   <li>MODERATION_REPORTS: status (trống = đang mở, ALL = tất cả), targetType, query, page, pageSize</li>
 *   <li>MODERATION_REPORT_UPDATE: reportId, operation (CLAIM, RELEASE, RESOLVE, DISMISS, REOPEN), note,
 *       contentStatus (tùy chọn khi RESOLVE: HIDDEN hoặc DELETED)</li>
 *   <li>MODERATION_SET_CONTENT_STATUS: targetType, targetId, contentStatus (HIDDEN, VISIBLE, DELETED), note, reportId</li>
 *   <li>MODERATION_WARN_USER: userId, note, reportId</li>
 *   <li>MODERATION_RESTRICT_USER: userId, permission, durationMinutes (0 = vô thời hạn), note, reportId</li>
 *   <li>MODERATION_LIFT_RESTRICTION: restrictionId, note</li>
 *   <li>MODERATION_RESTRICTIONS: userId (0 = tất cả), status (trống = đang hiệu lực, ALL), page, pageSize</li>
 *   <li>MODERATION_HISTORY: userId (0 = tất cả), targetType, targetId, page, pageSize</li>
 * </ul>
 */
public class ModerationCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String CLAIM = "CLAIM";
    public static final String RELEASE = "RELEASE";
    public static final String RESOLVE = "RESOLVE";
    public static final String DISMISS = "DISMISS";
    public static final String REOPEN = "REOPEN";
    public static final String STATUS_ALL = "ALL";
    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 200;

    private String targetType;
    private long targetId;
    private long reportId;
    private long userId;
    private long restrictionId;
    private String reason;
    private String detail;
    private String note;
    private String operation;
    private String contentStatus;
    private String status;
    private String permission;
    private long durationMinutes;
    private String query;
    private int page;
    private int pageSize;

    public static ModerationCommandDTO report(String targetType, long targetId, String reason, String detail) {
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.targetType = targetType;
        command.targetId = targetId;
        command.reason = reason;
        command.detail = detail;
        return command;
    }

    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public long getTargetId() { return targetId; }
    public void setTargetId(long targetId) { this.targetId = targetId; }
    public long getReportId() { return reportId; }
    public void setReportId(long reportId) { this.reportId = reportId; }
    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public long getRestrictionId() { return restrictionId; }
    public void setRestrictionId(long restrictionId) { this.restrictionId = restrictionId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getOperation() { return operation; }
    public void setOperation(String operation) { this.operation = operation; }
    public String getContentStatus() { return contentStatus; }
    public void setContentStatus(String contentStatus) { this.contentStatus = contentStatus; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPermission() { return permission; }
    public void setPermission(String permission) { this.permission = permission; }
    public long getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(long durationMinutes) { this.durationMinutes = durationMinutes; }
    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public int getPage() { return page; }
    public void setPage(int page) { this.page = page; }
    public int getPageSize() { return pageSize; }
    public void setPageSize(int pageSize) { this.pageSize = pageSize; }

    /** Kích thước trang hợp lệ (1..MAX_PAGE_SIZE, mặc định DEFAULT_PAGE_SIZE). */
    public int effectivePageSize() {
        return pageSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
    }

    public int effectivePage() {
        return Math.max(0, page);
    }
}
