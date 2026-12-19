package com.studyconnect.client.view.moderation;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * Moderator Center trong Client: hàng chờ báo cáo vi phạm, hạn chế quyền và lịch sử kiểm duyệt.
 * Chỉ hiện với người có quyền REPORT_VIEW hoặc CONTENT_MODERATE; Server kiểm tra lại mọi thao tác.
 */
public class ModeratorCenterPanel extends JPanel {
    public interface Actions {
        void loadReports(ModerationCommandDTO filter);
        void loadRestrictions(ModerationCommandDTO filter);
        void loadHistory(ModerationCommandDTO filter);
        void updateReport(ReportDTO report, String operation, String contentStatus);
        void warnOwner(ReportDTO report);
        void restrictOwner(ReportDTO report);
        void liftRestriction(RestrictionDTO restriction);

        /** Giai đoạn 6: tải đề xuất của Nexora cho báo cáo (khi Server bật AI_MODERATION). */
        default void loadAiReviews(ReportDTO report) {
        }

        /** Giai đoạn 6: yêu cầu Nexora phân tích báo cáo; kết quả về qua sự kiện MODERATION_AI_UPDATED. */
        default void analyzeReport(ReportDTO report) {
        }
    }

    private static final String[] STATUS_CODES = {null, ReportDTO.PENDING, ReportDTO.IN_REVIEW, ReportDTO.RESOLVED,
            ReportDTO.DISMISSED, ModerationCommandDTO.STATUS_ALL};
    private static final String[] STATUS_LABELS = {"Đang mở", ReportDTO.statusLabel(ReportDTO.PENDING),
            ReportDTO.statusLabel(ReportDTO.IN_REVIEW), ReportDTO.statusLabel(ReportDTO.RESOLVED),
            ReportDTO.statusLabel(ReportDTO.DISMISSED), "Tất cả"};
    private static final String[] TYPE_CODES = {null, ReportDTO.TARGET_POST, ReportDTO.TARGET_COMMENT,
            ReportDTO.TARGET_DOCUMENT, ReportDTO.TARGET_USER};
    private static final int PAGE_SIZE = 30;

    private Actions actions;
    private final JLabel summary = new JLabel(" ");
    private final JTabbedPane tabs = new JTabbedPane();

    private final JComboBox<String> statusBox = new JComboBox<>(STATUS_LABELS);
    private final JComboBox<String> typeBox = new JComboBox<>();
    private final JTextField searchField = new JTextField();
    private final Timer searchTimer;
    private final PagedList<ReportDTO> reports;
    private final JTextArea reportDetail = detailArea();
    private final JButton claimButton = MainTheme.textButton("Nhận xử lý", false);
    private final JButton releaseButton = MainTheme.textButton("Trả về hàng chờ", false);
    private final JButton hideButton = MainTheme.textButton("Ẩn nội dung & đóng", true);
    private final JButton deleteButton = MainTheme.textButton("Xóa nội dung & đóng", false);
    private final JButton resolveButton = MainTheme.textButton("Đã xử lý", false);
    private final JButton dismissButton = MainTheme.textButton("Bỏ qua", false);
    private final JButton reopenButton = MainTheme.textButton("Mở lại", false);
    private final JButton warnButton = MainTheme.textButton("Cảnh báo chủ sở hữu", false);
    private final JButton restrictButton = MainTheme.textButton("Hạn chế quyền", false);
    private final NexoraReviewCard aiCard = new NexoraReviewCard();
    private boolean aiAvailable;
    private long aiReportId;
    private String aiReportStatus;
    private List<AiReviewDTO> aiReviews = List.of();

    private final JCheckBox activeOnly = new JCheckBox("Chỉ đang hiệu lực", true);
    private final PagedList<RestrictionDTO> restrictions;
    private final JTextArea restrictionDetail = detailArea();
    private final JButton liftButton = MainTheme.textButton("Gỡ hạn chế", false);

    private final PagedList<ModerationActionDTO> history;
    private final JTextArea historyDetail = detailArea();

    public ModeratorCenterPanel() {
        super(new BorderLayout(0, 12));
        setBackground(MainTheme.BACKGROUND);
        setBorder(new EmptyBorder(18, 22, 18, 22));
        typeBox.addItem("Mọi loại");
        for (int index = 1; index < TYPE_CODES.length; index++) typeBox.addItem(ReportDTO.targetLabel(TYPE_CODES[index]));
        searchTimer = new Timer(350, event -> reloadReports(0));
        searchTimer.setRepeats(false);
        reports = new PagedList<>(new ReportRenderer(), "Không có báo cáo nào trong mục này.",
                page -> reloadReports(page));
        restrictions = new PagedList<>(new RestrictionRenderer(), "Không có hạn chế quyền nào.",
                page -> reloadRestrictions(page));
        history = new PagedList<>(new ActionRenderer(), "Chưa có thao tác kiểm duyệt nào.", page -> reloadHistory(page));

        add(createHeader(), BorderLayout.NORTH);
        tabs.setFont(MainTheme.font(Font.BOLD, 13));
        tabs.addTab("Hàng chờ báo cáo", createReportsTab());
        tabs.addTab("Hạn chế quyền", createRestrictionsTab());
        tabs.addTab("Lịch sử kiểm duyệt", createHistoryTab());
        tabs.addChangeListener(event -> refreshSelectedTab());
        add(tabs, BorderLayout.CENTER);
        showReport(null);
        showRestriction(null);
        showAction(null);
    }

    public void setActions(Actions actions) {
        this.actions = actions;
    }

    /** Ẩn/hiện tab và nút theo quyền hiện tại (Server vẫn kiểm tra lại). */
    public void applyPermissions() {
        boolean history = CurrentUser.has(Permission.MODERATION_HISTORY_VIEW);
        tabs.setEnabledAt(1, history);
        tabs.setEnabledAt(2, history);
        tabs.setToolTipTextAt(1, history ? null : "Cần quyền xem lịch sử kiểm duyệt");
        tabs.setToolTipTextAt(2, history ? null : "Cần quyền xem lịch sử kiểm duyệt");
        if (!history && tabs.getSelectedIndex() > 0) tabs.setSelectedIndex(0);
        showReport(reports.list.getSelectedValue());
        showRestriction(restrictions.list.getSelectedValue());
    }

    /** Gọi khi trang được mở hoặc cần tải lại. */
    public void refreshSelectedTab() {
        switch (tabs.getSelectedIndex()) {
            case 1 -> reloadRestrictions(restrictions.page);
            case 2 -> reloadHistory(history.page);
            default -> reloadReports(reports.page);
        }
    }

    public void setSummary(String text) {
        summary.setText(text == null || text.isBlank() ? " " : text);
    }

    public void setReportsLoading() { reports.showLoading("Đang tải báo cáo..."); }
    public void setRestrictionsLoading() { restrictions.showLoading("Đang tải hạn chế quyền..."); }
    public void setHistoryLoading() { history.showLoading("Đang tải lịch sử..."); }
    public void setReportsError(String message) { reports.showError(message, true); showReport(null); }
    public void setRestrictionsError(String message) { restrictions.showError(message, true); showRestriction(null); }
    public void setHistoryError(String message) { history.showError(message, true); showAction(null); }

    public void setReports(ModerationPageDTO page) {
        reports.setPage(page == null ? List.of() : page.getReports(), page);
        showReport(reports.list.getSelectedValue());
    }

    public void setRestrictions(ModerationPageDTO page) {
        restrictions.setPage(page == null ? List.of() : page.getRestrictions(), page);
        showRestriction(restrictions.list.getSelectedValue());
    }

    public void setHistory(ModerationPageDTO page) {
        history.setPage(page == null ? List.of() : page.getActions(), page);
        showAction(history.list.getSelectedValue());
    }

    public int selectedTab() {
        return tabs.getSelectedIndex();
    }

    // ===== Bố cục =====

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 2));
        titles.setOpaque(false);
        JLabel title = new JLabel("Kiểm duyệt");
        title.setFont(MainTheme.font(Font.BOLD, 22));
        title.setForeground(MainTheme.TEXT);
        summary.setFont(MainTheme.font(Font.PLAIN, 12));
        summary.setForeground(MainTheme.MUTED);
        titles.add(title);
        titles.add(summary);
        header.add(titles, BorderLayout.CENTER);
        JButton refresh = MainTheme.textButton("Làm mới", false);
        refresh.addActionListener(event -> refreshSelectedTab());
        header.add(refresh, BorderLayout.EAST);
        return header;
    }

    private JComponent createReportsTab() {
        JPanel filters = new JPanel(new GridBagLayout());
        filters.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(0, 0, 0, 8);
        c.weightx = 1;
        searchField.putClientProperty("JTextField.placeholderText", "Tìm theo tiêu đề nội dung hoặc mô tả báo cáo");
        searchField.getAccessibleContext().setAccessibleName("Tìm báo cáo");
        filters.add(searchField, c);
        c.weightx = 0;
        filters.add(statusBox, c);
        c.insets = new Insets(0, 0, 0, 0);
        filters.add(typeBox, c);
        statusBox.addActionListener(event -> reloadReports(0));
        typeBox.addActionListener(event -> reloadReports(0));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        });
        reports.list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showReport(reports.list.getSelectedValue());
        });

        JPanel buttons = new JPanel(new GridLayout(0, 3, 6, 6));
        buttons.setOpaque(false);
        for (JButton button : new JButton[]{claimButton, releaseButton, hideButton, deleteButton, resolveButton,
                dismissButton, reopenButton, warnButton, restrictButton}) {
            button.setFont(MainTheme.font(Font.BOLD, 12));
            button.setBorder(new EmptyBorder(8, 6, 8, 6));
            buttons.add(button);
        }
        deleteButton.setForeground(MainTheme.DANGER);
        restrictButton.setForeground(MainTheme.DANGER);
        claimButton.addActionListener(event -> reportAction(ModerationCommandDTO.CLAIM, null));
        releaseButton.addActionListener(event -> reportAction(ModerationCommandDTO.RELEASE, null));
        hideButton.addActionListener(event -> reportAction(ModerationCommandDTO.RESOLVE, "HIDDEN"));
        deleteButton.addActionListener(event -> reportAction(ModerationCommandDTO.RESOLVE, "DELETED"));
        resolveButton.addActionListener(event -> reportAction(ModerationCommandDTO.RESOLVE, null));
        dismissButton.addActionListener(event -> reportAction(ModerationCommandDTO.DISMISS, null));
        reopenButton.addActionListener(event -> reportAction(ModerationCommandDTO.REOPEN, null));
        warnButton.addActionListener(event -> {
            ReportDTO report = reports.list.getSelectedValue();
            if (report != null && actions != null) actions.warnOwner(report);
        });
        restrictButton.addActionListener(event -> {
            ReportDTO report = reports.list.getSelectedValue();
            if (report != null && actions != null) actions.restrictOwner(report);
        });
        aiCard.analyzeButton().addActionListener(event -> {
            ReportDTO report = reports.list.getSelectedValue();
            if (report == null || actions == null) return;
            aiCard.analyzeButton().setEnabled(false);
            aiCard.showMessage("Đang gửi", "Đang gửi yêu cầu tới Nexora...");
            actions.analyzeReport(report);
        });
        aiCard.setVisible(false);
        JPanel south = new JPanel(new BorderLayout(0, 10));
        south.setOpaque(false);
        south.add(aiCard, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.CENTER);
        return tab(filters, reports.component, detailCard("Chi tiết báo cáo", reportDetail, south));
    }

    private JComponent createRestrictionsTab() {
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        filters.setOpaque(false);
        activeOnly.setOpaque(false);
        activeOnly.setFont(MainTheme.font(Font.PLAIN, 13));
        activeOnly.addActionListener(event -> reloadRestrictions(0));
        filters.add(activeOnly);
        restrictions.list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showRestriction(restrictions.list.getSelectedValue());
        });
        liftButton.addActionListener(event -> {
            RestrictionDTO restriction = restrictions.list.getSelectedValue();
            if (restriction != null && actions != null) actions.liftRestriction(restriction);
        });
        JPanel buttons = new JPanel(new GridLayout(0, 1, 8, 8));
        buttons.setOpaque(false);
        buttons.add(liftButton);
        return tab(filters, restrictions.component, detailCard("Chi tiết hạn chế", restrictionDetail, buttons));
    }

    private JComponent createHistoryTab() {
        history.list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showAction(history.list.getSelectedValue());
        });
        return tab(null, history.component, detailCard("Chi tiết thao tác", historyDetail, null));
    }

    private static JComponent tab(JComponent filters, JComponent list, JComponent detail) {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(10, 0, 0, 0));
        if (filters != null) panel.add(filters, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, list, detail);
        split.setResizeWeight(0.55);
        split.setBorder(null);
        split.setOpaque(false);
        split.setContinuousLayout(true);
        panel.add(split, BorderLayout.CENTER);
        return panel;
    }

    private static JComponent detailCard(String title, JTextArea text, JComponent buttons) {
        JPanel card = new JPanel(new BorderLayout(0, 10));
        card.setBackground(MainTheme.SURFACE);
        card.setBorder(new CompoundBorder(BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                new EmptyBorder(14, 16, 14, 16)));
        card.setMinimumSize(new Dimension(300, 0));
        JLabel label = new JLabel(title);
        label.setFont(MainTheme.font(Font.BOLD, 15));
        label.setForeground(MainTheme.TEXT);
        card.add(label, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(text);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(MainTheme.SURFACE);
        card.add(scroll, BorderLayout.CENTER);
        if (buttons != null) card.add(buttons, BorderLayout.SOUTH);
        return card;
    }

    private static JTextArea detailArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(MainTheme.font(Font.PLAIN, 13));
        area.setForeground(MainTheme.TEXT);
        area.setBackground(MainTheme.SURFACE);
        area.setOpaque(true);
        area.setBorder(null);
        return area;
    }

    // ===== Tải dữ liệu =====

    private void reloadReports(int page) {
        if (actions == null || !CurrentUser.has(Permission.REPORT_VIEW)) {
            reports.showError("Cần quyền xem báo cáo vi phạm.", false);
            return;
        }
        ModerationCommandDTO filter = new ModerationCommandDTO();
        filter.setStatus(STATUS_CODES[Math.max(0, statusBox.getSelectedIndex())]);
        filter.setTargetType(TYPE_CODES[Math.max(0, typeBox.getSelectedIndex())]);
        String query = searchField.getText().trim();
        filter.setQuery(query.isEmpty() ? null : query);
        filter.setPage(page);
        filter.setPageSize(PAGE_SIZE);
        actions.loadReports(filter);
    }

    private void reloadRestrictions(int page) {
        if (actions == null || !CurrentUser.has(Permission.MODERATION_HISTORY_VIEW)) return;
        ModerationCommandDTO filter = new ModerationCommandDTO();
        filter.setStatus(activeOnly.isSelected() ? null : ModerationCommandDTO.STATUS_ALL);
        filter.setPage(page);
        filter.setPageSize(PAGE_SIZE);
        actions.loadRestrictions(filter);
    }

    private void reloadHistory(int page) {
        if (actions == null || !CurrentUser.has(Permission.MODERATION_HISTORY_VIEW)) return;
        ModerationCommandDTO filter = new ModerationCommandDTO();
        filter.setPage(page);
        filter.setPageSize(PAGE_SIZE);
        actions.loadHistory(filter);
    }

    private void reportAction(String operation, String contentStatus) {
        ReportDTO report = reports.list.getSelectedValue();
        if (report != null && actions != null) actions.updateReport(report, operation, contentStatus);
    }

    // ===== Chi tiết =====

    private void showReport(ReportDTO report) {
        boolean handle = CurrentUser.has(Permission.REPORT_HANDLE);
        boolean moderate = handle && CurrentUser.has(Permission.CONTENT_MODERATE);
        showAi(report);
        if (report == null) {
            reportDetail.setText("Chọn một báo cáo để xem chi tiết và xử lý.");
            for (JButton button : reportButtons()) button.setEnabled(false);
            return;
        }
        reportDetail.setText(reportText(report));
        reportDetail.setCaretPosition(0);
        boolean open = report.isOpen();
        boolean pending = ReportDTO.PENDING.equals(report.getStatus());
        boolean mine = report.getAssignedToId() > 0 && report.getAssignedToId() == CurrentUser.getUserId();
        boolean aboutMe = report.getTargetOwnerId() == CurrentUser.getUserId();
        boolean content = !ReportDTO.TARGET_USER.equals(report.getTargetType());
        boolean hasOwner = report.getTargetOwnerId() > 0 && !aboutMe;
        claimButton.setEnabled(handle && pending && !aboutMe);
        releaseButton.setEnabled(handle && ReportDTO.IN_REVIEW.equals(report.getStatus()));
        releaseButton.setToolTipText(mine ? null : "Trả báo cáo do người khác đang xử lý về hàng chờ");
        hideButton.setEnabled(moderate && open && content && !aboutMe);
        deleteButton.setEnabled(moderate && open && content && !aboutMe);
        resolveButton.setEnabled(handle && open && !aboutMe);
        dismissButton.setEnabled(handle && open && !aboutMe);
        reopenButton.setEnabled(handle && !open);
        warnButton.setEnabled(CurrentUser.has(Permission.USER_WARN) && hasOwner);
        restrictButton.setEnabled(CurrentUser.has(Permission.USER_RESTRICT) && hasOwner);
    }

    // ===== Nexora gợi ý =====

    /** Server có bật AI_MODERATION không (Controller đặt theo tính năng Server báo khi kết nối). */
    public void setAiAvailable(boolean available) {
        aiAvailable = available;
        aiReportId = 0;
        showAi(reports.list.getSelectedValue());
    }

    private void showAi(ReportDTO report) {
        boolean visible = aiAvailable && report != null && CurrentUser.has(Permission.REPORT_VIEW);
        aiCard.setVisible(visible);
        if (!visible) {
            aiReportId = 0;
            aiReviews = List.of();
            return;
        }
        // Tải lại khi đổi báo cáo hoặc báo cáo đổi trạng thái (để thấy quyết định cuối cùng).
        boolean changed = report.getId() != aiReportId || !java.util.Objects.equals(report.getStatus(), aiReportStatus);
        aiReportId = report.getId();
        aiReportStatus = report.getStatus();
        if (changed) {
            aiReviews = List.of();
            aiCard.showMessage("Đang tải", "Đang tải đề xuất của Nexora...");
            aiCard.analyzeButton().setEnabled(false);
            if (actions != null) actions.loadAiReviews(report);
        } else {
            updateAnalyzeButton(report);
        }
    }

    private void updateAnalyzeButton(ReportDTO report) {
        boolean handle = CurrentUser.has(Permission.REPORT_HANDLE);
        boolean pending = aiCard.pending(aiReviews);
        aiCard.analyzeButton().setEnabled(NexoraReviewCard.canAnalyze(report, handle, pending));
        aiCard.analyzeButton().setText(aiReviews.isEmpty() ? "Phân tích bằng Nexora" : "Phân tích lại");
        aiCard.analyzeButton().setToolTipText(!handle ? "Cần quyền xử lý báo cáo"
                : report != null && !report.isOpen() ? "Báo cáo đã đóng" : pending ? "Nexora đang phân tích" : null);
    }

    /** Đề xuất của một báo cáo (mới nhất trước); bỏ qua nếu người dùng đã chọn báo cáo khác. */
    public void showAiReviews(long reportId, List<AiReviewDTO> reviews) {
        if (reportId != aiReportId) return;
        aiReviews = reviews == null ? List.of() : List.copyOf(reviews);
        aiCard.showReviews(aiReviews);
        updateAnalyzeButton(reports.list.getSelectedValue());
    }

    /** Một đề xuất vừa đổi trạng thái (yêu cầu mới hoặc sự kiện MODERATION_AI_UPDATED). */
    public void showAiReview(AiReviewDTO review) {
        if (review == null || review.getReportId() != aiReportId) return;
        java.util.List<AiReviewDTO> merged = new java.util.ArrayList<>();
        merged.add(review);
        for (AiReviewDTO existing : aiReviews) if (existing.getId() != review.getId()) merged.add(existing);
        merged.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()) != 0
                ? Long.compare(b.getCreatedAt(), a.getCreatedAt()) : Long.compare(b.getId(), a.getId()));
        showAiReviews(review.getReportId(), merged);
    }

    public void showAiError(long reportId, String message) {
        if (reportId != aiReportId) return;
        aiCard.showMessage("Lỗi", message);
        updateAnalyzeButton(reports.list.getSelectedValue());
    }

    boolean aiCardVisible() { return aiCard.isVisible(); }
    /** Dùng trong test (kể cả test của Controller): nội dung thẻ Nexora gợi ý. */
    public String aiCardText() { return aiCard.bodyText(); }
    String aiCardStatus() { return aiCard.statusText(); }
    JButton aiAnalyzeButton() { return aiCard.analyzeButton(); }

    private JButton[] reportButtons() {
        return new JButton[]{claimButton, releaseButton, hideButton, deleteButton, resolveButton, dismissButton,
                reopenButton, warnButton, restrictButton};
    }

    private void showRestriction(RestrictionDTO restriction) {
        if (restriction == null) {
            restrictionDetail.setText("Chọn một hạn chế để xem chi tiết.");
            liftButton.setEnabled(false);
            return;
        }
        restrictionDetail.setText(restrictionText(restriction));
        restrictionDetail.setCaretPosition(0);
        liftButton.setEnabled(CurrentUser.has(Permission.USER_RESTRICT)
                && restriction.isActiveAt(System.currentTimeMillis()));
    }

    private void showAction(ModerationActionDTO action) {
        if (action == null) {
            historyDetail.setText("Chọn một thao tác để xem chi tiết.");
            return;
        }
        historyDetail.setText("Thời gian: " + time(action.getCreatedAt())
                + "\nNgười thực hiện: " + value(action.getActorName())
                + "\nHành động: " + ModerationActionDTO.actionLabel(action.getAction())
                + "\nĐối tượng: " + (action.getTargetType() == null ? "--"
                : ReportDTO.targetLabel(action.getTargetType()) + " #" + action.getTargetId())
                + (action.getTargetUserId() > 0 ? "\nNgười dùng liên quan: " + value(action.getTargetUserName()) : "")
                + (action.getReportId() > 0 ? "\nTừ báo cáo #" + action.getReportId() : "")
                + "\nLý do: " + value(action.getReason())
                + (action.getDetail() == null || action.getDetail().isBlank() ? "" : "\n\n" + action.getDetail()));
        historyDetail.setCaretPosition(0);
    }

    public static String reportText(ReportDTO report) {
        return ReportDTO.statusLabel(report.getStatus()) + " • " + ReportDTO.reasonLabel(report.getReason())
                + "\n\n" + ReportDTO.targetLabel(report.getTargetType()) + ": " + targetTitle(report)
                + (report.getTargetStatus() == null ? "" : " (" + contentStatus(report.getTargetStatus()) + ")")
                + "\nChủ sở hữu: " + value(report.getTargetOwnerName())
                + "\nNgười báo cáo: " + value(report.getReporterName())
                + "\nGửi lúc: " + time(report.getCreatedAt())
                + "\nBáo cáo đang mở trên nội dung này: " + report.getOpenReportsOnTarget()
                + (report.getAssignedToName() == null ? "" : "\nĐang xử lý: " + report.getAssignedToName())
                + (report.getResolvedAt() > 0 ? "\nĐóng lúc: " + time(report.getResolvedAt())
                + (report.getResolvedByName() == null ? "" : " bởi " + report.getResolvedByName()) : "")
                + (report.getResolutionNote() == null ? "" : "\nGhi chú xử lý: " + report.getResolutionNote())
                + "\n\nMô tả của người báo cáo:\n" + (report.getDetail() == null || report.getDetail().isBlank()
                ? "(không có)" : report.getDetail())
                + "\n\nTrích nội dung:\n" + (report.getTargetPreview() == null || report.getTargetPreview().isBlank()
                ? "(không có)" : report.getTargetPreview());
    }

    private static String restrictionText(RestrictionDTO restriction) {
        long now = System.currentTimeMillis();
        return RestrictionDTO.statusLabel(restriction.getStatus())
                + "\n\nNgười dùng: " + value(restriction.getUserName())
                + "\nQuyền bị hạn chế: " + RestrictionDTO.permissionLabel(restriction.getPermission())
                + "\nBắt đầu: " + time(restriction.getStartsAt())
                + "\nHết hạn: " + restriction.expiryText()
                + (restriction.isActiveAt(now) && !restriction.isIndefinite()
                ? " (còn " + RestrictionDTO.remainingText(restriction.getExpiresAt() - now) + ")" : "")
                + "\nNgười tạo: " + value(restriction.getCreatedByName())
                + (restriction.getReportId() > 0 ? "\nTừ báo cáo #" + restriction.getReportId() : "")
                + "\nLý do: " + value(restriction.getReason())
                + (RestrictionDTO.LIFTED.equals(restriction.getStatus()) ? "\n\nĐã gỡ bởi "
                + value(restriction.getLiftedByName()) + " lúc " + time(restriction.getLiftedAt())
                + "\nLý do gỡ: " + value(restriction.getLiftReason()) : "");
    }

    private static String targetTitle(ReportDTO report) {
        return report.getTargetTitle() == null || report.getTargetTitle().isBlank()
                ? "#" + report.getTargetId() + " (không còn tồn tại)" : report.getTargetTitle();
    }

    private static String contentStatus(String status) {
        return switch (status) {
            case "VISIBLE", "ACTIVE" -> "đang hiển thị";
            case "HIDDEN" -> "đã ẩn";
            case "DELETED" -> "đã xóa";
            case "LOCKED" -> "đã khóa";
            default -> status;
        };
    }

    static String time(long millis) {
        return millis <= 0 ? "--" : new SimpleDateFormat("HH:mm dd/MM/yyyy").format(new Date(millis));
    }

    static String value(String text) {
        return text == null || text.isBlank() ? "--" : text;
    }

    // ===== Danh sách có phân trang =====

    private static final class PagedList<T> {
        final DefaultListModel<T> model = new DefaultListModel<>();
        final JList<T> list = new JList<>(model);
        final JPanel component = new JPanel(new BorderLayout(0, 6));
        private final CardLayout cards = new CardLayout();
        private final JPanel host = new JPanel(cards);
        private final StateView state = new StateView();
        private final java.util.function.IntConsumer pageLoader;
        private final JLabel pageLabel = new JLabel(" ", SwingConstants.CENTER);
        private final JButton previous = MainTheme.textButton("‹ Trang trước", false);
        private final JButton next = MainTheme.textButton("Trang sau ›", false);
        private final String emptyText;
        int page;

        PagedList(ListCellRenderer<T> renderer, String emptyText, java.util.function.IntConsumer pageLoader) {
            this.emptyText = emptyText;
            this.pageLoader = pageLoader;
            list.setCellRenderer(renderer);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            component.setOpaque(false);
            component.setBorder(new EmptyBorder(0, 0, 0, 12));
            component.setMinimumSize(new Dimension(320, 0));
            host.setOpaque(false);
            host.add(MainTheme.scrollPane(list), "list");
            state.setTextWidth(240);
            state.showEmpty("Chưa tải danh sách", null);
            host.add(state, "message");
            cards.show(host, "message");
            JPanel pager = new JPanel(new BorderLayout());
            pager.setOpaque(false);
            pageLabel.setFont(MainTheme.font(Font.PLAIN, 12));
            pageLabel.setForeground(MainTheme.MUTED);
            previous.setFont(MainTheme.font(Font.BOLD, 12));
            next.setFont(MainTheme.font(Font.BOLD, 12));
            previous.addActionListener(event -> pageLoader.accept(Math.max(0, page - 1)));
            next.addActionListener(event -> pageLoader.accept(page + 1));
            pager.add(previous, BorderLayout.WEST);
            pager.add(pageLabel, BorderLayout.CENTER);
            pager.add(next, BorderLayout.EAST);
            component.add(host, BorderLayout.CENTER);
            component.add(pager, BorderLayout.SOUTH);
            previous.setEnabled(false);
            next.setEnabled(false);
        }

        void showLoading(String text) {
            state.showLoading(text);
            cards.show(host, "message");
        }

        /** Lỗi tải: xóa danh sách; {@code retry} = có nút "Thử lại" tải lại trang đang xem (không có khi thiếu quyền). */
        void showError(String text, boolean retry) {
            state.showError(text, retry ? () -> pageLoader.accept(page) : null);
            cards.show(host, "message");
            model.clear();
            previous.setEnabled(false);
            next.setEnabled(false);
            pageLabel.setText(" ");
        }

        StateView state() {
            return state;
        }

        void setPage(List<T> items, ModerationPageDTO data) {
            Object selected = list.getSelectedValue();
            long selectedId = selected == null ? 0 : idOf(selected);
            model.clear();
            for (T item : items) model.addElement(item);
            page = data == null ? 0 : data.getPage();
            int pages = data == null ? 1 : Math.max(1, data.pageCount());
            long total = data == null ? items.size() : data.getTotal();
            pageLabel.setText("Trang " + (page + 1) + "/" + pages + " • " + total + " mục");
            previous.setEnabled(page > 0);
            next.setEnabled(page + 1 < pages);
            if (items.isEmpty()) {
                state.showEmpty(emptyText, null);
                cards.show(host, "message");
                return;
            }
            cards.show(host, "list");
            for (int index = 0; index < model.size(); index++) {
                if (selectedId > 0 && idOf(model.get(index)) == selectedId) {
                    list.setSelectedIndex(index);
                    return;
                }
            }
            list.clearSelection();
        }

        private static long idOf(Object item) {
            if (item instanceof ReportDTO report) return report.getId();
            if (item instanceof RestrictionDTO restriction) return restriction.getId();
            if (item instanceof ModerationActionDTO action) return action.getId();
            return 0;
        }
    }

    // ===== Hiển thị dòng =====

    private abstract static class RowRenderer<T> extends JPanel implements ListCellRenderer<T> {
        final JLabel badge = new JLabel("", SwingConstants.CENTER);
        final JLabel title = new JLabel();
        final JLabel line1 = new JLabel();
        final JLabel line2 = new JLabel();

        RowRenderer() {
            super(new BorderLayout(10, 0));
            setBorder(new CompoundBorder(new MatteBorder(0, 0, 1, 0, MainTheme.BORDER), new EmptyBorder(8, 10, 8, 10)));
            badge.setPreferredSize(new Dimension(76, 40));
            badge.setOpaque(true);
            badge.setFont(MainTheme.font(Font.BOLD, 11));
            title.setFont(MainTheme.font(Font.BOLD, 14));
            title.setForeground(MainTheme.TEXT);
            line1.setFont(MainTheme.font(Font.PLAIN, 12));
            line2.setFont(MainTheme.font(Font.PLAIN, 12));
            line2.setForeground(MainTheme.MUTED);
            JPanel text = new JPanel(new GridLayout(3, 1, 0, 1));
            text.setOpaque(false);
            text.add(title);
            text.add(line1);
            text.add(line2);
            add(badge, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
            setOpaque(true);
        }

        void paintRow(boolean selected, String badgeText, boolean alert) {
            badge.setText(badgeText);
            badge.setBackground(selected ? MainTheme.TEAL : (alert ? MainTheme.DANGER_SOFT : MainTheme.MINT));
            badge.setForeground(selected ? MainTheme.ON_PRIMARY : (alert ? MainTheme.DANGER : MainTheme.TEAL_DARK));
            setBackground(selected ? MainTheme.MINT : MainTheme.SURFACE);
        }
    }

    private static final class ReportRenderer extends RowRenderer<ReportDTO> {
        @Override
        public Component getListCellRendererComponent(JList<? extends ReportDTO> list, ReportDTO report, int index,
                                                      boolean selected, boolean focus) {
            paintRow(selected, ReportDTO.targetLabel(report.getTargetType()), report.isOpen());
            title.setText(targetTitle(report));
            line1.setText(ReportDTO.reasonLabel(report.getReason()) + " • " + ReportDTO.statusLabel(report.getStatus())
                    + (report.getOpenReportsOnTarget() > 1 ? " • " + report.getOpenReportsOnTarget() + " báo cáo" : ""));
            line1.setForeground(report.isOpen() ? MainTheme.DANGER : MainTheme.MUTED);
            line2.setText("Bởi " + value(report.getReporterName()) + " • " + time(report.getCreatedAt())
                    + (report.getAssignedToName() == null ? "" : " • " + report.getAssignedToName() + " đang xử lý"));
            return this;
        }
    }

    private static final class RestrictionRenderer extends RowRenderer<RestrictionDTO> {
        @Override
        public Component getListCellRendererComponent(JList<? extends RestrictionDTO> list, RestrictionDTO row,
                                                      int index, boolean selected, boolean focus) {
            boolean active = row.isActiveAt(System.currentTimeMillis());
            paintRow(selected, active ? "Hiệu lực" : RestrictionDTO.statusLabel(row.getStatus()), active);
            title.setText(value(row.getUserName()) + " — " + RestrictionDTO.permissionLabel(row.getPermission()));
            line1.setText(active ? (row.isIndefinite() ? "Vô thời hạn" : "Còn "
                    + RestrictionDTO.remainingText(row.getExpiresAt() - System.currentTimeMillis()))
                    : "Hết hạn: " + row.expiryText());
            line1.setForeground(active ? MainTheme.DANGER : MainTheme.MUTED);
            line2.setText(value(row.getReason()));
            return this;
        }
    }

    private static final class ActionRenderer extends RowRenderer<ModerationActionDTO> {
        @Override
        public Component getListCellRendererComponent(JList<? extends ModerationActionDTO> list,
                                                      ModerationActionDTO row, int index, boolean selected,
                                                      boolean focus) {
            boolean severe = row.getAction() != null && (row.getAction().startsWith("USER_")
                    || "CONTENT_DELETE".equals(row.getAction()));
            paintRow(selected, row.getTargetType() == null ? "--" : ReportDTO.targetLabel(row.getTargetType()), severe);
            title.setText(ModerationActionDTO.actionLabel(row.getAction()));
            line1.setText("Bởi " + value(row.getActorName()) + (row.getTargetUserId() > 0
                    ? " • " + value(row.getTargetUserName()) : ""));
            line1.setForeground(MainTheme.MUTED);
            line2.setText(time(row.getCreatedAt()) + (row.getReason() == null ? "" : " • " + row.getReason()));
            return this;
        }
    }

    /** Dùng trong test: các nút đang bật cho báo cáo đang chọn. */
    List<String> enabledReportButtons() {
        return java.util.Arrays.stream(reportButtons()).filter(JButton::isEnabled).map(JButton::getText).toList();
    }

    /** Dùng trong test (kể cả test của Controller): chọn một báo cáo như khi người dùng bấm vào danh sách. */
    public void selectReportForTest(ReportDTO report) {
        reports.model.clear();
        reports.model.addElement(report);
        reports.list.setSelectedIndex(0);
        showReport(report);
    }
}
