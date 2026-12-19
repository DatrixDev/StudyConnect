package com.studyconnect.server.view;

import com.studyconnect.server.model.dao.AuditLogDAO;
import com.studyconnect.server.model.dao.InsightStore;
import com.studyconnect.server.model.dao.SecurityEventDAO;
import com.studyconnect.server.service.insight.SecuritySignals;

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
    private final DataTablePanel<SecuritySignals.Finding> findings = new DataTablePanel<>(
            new String[]{"Mức độ", "Phát hiện", "Chi tiết", "Số lần", "Đối tượng", "Lần đầu", "Lần cuối"},
            row -> new Object[]{severityText(row.severity()), row.title(), row.detail(), row.count(),
                    String.join(", ", row.subjects()), ServerTheme.formatTime(row.firstAt()),
                    ServerTheme.formatTime(row.lastAt())},
            row -> row.title() + " " + row.detail() + " " + String.join(" ", row.subjects()),
            "Tìm IP, tài khoản, phát hiện...");
    private final DataTablePanel<InsightStore.SecurityReport> securityReports = new DataTablePanel<>(
            new String[]{"ID", "Tạo lúc", "Khoảng", "Phát hiện", "Rủi ro (theo luật)", "Trạng thái", "Người yêu cầu",
                    "Model"},
            row -> new Object[]{row.id(), ServerTheme.formatTime(row.createdAt()), row.windowHours() + " giờ",
                    row.findingCount(), row.riskLevel() == null ? "Không có" : severityText(row.riskLevel()),
                    reportStatusText(row.status()), value(row.requestedByName()), value(row.model())},
            row -> row.id() + " " + value(row.requestedByName()) + " " + value(row.content()),
            "Tìm trong báo cáo...");
    private final JComboBox<String> window = new JComboBox<>(new String[]{"1 giờ", "6 giờ", "24 giờ", "3 ngày", "7 ngày"});
    private static final int[] WINDOW_HOURS = {1, 6, 24, 72, 168};
    private final JLabel analysisSummary = new JLabel(" ");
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

        window.setSelectedIndex(2);
        window.setToolTipText("Khoảng thời gian phân tích");
        findings.addToolbarComponent(new JLabel("Khoảng:"));
        findings.addToolbarComponent(window);
        for (String severity : new String[]{"CRITICAL", "HIGH", "MEDIUM", "LOW"}) {
            findings.addFilter("Mọi mức độ", severityText(severity), row -> severity.equals(row.severity()));
        }
        findings.setColumnWidths(100, 260, 480, 70, 220, 150, 150);
        findings.setEmptyText("Không có dấu hiệu nào vượt ngưỡng trong khoảng thời gian này.");
        securityReports.setColumnWidths(60, 150, 80, 80, 130, 120, 140, 200);
        securityReports.setEmptyText("Chưa có báo cáo phân tích bảo mật nào (hoặc chưa áp dụng migration V15).");
        analysisSummary.setFont(ServerTheme.font(Font.PLAIN, 13));
        analysisSummary.setForeground(ServerTheme.MUTED);
        analysisSummary.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JPanel analysis = new JPanel(new BorderLayout());
        analysis.setBackground(ServerTheme.BACKGROUND);
        analysis.add(analysisSummary, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, findings, securityReports);
        split.setResizeWeight(0.6);
        split.setBorder(null);
        analysis.add(split, BorderLayout.CENTER);

        tabs.addTab("Thao tác quản trị", auditLogs);
        tabs.addTab("Sự kiện bảo mật", securityEvents);
        tabs.addTab("Phân tích bảo mật", analysis);
        add(tabs, BorderLayout.CENTER);
    }

    public DataTablePanel<AuditLogDAO.Row> auditLogs() { return auditLogs; }
    public DataTablePanel<SecurityEventDAO.Row> securityEvents() { return securityEvents; }
    public DataTablePanel<SecuritySignals.Finding> findings() { return findings; }
    public DataTablePanel<InsightStore.SecurityReport> securityReports() { return securityReports; }
    public JComboBox<String> windowSelector() { return window; }

    public int windowHours() {
        int index = window.getSelectedIndex();
        return WINDOW_HOURS[index < 0 ? 2 : index];
    }

    public void setAnalysisSummary(String text) {
        analysisSummary.setText(text == null || text.isBlank() ? " " : text);
    }

    public String analysisSummaryText() {
        return analysisSummary.getText();
    }

    public static String analysisSummary(SecuritySignals.Analysis analysis, String aiUnavailable) {
        return analysis.windowHours() + " giờ gần nhất: " + analysis.totalEvents() + " sự kiện bảo mật, "
                + analysis.findings().size() + " phát hiện"
                + (analysis.riskLevel() == null ? "" : ", mức rủi ro theo luật: " + severityText(analysis.riskLevel()))
                + ". " + (aiUnavailable == null ? "Có thể tạo báo cáo bằng Nexora." : aiUnavailable);
    }

    public static String findingDetail(SecuritySignals.Finding row) {
        return row.title() + " — " + severityText(row.severity())
                + "\nMã luật: " + row.code()
                + "\nSố lần: " + row.count()
                + "\nĐối tượng: " + (row.subjects().isEmpty() ? "--" : String.join(", ", row.subjects()))
                + "\nLần đầu: " + ServerTheme.formatTime(row.firstAt())
                + "\nLần cuối: " + ServerTheme.formatTime(row.lastAt())
                + "\n\n" + row.detail()
                + "\n\nPhát hiện do Server tính bằng luật cố định trên security_events. Server không tự chặn IP hay khóa "
                + "tài khoản theo phát hiện này.";
    }

    static String reportStatusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "PENDING" -> "Đang phân tích";
            case "READY" -> "Hoàn tất";
            case "FAILED" -> "Thất bại";
            case "CANCELLED" -> "Đã hủy";
            default -> status;
        };
    }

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
