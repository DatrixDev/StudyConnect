package com.studyconnect.common.dto;

import com.studyconnect.common.protocol.Permission;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Một hạn chế quyền có thời hạn của người dùng (protocol v3). expiresAt = 0 nghĩa là vô thời hạn. */
public class RestrictionDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String ACTIVE = "ACTIVE";
    public static final String LIFTED = "LIFTED";
    public static final String EXPIRED = "EXPIRED";

    /** Thời hạn gợi ý trên giao diện (phút → nhãn); 0 = vô thời hạn (cần quyền USER_LOCK). */
    public static final Map<Long, String> DURATIONS;

    static {
        Map<Long, String> durations = new LinkedHashMap<>();
        durations.put(60L, "1 giờ");
        durations.put(6 * 60L, "6 giờ");
        durations.put(24 * 60L, "1 ngày");
        durations.put(3 * 24 * 60L, "3 ngày");
        durations.put(7 * 24 * 60L, "7 ngày");
        durations.put(30 * 24 * 60L, "30 ngày");
        durations.put(0L, "Vô thời hạn");
        DURATIONS = java.util.Collections.unmodifiableMap(durations);
    }

    /** Chỉ quyền nhóm "Người dùng" mới hạn chế được (đăng bài, bình luận, nhắn tin, gọi, AI...). */
    public static List<Permission> restrictablePermissions() {
        return java.util.Arrays.stream(Permission.values())
                .filter(permission -> permission.getCategory() == Permission.Category.USER).toList();
    }

    public static String permissionLabel(String code) {
        try {
            return Permission.valueOf(code).getDescription();
        } catch (IllegalArgumentException | NullPointerException unknown) {
            return code == null ? "" : code;
        }
    }

    /** Câu báo hạn chế dùng chung cho Server (FORBIDDEN) và Client (banner). */
    public static String message(String permissionDescription, String reason, long expiresAt, long now) {
        StringBuilder message = new StringBuilder("Bạn đang bị hạn chế quyền “").append(permissionDescription)
                .append("”");
        if (expiresAt <= 0) {
            message.append(" vô thời hạn");
        } else {
            message.append(" đến ").append(new java.text.SimpleDateFormat("HH:mm dd/MM/yyyy")
                    .format(new java.util.Date(expiresAt))).append(" (còn ").append(remainingText(expiresAt - now))
                    .append(")");
        }
        message.append(".");
        if (reason != null && !reason.isBlank()) {
            message.append(" Lý do: ").append(reason.trim());
            if (!reason.trim().endsWith(".")) message.append(".");
        }
        return message.toString();
    }

    public String message(long now) {
        return message(permissionLabel(permission), reason, expiresAt, now);
    }

    /** "Đến 14:30 20/12/2026" hoặc "Vô thời hạn". */
    public String expiryText() {
        if (isIndefinite()) return "Vô thời hạn";
        return new java.text.SimpleDateFormat("HH:mm dd/MM/yyyy").format(new java.util.Date(expiresAt));
    }

    private long id;
    private long userId;
    private String userName;
    private String permission;
    private String reason;
    private long reportId;
    private String createdByName;
    private long startsAt;
    private long expiresAt;
    private String status;
    private String liftedByName;
    private long liftedAt;
    private String liftReason;

    public RestrictionDTO() {
    }

    public RestrictionDTO(long id, String permission, String reason, long startsAt, long expiresAt) {
        this.id = id;
        this.permission = permission;
        this.reason = reason;
        this.startsAt = startsAt;
        this.expiresAt = expiresAt;
        this.status = ACTIVE;
    }

    /** Còn hiệu lực tại thời điểm {@code now} (mili giây). */
    public boolean isActiveAt(long now) {
        return ACTIVE.equals(status) && (expiresAt <= 0 || expiresAt > now);
    }

    public boolean isIndefinite() { return expiresAt <= 0; }

    public static String statusLabel(String status) {
        if (status == null) return "";
        return switch (status) {
            case ACTIVE -> "Đang hiệu lực";
            case LIFTED -> "Đã gỡ";
            case EXPIRED -> "Đã hết hạn";
            default -> status;
        };
    }

    /** "2 ngày 3 giờ", "45 phút"... cho thông báo thời gian còn lại. */
    public static String remainingText(long millis) {
        if (millis <= 0) return "dưới 1 phút";
        long minutes = (millis + 59_999) / 60_000;
        long days = minutes / (24 * 60);
        long hours = (minutes % (24 * 60)) / 60;
        long mins = minutes % 60;
        StringBuilder text = new StringBuilder();
        if (days > 0) text.append(days).append(" ngày");
        if (hours > 0) text.append(text.length() > 0 ? " " : "").append(hours).append(" giờ");
        if (days == 0 && mins > 0) text.append(text.length() > 0 ? " " : "").append(mins).append(" phút");
        return text.length() == 0 ? "dưới 1 phút" : text.toString();
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getPermission() { return permission; }
    public void setPermission(String permission) { this.permission = permission; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public long getReportId() { return reportId; }
    public void setReportId(long reportId) { this.reportId = reportId; }
    public String getCreatedByName() { return createdByName; }
    public void setCreatedByName(String createdByName) { this.createdByName = createdByName; }
    public long getStartsAt() { return startsAt; }
    public void setStartsAt(long startsAt) { this.startsAt = startsAt; }
    public long getExpiresAt() { return expiresAt; }
    public void setExpiresAt(long expiresAt) { this.expiresAt = expiresAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getLiftedByName() { return liftedByName; }
    public void setLiftedByName(String liftedByName) { this.liftedByName = liftedByName; }
    public long getLiftedAt() { return liftedAt; }
    public void setLiftedAt(long liftedAt) { this.liftedAt = liftedAt; }
    public String getLiftReason() { return liftReason; }
    public void setLiftReason(String liftReason) { this.liftReason = liftReason; }
}
