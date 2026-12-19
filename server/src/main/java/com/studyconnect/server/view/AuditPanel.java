package com.studyconnect.server.view;

import com.studyconnect.server.model.dao.AuditLogDAO;
import com.studyconnect.server.model.dao.SecurityEventDAO;

import javax.swing.*;
import java.awt.*;

/** Trang "Nhật ký kiểm toán": thao tác quản trị (chỉ ghi thêm) và sự kiện bảo mật. */
public class AuditPanel extends JPanel {
    private final DataTablePanel<AuditLogDAO.Row> auditLogs = new DataTablePanel<>(
            new String[]{"Thời gian", "Người thực hiện", "Loại", "Hành động", "Đối tượng", "Kết quả", "Nguồn"},
            row -> new Object[]{ServerTheme.formatTime(row.createdAt()), actorText(row), actorTypeText(row.actorType()),
                    row.action(), targetText(row), resultText(row.result()), value(row.sourceIp())},
            row -> actorText(row) + " " + row.action() + " " + targetText(row) + " " + value(row.detail()),
            "Tìm người thực hiện, hành động, đối tượng...");
    private final DataTablePanel<SecurityEventDAO.Row> securityEvents = new DataTablePanel<>(
            new String[]{"Thời gian", "Sự kiện", "Mức độ", "Tài khoản", "User ID", "Nguồn", "Chi tiết"},
            row -> new Object[]{ServerTheme.formatTime(row.createdAt()), row.eventType(), severityText(row.severity()),
                    value(row.loginName()), row.userId() == null ? "--" : row.userId(), value(row.sourceIp()),
                    value(row.detail())},
            row -> row.eventType() + " " + value(row.loginName()) + " " + value(row.sourceIp()) + " "
                    + value(row.detail()),
            "Tìm sự kiện, tài khoản, địa chỉ...");
    private final JTabbedPane tabs = new JTabbedPane();

    public AuditPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        for (String result : new String[]{"SUCCESS", "DENIED", "FAILED"}) {
            auditLogs.addFilter("Mọi kết quả", resultText(result), row -> result.equals(row.result()));
        }
        for (String type : new String[]{"USER", "OPERATOR", "SYSTEM"}) {
            auditLogs.addFilter("Mọi người thực hiện", actorTypeText(type), row -> type.equals(row.actorType()));
        }
        auditLogs.setEmptyText("Chưa có bản ghi kiểm toán (hoặc chưa áp dụng migration V10).");
        auditLogs.setColumnWidths(150, 170, 110, 220, 150, 90, 110);
        for (String severity : new String[]{"CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"}) {
            securityEvents.addFilter("Mọi mức độ", severityText(severity), row -> severity.equals(row.severity()));
        }
        securityEvents.setEmptyText("Chưa có sự kiện bảo mật (hoặc chưa áp dụng migration V10).");
        securityEvents.setColumnWidths(150, 190, 90, 130, 70, 120, 400);

        tabs.addTab("Thao tác quản trị", auditLogs);
        tabs.addTab("Sự kiện bảo mật", securityEvents);
        add(tabs, BorderLayout.CENTER);
    }

    public DataTablePanel<AuditLogDAO.Row> auditLogs() { return auditLogs; }
    public DataTablePanel<SecurityEventDAO.Row> securityEvents() { return securityEvents; }

    public static String auditDetail(AuditLogDAO.Row row) {
        return "Mã bản ghi: " + row.id()
                + "\nThời gian: " + ServerTheme.formatTime(row.createdAt())
                + "\nNgười thực hiện: " + actorText(row) + " (" + actorTypeText(row.actorType()) + ")"
                + "\nHành động: " + row.action()
                + "\nĐối tượng: " + targetText(row)
                + "\nKết quả: " + resultText(row.result())
                + "\nNguồn: " + value(row.sourceIp())
                + "\n\nChi tiết:\n" + value(row.detail());
    }

    public static String securityDetail(SecurityEventDAO.Row row) {
        return "Mã sự kiện: " + row.id()
                + "\nThời gian: " + ServerTheme.formatTime(row.createdAt())
                + "\nSự kiện: " + row.eventType()
                + "\nMức độ: " + severityText(row.severity())
                + "\nTài khoản: " + value(row.loginName()) + (row.userId() == null ? "" : " (#" + row.userId() + ")")
                + "\nNguồn: " + value(row.sourceIp())
                + "\n\nChi tiết:\n" + value(row.detail());
    }

    private static String actorText(AuditLogDAO.Row row) {
        String name = value(row.actorName());
        return row.actorUserId() == null ? name : name + " #" + row.actorUserId();
    }

    private static String targetText(AuditLogDAO.Row row) {
        if (row.targetType() == null) return "--";
        return row.targetType() + (row.targetId() == null ? "" : " #" + row.targetId());
    }

    static String actorTypeText(String type) {
        if (type == null) return "--";
        return switch (type) {
            case "USER" -> "Tài khoản";
            case "OPERATOR" -> "Người vận hành";
            case "SYSTEM" -> "Hệ thống";
            default -> type;
        };
    }

    static String resultText(String result) {
        if (result == null) return "--";
        return switch (result) {
            case "SUCCESS" -> "Thành công";
            case "DENIED" -> "Bị từ chối";
            case "FAILED" -> "Thất bại";
            default -> result;
        };
    }

    static String severityText(String severity) {
        if (severity == null) return "--";
        return switch (severity) {
            case "CRITICAL" -> "Nghiêm trọng";
            case "HIGH" -> "Cao";
            case "MEDIUM" -> "Trung bình";
            case "LOW" -> "Thấp";
            case "INFO" -> "Thông tin";
            default -> severity;
        };
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "--" : text;
    }
}
