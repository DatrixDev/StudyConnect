package com.studyconnect.server.view;

import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;

import javax.swing.*;
import java.awt.*;
import java.util.Map;

/** Trang "Kiểm duyệt": hàng chờ báo cáo vi phạm, hạn chế quyền và lịch sử kiểm duyệt. */
public class ModerationPanel extends JPanel {
    private final DataTablePanel<ReportDTO> reports = new DataTablePanel<>(
            new String[]{"ID", "Loại", "Nội dung bị báo cáo", "Chủ sở hữu", "Người báo cáo", "Lý do", "Trạng thái",
                    "Người xử lý", "Cùng nội dung", "Gửi lúc"},
            report -> new Object[]{report.getId(), ReportDTO.targetLabel(report.getTargetType()), targetText(report),
                    value(report.getTargetOwnerName()), value(report.getReporterName()),
                    ReportDTO.reasonLabel(report.getReason()), ReportDTO.statusLabel(report.getStatus()),
                    value(report.getAssignedToName()), report.getOpenReportsOnTarget(),
                    ServerTheme.formatTime(report.getCreatedAt())},
            report -> targetText(report) + " " + value(report.getTargetOwnerName()) + " "
                    + value(report.getReporterName()) + " " + value(report.getDetail()),
            "Tìm nội dung, người báo cáo, chủ sở hữu...");
    private final DataTablePanel<RestrictionDTO> restrictions = new DataTablePanel<>(
            new String[]{"ID", "Người dùng", "Quyền bị hạn chế", "Lý do", "Bắt đầu", "Hết hạn", "Còn lại",
                    "Trạng thái", "Người tạo"},
            row -> new Object[]{row.getId(), value(row.getUserName()) + " (#" + row.getUserId() + ")",
                    RestrictionDTO.permissionLabel(row.getPermission()), value(row.getReason()),
                    ServerTheme.formatTime(row.getStartsAt()), row.expiryText(), remaining(row),
                    RestrictionDTO.statusLabel(row.getStatus()), value(row.getCreatedByName())},
            row -> value(row.getUserName()) + " " + RestrictionDTO.permissionLabel(row.getPermission()) + " "
                    + value(row.getReason()),
            "Tìm người dùng, quyền, lý do...");
    private final DataTablePanel<ModerationActionDTO> history = new DataTablePanel<>(
            new String[]{"Thời gian", "Người thực hiện", "Hành động", "Đối tượng", "Người dùng liên quan", "Lý do"},
            row -> new Object[]{ServerTheme.formatTime(row.getCreatedAt()), value(row.getActorName()),
                    ModerationActionDTO.actionLabel(row.getAction()), actionTarget(row),
                    row.getTargetUserId() <= 0 ? "--" : value(row.getTargetUserName()) + " (#" + row.getTargetUserId() + ")",
                    value(row.getReason())},
            row -> value(row.getActorName()) + " " + ModerationActionDTO.actionLabel(row.getAction()) + " "
                    + value(row.getTargetUserName()) + " " + value(row.getReason()),
            "Tìm người thực hiện, hành động, người dùng...");
    private final JLabel summary = new JLabel(" ");

    public ModerationPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        for (String status : new String[]{ReportDTO.PENDING, ReportDTO.IN_REVIEW, ReportDTO.RESOLVED,
                ReportDTO.DISMISSED}) {
            reports.addFilter("Mọi trạng thái", ReportDTO.statusLabel(status), report -> status.equals(report.getStatus()));
        }
        reports.addFilter("Mọi trạng thái", "Đang mở (chờ + đang xử lý)", ReportDTO::isOpen);
        for (String type : new String[]{ReportDTO.TARGET_POST, ReportDTO.TARGET_COMMENT, ReportDTO.TARGET_DOCUMENT,
                ReportDTO.TARGET_USER}) {
            reports.addFilter("Mọi loại", ReportDTO.targetLabel(type), report -> type.equals(report.getTargetType()));
        }
        for (String reason : ReportDTO.reasons()) {
            reports.addFilter("Mọi lý do", ReportDTO.reasonLabel(reason), report -> reason.equals(report.getReason()));
        }
        reports.setColumnWidths(60, 90, 300, 130, 130, 140, 110, 130, 90, 150);
        reports.setEmptyText("Không có báo cáo vi phạm (hoặc chưa áp dụng migration V11).");
        for (String status : new String[]{RestrictionDTO.ACTIVE, RestrictionDTO.LIFTED, RestrictionDTO.EXPIRED}) {
            restrictions.addFilter("Mọi trạng thái", RestrictionDTO.statusLabel(status),
                    row -> status.equals(row.getStatus()));
        }
        restrictions.setColumnWidths(60, 170, 190, 260, 150, 150, 110, 110, 130);
        restrictions.setEmptyText("Chưa có hạn chế quyền nào (hoặc chưa áp dụng migration V11).");
        for (String action : new String[]{"REPORT_RESOLVE", "REPORT_DISMISS", "CONTENT_HIDE", "CONTENT_DELETE",
                "CONTENT_RESTORE", "USER_WARN", "USER_RESTRICT", "RESTRICTION_LIFT", "RESTRICTION_EXPIRE"}) {
            history.addFilter("Mọi hành động", ModerationActionDTO.actionLabel(action),
                    row -> action.equals(row.getAction()));
        }
        history.setColumnWidths(150, 150, 180, 220, 190, 360);
        history.setEmptyText("Chưa có thao tác kiểm duyệt nào (hoặc chưa áp dụng migration V11).");

        summary.setFont(ServerTheme.font(Font.PLAIN, 13));
        summary.setForeground(ServerTheme.MUTED);
        summary.setBorder(BorderFactory.createEmptyBorder(0, 4, 8, 4));
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Báo cáo vi phạm", reports);
        tabs.addTab("Hạn chế quyền", restrictions);
        tabs.addTab("Lịch sử kiểm duyệt", history);
        add(summary, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    public DataTablePanel<ReportDTO> reports() { return reports; }
    public DataTablePanel<RestrictionDTO> restrictions() { return restrictions; }
    public DataTablePanel<ModerationActionDTO> history() { return history; }

    public void setSummary(long openReports, long restrictedUsers) {
        summary.setText("Báo cáo đang mở: " + openReports + "   •   Người dùng đang bị hạn chế: " + restrictedUsers);
    }

    public void setSummaryText(String text) {
        summary.setText(text == null || text.isBlank() ? " " : text);
    }

    public static String targetText(ReportDTO report) {
        String title = report.getTargetTitle() == null || report.getTargetTitle().isBlank()
                ? "(không còn tồn tại)" : report.getTargetTitle();
        return "#" + report.getTargetId() + " " + title;
    }

    public static String reportDetail(ReportDTO report) {
        return "Báo cáo #" + report.getId() + " — " + ReportDTO.statusLabel(report.getStatus())
                + "\nĐối tượng: " + ReportDTO.targetLabel(report.getTargetType()) + " " + targetText(report)
                + (report.getTargetStatus() == null ? "" : " (trạng thái: " + report.getTargetStatus() + ")")
                + "\nChủ sở hữu: " + value(report.getTargetOwnerName())
                + (report.getTargetOwnerId() > 0 ? " (#" + report.getTargetOwnerId() + ")" : "")
                + "\nNgười báo cáo: " + value(report.getReporterName()) + " (#" + report.getReporterId() + ")"
                + "\nLý do: " + ReportDTO.reasonLabel(report.getReason())
                + "\nBáo cáo đang mở trên cùng nội dung: " + report.getOpenReportsOnTarget()
                + "\nNgười xử lý: " + value(report.getAssignedToName())
                + "\nGửi lúc: " + ServerTheme.formatTime(report.getCreatedAt())
                + "\nĐóng lúc: " + ServerTheme.formatTime(report.getResolvedAt())
                + (report.getResolvedByName() == null ? "" : " bởi " + report.getResolvedByName())
                + "\nGhi chú xử lý: " + value(report.getResolutionNote())
                + "\n\nMô tả của người báo cáo:\n" + (report.getDetail() == null || report.getDetail().isBlank()
                ? "(không có)" : report.getDetail())
                + "\n\nTrích nội dung:\n" + (report.getTargetPreview() == null || report.getTargetPreview().isBlank()
                ? "(không có)" : report.getTargetPreview());
    }

    public static String restrictionDetail(RestrictionDTO row) {
        return "Hạn chế #" + row.getId() + " — " + RestrictionDTO.statusLabel(row.getStatus())
                + "\nNgười dùng: " + value(row.getUserName()) + " (#" + row.getUserId() + ")"
                + "\nQuyền: " + RestrictionDTO.permissionLabel(row.getPermission()) + " (" + row.getPermission() + ")"
                + "\nBắt đầu: " + ServerTheme.formatTime(row.getStartsAt())
                + "\nHết hạn: " + row.expiryText() + "  •  Còn lại: " + remaining(row)
                + "\nNgười tạo: " + value(row.getCreatedByName())
                + (row.getReportId() > 0 ? "\nTừ báo cáo: #" + row.getReportId() : "")
                + "\nLý do: " + value(row.getReason())
                + (RestrictionDTO.LIFTED.equals(row.getStatus()) ? "\n\nĐã gỡ bởi " + value(row.getLiftedByName())
                + " lúc " + ServerTheme.formatTime(row.getLiftedAt()) + "\nLý do gỡ: " + value(row.getLiftReason()) : "");
    }

    public static String actionDetail(ModerationActionDTO row) {
        return "Thời gian: " + ServerTheme.formatTime(row.getCreatedAt())
                + "\nNgười thực hiện: " + value(row.getActorName())
                + "\nHành động: " + ModerationActionDTO.actionLabel(row.getAction()) + " (" + row.getAction() + ")"
                + "\nĐối tượng: " + actionTarget(row)
                + (row.getTargetUserId() > 0 ? "\nNgười dùng liên quan: " + value(row.getTargetUserName())
                + " (#" + row.getTargetUserId() + ")" : "")
                + (row.getReportId() > 0 ? "\nBáo cáo: #" + row.getReportId() : "")
                + "\nLý do: " + value(row.getReason())
                + "\n\nChi tiết:\n" + value(row.getDetail());
    }

    /** Biểu mẫu hạn chế quyền: trả về [quyền, số phút, lý do] hoặc null nếu hủy. */
    public static Object[] askRestriction(Component parent, String userLabel, boolean canRestrictIndefinitely) {
        return askRestriction(parent, userLabel, canRestrictIndefinitely, null);
    }

    /** Như trên, chọn sẵn một quyền (ví dụ DOCUMENT_UPLOAD từ trang Quản lý tệp). */
    public static Object[] askRestriction(Component parent, String userLabel, boolean canRestrictIndefinitely,
                                          Permission preselected) {
        JComboBox<Permission> permission = new JComboBox<>(RestrictionDTO.restrictablePermissions()
                .toArray(Permission[]::new));
        if (preselected != null) permission.setSelectedItem(preselected);
        permission.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                Object text = value instanceof Permission p ? p.getDescription() : value;
                return super.getListCellRendererComponent(list, text, index, selected, focus);
            }
        });
        JComboBox<String> duration = new JComboBox<>();
        Map<Long, String> presets = RestrictionDTO.DURATIONS;
        presets.forEach((minutes, label) -> {
            if (minutes > 0 || canRestrictIndefinitely) duration.addItem(label);
        });
        duration.setSelectedItem("1 ngày");
        JTextArea reason = new JTextArea(4, 32);
        reason.setLineWrap(true);
        reason.setWrapStyleWord(true);
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(4, 0, 4, 8);
        form.add(new JLabel("Người dùng:"), c);
        c.gridx = 1;
        form.add(new JLabel(userLabel), c);
        c.gridx = 0;
        c.gridy++;
        form.add(new JLabel("Quyền bị hạn chế:"), c);
        c.gridx = 1;
        form.add(permission, c);
        c.gridx = 0;
        c.gridy++;
        form.add(new JLabel("Thời hạn:"), c);
        c.gridx = 1;
        form.add(duration, c);
        c.gridx = 0;
        c.gridy++;
        c.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("Lý do (bắt buộc):"), c);
        c.gridx = 1;
        form.add(new JScrollPane(reason), c);
        if (!canRestrictIndefinitely) {
            c.gridx = 1;
            c.gridy++;
            JLabel hint = new JLabel("Hạn chế vô thời hạn cần quyền USER_LOCK.");
            hint.setForeground(ServerTheme.MUTED);
            form.add(hint, c);
        }
        while (true) {
            int choice = JOptionPane.showConfirmDialog(parent, form, "Hạn chế quyền", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return null;
            if (reason.getText().isBlank()) {
                JOptionPane.showMessageDialog(parent, "Cần nhập lý do hạn chế.", "Hạn chế quyền",
                        JOptionPane.WARNING_MESSAGE);
                continue;
            }
            long minutes = presets.entrySet().stream().filter(entry -> entry.getValue().equals(duration.getSelectedItem()))
                    .map(Map.Entry::getKey).findFirst().orElse(24 * 60L);
            return new Object[]{((Permission) permission.getSelectedItem()).name(), minutes, reason.getText().trim()};
        }
    }

    private static String remaining(RestrictionDTO row) {
        if (!RestrictionDTO.ACTIVE.equals(row.getStatus())) return "--";
        if (row.isIndefinite()) return "Vô thời hạn";
        return RestrictionDTO.remainingText(row.getExpiresAt() - System.currentTimeMillis());
    }

    private static String actionTarget(ModerationActionDTO row) {
        if (row.getTargetType() == null) return "--";
        return ReportDTO.targetLabel(row.getTargetType()) + " #" + row.getTargetId();
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "--" : text;
    }
}
