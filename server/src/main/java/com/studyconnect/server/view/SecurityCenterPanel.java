package com.studyconnect.server.view;

import com.studyconnect.server.model.dao.InsightStore;
import com.studyconnect.server.model.dao.SecurityEventDAO;
import com.studyconnect.server.service.insight.SecuritySignals;

import javax.swing.*;
import java.awt.*;
import java.util.Map;

/**
 * Trung tâm bảo mật (spec §33): tổng quan theo khoảng thời gian, sự kiện bảo mật tìm phía Server,
 * IP/tài khoản đang bị chặn, phân tích theo luật và báo cáo Nexora. Chỉ hiển thị số liệu đo được;
 * không hiện mật khẩu, token hay nội dung riêng tư.
 */
public class SecurityCenterPanel extends JPanel {
    /** Cảnh báo tổng hợp ở tab Tổng quan. */
    public record Alert(String severity, String title, String detail) {
    }

    /** Một mục đang bị hạn chế: từ bộ chống dò mật khẩu hoặc từ giới hạn kết nối. */
    public record Restriction(String source, String kind, String subject, String state, String detail, String key) {
        public boolean removable() {
            return key != null;
        }
    }

    private static final String[] WINDOW_LABELS = {"1 giờ", "6 giờ", "24 giờ", "3 ngày", "7 ngày", "30 ngày"};
    private static final int[] WINDOW_HOURS = {1, 6, 24, 72, 168, 720};

    private final InfoCardPanel metrics = new InfoCardPanel("Số liệu trong khoảng thời gian");
    private final InfoCardPanel protection = new InfoCardPanel("Trạng thái bảo vệ");
    private final DataTablePanel<Alert> alerts = new DataTablePanel<>(
            new String[]{"Mức độ", "Cảnh báo", "Chi tiết"},
            row -> new Object[]{AuditPanel.severityText(row.severity()), row.title(), row.detail()},
            row -> row.title() + " " + row.detail(),
            "Tìm cảnh báo...");
    private final JComboBox<String> overviewWindow = new JComboBox<>(WINDOW_LABELS);

    private final DataTablePanel<SecurityEventDAO.Row> events = new DataTablePanel<>(
            new String[]{"Thời gian", "Sự kiện", "Mức độ", "Tài khoản", "User ID", "Nguồn", "Chi tiết"},
            row -> new Object[]{ServerTheme.formatTime(row.createdAt()), row.eventType(),
                    AuditPanel.severityText(row.severity()), value(row.loginName()),
                    row.userId() == null ? "--" : row.userId(), value(row.sourceIp()), value(row.detail())},
            row -> row.eventType() + " " + value(row.loginName()) + " " + value(row.sourceIp()) + " "
                    + value(row.detail()),
            "Lọc trong kết quả...");
    private final JTextField eventQuery = new JTextField(18);
    private final JComboBox<String> eventWindow = new JComboBox<>(
            new String[]{"1 giờ", "6 giờ", "24 giờ", "3 ngày", "7 ngày", "30 ngày", "Mọi lúc"});
    private final JComboBox<String> eventSeverity = new JComboBox<>(
            new String[]{"Mọi mức độ", "Nghiêm trọng", "Cao", "Trung bình", "Thấp", "Thông tin"});
    private static final String[] SEVERITY_CODES = {null, "CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"};

    private final DataTablePanel<Restriction> restrictions = new DataTablePanel<>(
            new String[]{"Nguồn", "Loại", "Đối tượng", "Trạng thái", "Chi tiết"},
            row -> new Object[]{row.source(), row.kind(), row.subject(), row.state(), row.detail()},
            row -> row.source() + " " + row.kind() + " " + row.subject() + " " + row.detail(),
            "Tìm IP, tài khoản...");

    private final DataTablePanel<SecuritySignals.Finding> findings = new DataTablePanel<>(
            new String[]{"Mức độ", "Phát hiện", "Chi tiết", "Số lần", "Đối tượng", "Lần đầu", "Lần cuối"},
            row -> new Object[]{AuditPanel.severityText(row.severity()), row.title(), row.detail(), row.count(),
                    String.join(", ", row.subjects()), ServerTheme.formatTime(row.firstAt()),
                    ServerTheme.formatTime(row.lastAt())},
            row -> row.title() + " " + row.detail() + " " + String.join(" ", row.subjects()),
            "Tìm IP, tài khoản, phát hiện...");
    private final DataTablePanel<InsightStore.SecurityReport> securityReports = new DataTablePanel<>(
            new String[]{"ID", "Tạo lúc", "Khoảng", "Phát hiện", "Rủi ro (theo luật)", "Trạng thái", "Người yêu cầu",
                    "Model"},
            row -> new Object[]{row.id(), ServerTheme.formatTime(row.createdAt()), row.windowHours() + " giờ",
                    row.findingCount(), row.riskLevel() == null ? "Không có" : AuditPanel.severityText(row.riskLevel()),
                    AuditPanel.reportStatusText(row.status()), value(row.requestedByName()), value(row.model())},
            row -> row.id() + " " + value(row.requestedByName()) + " " + value(row.content()),
            "Tìm trong báo cáo...");
    private final JComboBox<String> analysisWindow = new JComboBox<>(
            new String[]{"1 giờ", "6 giờ", "24 giờ", "3 ngày", "7 ngày"});
    private final JLabel analysisSummary = new JLabel(" ");
    private final JTabbedPane tabs = new JTabbedPane();

    public SecurityCenterPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);

        overviewWindow.setSelectedIndex(2);
        overviewWindow.setToolTipText("Khoảng thời gian tính số liệu");
        alerts.addToolbarComponent(new JLabel("Khoảng:"));
        alerts.addToolbarComponent(overviewWindow);
        alerts.setColumnWidths(110, 300, 640);
        alerts.setEmptyText("Không có cảnh báo trong khoảng thời gian này.");
        metrics.setNote("Đếm từ security_events và audit_logs của database; IP đang bị chặn lấy trực tiếp từ Server đang chạy.");
        protection.setNote("TLS, giới hạn kết nối và chế độ bảo trì là trạng thái của lần chạy Server hiện tại.");
        JPanel cards = new JPanel(new GridLayout(1, 2, 12, 0));
        cards.setOpaque(false);
        cards.add(metrics);
        cards.add(protection);
        JPanel overview = new JPanel(new BorderLayout(0, 12));
        overview.setBackground(ServerTheme.BACKGROUND);
        overview.add(cards, BorderLayout.NORTH);
        overview.add(alerts, BorderLayout.CENTER);

        eventWindow.setSelectedIndex(2);
        eventQuery.setToolTipText("Tìm phía Server theo loại sự kiện, tài khoản, IP, chi tiết");
        events.addToolbarComponent(new JLabel("Tìm:"));
        events.addToolbarComponent(eventQuery);
        events.addToolbarComponent(eventWindow);
        events.addToolbarComponent(eventSeverity);
        events.setColumnWidths(150, 190, 90, 130, 70, 120, 400);
        events.setEmptyText("Không có sự kiện bảo mật khớp điều kiện (hoặc chưa áp dụng migration V10).");

        for (String source : new String[]{"Đăng nhập", "TCP Server", "File Server"}) {
            restrictions.addFilter("Mọi nguồn", source, row -> source.equals(row.source()));
        }
        restrictions.setColumnWidths(110, 150, 240, 200, 380);
        restrictions.setEmptyText("Không có IP hay tài khoản nào đang bị hạn chế.");

        analysisWindow.setSelectedIndex(2);
        analysisWindow.setToolTipText("Khoảng thời gian phân tích");
        findings.addToolbarComponent(new JLabel("Khoảng:"));
        findings.addToolbarComponent(analysisWindow);
        for (String severity : new String[]{"CRITICAL", "HIGH", "MEDIUM", "LOW"}) {
            findings.addFilter("Mọi mức độ", AuditPanel.severityText(severity), row -> severity.equals(row.severity()));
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

        tabs.addTab("Tổng quan", overview);
        tabs.addTab("Sự kiện bảo mật", events);
        tabs.addTab("IP & tài khoản bị chặn", restrictions);
        tabs.addTab("Phân tích bảo mật", analysis);
        add(tabs, BorderLayout.CENTER);
    }

    public InfoCardPanel metrics() { return metrics; }
    public InfoCardPanel protection() { return protection; }
    public DataTablePanel<Alert> alerts() { return alerts; }
    public JComboBox<String> overviewWindowSelector() { return overviewWindow; }
    public DataTablePanel<SecurityEventDAO.Row> events() { return events; }
    public JTextField eventQuery() { return eventQuery; }
    public JComboBox<String> eventWindowSelector() { return eventWindow; }
    public JComboBox<String> eventSeveritySelector() { return eventSeverity; }
    public DataTablePanel<Restriction> restrictions() { return restrictions; }
    public DataTablePanel<SecuritySignals.Finding> findings() { return findings; }
    public DataTablePanel<InsightStore.SecurityReport> securityReports() { return securityReports; }
    public JComboBox<String> windowSelector() { return analysisWindow; }

    public int overviewHours() {
        int index = overviewWindow.getSelectedIndex();
        return WINDOW_HOURS[index < 0 ? 2 : index];
    }

    /** Khoảng tìm sự kiện, 0 = mọi lúc. */
    public int eventHours() {
        int index = eventWindow.getSelectedIndex();
        return index < 0 ? 24 : index >= WINDOW_HOURS.length ? 0 : WINDOW_HOURS[index];
    }

    public String eventSeverity() {
        int index = eventSeverity.getSelectedIndex();
        return index < 0 ? null : SEVERITY_CODES[index];
    }

    public int windowHours() {
        int index = analysisWindow.getSelectedIndex();
        return WINDOW_HOURS[index < 0 ? 2 : index];
    }

    public void setAnalysisSummary(String text) {
        analysisSummary.setText(text == null || text.isBlank() ? " " : text);
    }

    public String analysisSummaryText() {
        return analysisSummary.getText();
    }

    public void setOverview(Map<String, String> metricValues, Map<String, String> protectionValues) {
        metrics.setValues(metricValues);
        protection.setValues(protectionValues);
    }

    public static String alertDetail(Alert alert) {
        return alert.title() + " — " + AuditPanel.severityText(alert.severity()) + "\n\n" + alert.detail();
    }

    public static String restrictionDetail(Restriction row) {
        return row.source() + " • " + row.kind()
                + "\nĐối tượng: " + row.subject()
                + "\nTrạng thái: " + row.state()
                + "\n\n" + row.detail()
                + (row.removable() ? "\n\nNgười có quyền SECURITY_MANAGE có thể gỡ chặn khi đã xác nhận là người dùng thật."
                : "\n\nGiới hạn kết nối tự hết sau một phút hoặc khi IP đóng bớt kết nối; không cần gỡ tay.");
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "--" : text;
    }
}
