package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.ai.AiMessageView;
import com.studyconnect.client.view.ai.SafeMarkdown;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiSummaryDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;

/** Tab "Tóm tắt": danh sách bản tóm tắt của người dùng và nội dung bản đang chọn, kèm phạm vi đã đọc thật. */
public class SummaryPanel extends JPanel {
    private final LearningPage page;
    private final DefaultListModel<AiSummaryDTO> model = new DefaultListModel<>();
    private final JList<AiSummaryDTO> list = new JList<>(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final CardLayout listCards = new CardLayout();
    private final JPanel listHost = new JPanel(listCards);
    private final StateView listState = new StateView();
    private final JButton createButton = MainTheme.textButton("Tóm tắt mới", true);

    private final CardLayout detailCards = new CardLayout();
    private final JPanel detailHost = new JPanel(detailCards);
    private final LearningUi.Message detailMessage = new LearningUi.Message();
    private final JLabel detailTitle = LearningUi.title(" ", 17);
    private final JLabel detailMeta = LearningUi.muted(" ");
    private final JLabel coverage = new JLabel(" ");
    private final JLabel warning = new JLabel(" ");
    private final JPanel content = new MainTheme.VerticalPanel();
    private final JButton cancelButton = MainTheme.textButton("Hủy", false);
    private final JButton copyButton = MainTheme.textButton("Sao chép", false);
    private final JButton quizButton = MainTheme.textButton("Tạo đề từ tài liệu này", false);
    private final JButton cardsButton = MainTheme.textButton("Tạo thẻ ghi nhớ", false);
    private final JButton deleteButton = MainTheme.textButton("Xóa", false);
    private AiSummaryDTO current;
    private boolean suppressSelection;

    SummaryPanel(LearningPage page) {
        super(new BorderLayout(14, 0));
        this.page = page;
        setOpaque(false);
        add(listCard(), BorderLayout.WEST);
        add(detailCard(), BorderLayout.CENTER);
        listState.showEmpty("Chưa tải danh sách bản tóm tắt.", null);
        showListState();
        showDetailMessage("Chọn một bản tóm tắt hoặc bấm \"Tóm tắt mới\".");
    }

    private JComponent listCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 10));
        card.setPreferredSize(new Dimension(330, 0));
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(LearningUi.title("Bản tóm tắt", 15), BorderLayout.CENTER);
        createButton.addActionListener(event -> page.openGenerator(LearningCommandDTO.KIND_SUMMARY, null));
        header.add(createButton, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);
        list.setCellRenderer(new Renderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Danh sách bản tóm tắt");
        list.addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || suppressSelection) return;
            AiSummaryDTO selected = list.getSelectedValue();
            if (selected != null && page.actions() != null) {
                showDetailMessage("Đang mở bản tóm tắt...");
                page.actions().openSummary(selected.getId());
            }
        });
        listHost.setOpaque(false);
        listHost.add(MainTheme.scrollPane(list), "list");
        listState.setTextWidth(240);
        listHost.add(listState, "state");
        card.add(listHost, BorderLayout.CENTER);
        return card;
    }

    private JComponent detailCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout());
        JPanel view = new JPanel(new BorderLayout(0, 10));
        view.setOpaque(false);
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        coverage.setFont(MainTheme.font(Font.BOLD, 12));
        coverage.setForeground(MainTheme.TEAL_DARK);
        warning.setFont(MainTheme.font(Font.PLAIN, 12));
        warning.setForeground(LearningUi.WARNING);
        for (JComponent component : new JComponent[]{detailTitle, detailMeta, coverage, warning}) {
            component.setAlignmentX(LEFT_ALIGNMENT);
            top.add(component);
            top.add(Box.createVerticalStrut(4));
        }
        JPanel buttons = LearningUi.row(FlowLayout.LEFT, 6);
        buttons.setAlignmentX(LEFT_ALIGNMENT);
        cancelButton.addActionListener(event -> {
            if (current != null && page.actions() != null) page.actions().cancel(LearningCommandDTO.KIND_SUMMARY, current.getId());
        });
        copyButton.addActionListener(event -> {
            if (current == null || current.getContent() == null) return;
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(SafeMarkdown.plainText(current.getContent())), null);
            page.showNotice("Đã sao chép bản tóm tắt.", false);
        });
        quizButton.addActionListener(event -> {
            if (current != null) page.openGenerator(LearningCommandDTO.KIND_QUIZ, current.getSource());
        });
        cardsButton.addActionListener(event -> {
            if (current != null) page.openGenerator(LearningCommandDTO.KIND_FLASHCARD, current.getSource());
        });
        deleteButton.setForeground(MainTheme.DANGER);
        deleteButton.addActionListener(event -> {
            if (current == null || page.actions() == null) return;
            if (LearningUi.confirm(this, "Xóa bản tóm tắt này? Không thể khôi phục.", "Xóa bản tóm tắt")) {
                page.actions().deleteSummary(current.getId());
            }
        });
        for (JButton button : new JButton[]{cancelButton, copyButton, quizButton, cardsButton, deleteButton}) {
            buttons.add(button);
        }
        top.add(buttons);
        view.add(top, BorderLayout.NORTH);
        content.setOpaque(false);
        content.setBorder(new EmptyBorder(4, 0, 4, 6));
        view.add(MainTheme.scrollPane(content), BorderLayout.CENTER);
        detailHost.setOpaque(false);
        detailHost.add(view, "view");
        detailHost.add(detailMessage, "message");
        card.add(detailHost, BorderLayout.CENTER);
        return card;
    }

    void setGeneratorAvailable(boolean available) {
        createButton.setEnabled(available);
        createButton.setToolTipText(available ? null : "Server chưa cấu hình workflow tóm tắt (NEXORA_SUMMARY_URL)");
    }

    public void showLoading() {
        if (model.isEmpty()) {
            listState.showLoading("Đang tải bản tóm tắt...");
            showListState();
        }
    }

    public void showError(String text) {
        if (model.isEmpty()) {
            listState.showError(text, page.actions() == null ? null : this::reload);
            showListState();
        } else {
            page.showNotice(text, true);
        }
    }

    /** "Thử lại": tải lại danh sách như khi mở tab Tóm tắt. */
    private void reload() {
        if (page.actions() != null) page.actions().tabShown(LearningPage.TAB_SUMMARY);
    }

    public void setSummaries(List<AiSummaryDTO> summaries) {
        Long selected = current == null ? null : current.getId();
        suppressSelection = true;
        try {
            model.clear();
            if (summaries != null) for (AiSummaryDTO summary : summaries) model.addElement(summary);
            if (selected != null) select(selected);
        } finally {
            suppressSelection = false;
        }
        if (model.isEmpty()) {
            showEmptyList();
        } else {
            listCards.show(listHost, "list");
        }
    }

    private void showEmptyList() {
        listState.showEmpty("Chưa có bản tóm tắt nào.",
                "Chọn tài liệu trong thư viện hoặc tải tệp lên để Nexora tóm tắt.");
        showListState();
    }

    private void select(long id) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == id) {
                list.setSelectedIndex(i);
                return;
            }
        }
    }

    /** Bản tóm tắt mới tạo: thêm lên đầu danh sách và chọn. */
    public void summaryCreated(long id) {
        current = new AiSummaryDTO();
        current.setId(id);
        showDetailMessage("Nexora đang đọc tài liệu... Bạn có thể làm việc khác, kết quả sẽ tự cập nhật.");
    }

    public void showSummary(AiSummaryDTO summary) {
        if (summary == null) return;
        current = summary;
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == summary.getId()) model.set(i, summary);
        }
        suppressSelection = true;
        try {
            select(summary.getId());
        } finally {
            suppressSelection = false;
        }
        LearningSourceDTO source = summary.getSource();
        detailTitle.setText(LearningUi.wrap(source == null || source.getName() == null ? "Bản tóm tắt" : source.getName(),
                560));
        detailMeta.setText(LearningUi.meta(LearningCommandDTO.summaryModeLabel(summary.getMode()),
                LearningCommandDTO.languageLabel(summary.getLanguage()),
                LearningUi.statusText(summary.getStatus(), summary.getJobStatus()),
                LearningUi.dateTime(summary.getCreatedAt()), summary.getModel()));
        coverage.setText(coverageText(summary));
        String warn = warningText(summary);
        warning.setText(warn.isEmpty() ? " " : LearningUi.wrap(warn, 560));
        boolean pending = LearningUi.PENDING.equals(summary.getStatus());
        boolean ready = LearningUi.READY.equals(summary.getStatus());
        cancelButton.setVisible(pending);
        copyButton.setVisible(ready);
        boolean fileSource = source != null && LearningCommandDTO.isFileSource(source.getType());
        quizButton.setVisible(fileSource && page.generatorAvailable(LearningCommandDTO.KIND_QUIZ));
        cardsButton.setVisible(fileSource && page.generatorAvailable(LearningCommandDTO.KIND_FLASHCARD));
        content.removeAll();
        if (ready && summary.getContent() != null) {
            content.add(new AiMessageView.HtmlView(SafeMarkdown.toHtml(summary.getContent())));
        } else {
            JLabel state = LearningUi.muted(LearningUi.wrap(pending
                    ? "Nexora đang đọc tài liệu và viết bản tóm tắt. Tài liệu dài có thể mất vài phút."
                    : summary.getErrorMessage() == null ? "Bản tóm tắt không hoàn thành." : summary.getErrorMessage(),
                    540));
            state.setAlignmentX(LEFT_ALIGNMENT);
            content.add(state);
        }
        content.revalidate();
        content.repaint();
        detailCards.show(detailHost, "view");
    }

    public void summaryRemoved(long id) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == id) {
                model.remove(i);
                break;
            }
        }
        if (current != null && current.getId() == id) {
            current = null;
            showDetailMessage("Đã xóa bản tóm tắt.");
        }
        if (model.isEmpty()) showEmptyList();
    }

    public Long currentId() {
        return current == null ? null : current.getId();
    }

    static String coverageText(AiSummaryDTO summary) {
        if (!LearningUi.READY.equals(summary.getStatus())) return " ";
        StringBuilder text = new StringBuilder();
        if (summary.getPagesTotal() != null && summary.getPagesTotal() > 0) {
            int covered = summary.getPagesCovered() == null ? 0 : summary.getPagesCovered();
            text.append("Đã đọc ").append(covered).append("/").append(summary.getPagesTotal()).append(" trang");
        } else {
            text.append("Đã đọc toàn bộ nội dung");
        }
        if (summary.getSections() != null && summary.getSections() > 1) {
            text.append(" • ").append(summary.getSections()).append(" phần");
        }
        if (summary.getOcrPages() != null && summary.getOcrPages() > 0) {
            text.append(" • ").append(summary.getOcrPages()).append(" trang đọc bằng OCR");
        }
        return text.toString();
    }

    static String warningText(AiSummaryDTO summary) {
        if (!LearningUi.READY.equals(summary.getStatus())) return "";
        List<String> parts = new ArrayList<>();
        if (summary.isTruncated()) {
            parts.add("Tài liệu quá dài hoặc có phần không đọc được: bản tóm tắt chỉ dựa trên phần đã đọc ở trên.");
        }
        if (summary.getOcrPages() != null && summary.getOcrPages() > 0) {
            parts.add("Trang dùng OCR có thể sai chính tả, số liệu hoặc công thức; hãy đối chiếu với tài liệu gốc.");
        }
        return String.join(" ", parts);
    }

    private void showListState() {
        listCards.show(listHost, "state");
    }

    private void showDetailMessage(String text) {
        detailMessage.show(text, false);
        detailCards.show(detailHost, "message");
    }

    // Kiểm thử
    List<String> rows() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) rows.add(describe(model.get(i)));
        return rows;
    }

    String coverageLabel() {
        return coverage.getText();
    }

    String warningLabel() {
        return warning.getText();
    }

    boolean cancelVisible() {
        return cancelButton.isVisible();
    }

    boolean createEnabled() {
        return createButton.isEnabled();
    }

    static String describe(AiSummaryDTO summary) {
        LearningSourceDTO source = summary.getSource();
        return (source == null ? "Tài liệu" : source.getName()) + " — " + LearningCommandDTO.summaryModeLabel(summary.getMode())
                + " — " + LearningUi.statusText(summary.getStatus(), summary.getJobStatus());
    }

    private static final class Renderer extends JPanel implements ListCellRenderer<AiSummaryDTO> {
        private final JLabel name = new JLabel();
        private final JLabel sub = new JLabel();
        private final JLabel state = new JLabel();

        Renderer() {
            super(new BorderLayout(8, 2));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            name.setFont(MainTheme.font(Font.BOLD, 13));
            name.setForeground(MainTheme.TEXT);
            sub.setFont(MainTheme.font(Font.PLAIN, 12));
            sub.setForeground(MainTheme.MUTED);
            state.setFont(MainTheme.font(Font.BOLD, 11));
            JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
            text.setOpaque(false);
            text.add(name);
            text.add(sub);
            add(text, BorderLayout.CENTER);
            add(state, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends AiSummaryDTO> source, AiSummaryDTO summary,
                                                      int index, boolean selected, boolean focused) {
            name.setText(summary.getSource() == null ? "Tài liệu" : summary.getSource().getName());
            sub.setText(LearningUi.meta(LearningCommandDTO.summaryModeLabel(summary.getMode()),
                    LearningUi.dateTime(summary.getCreatedAt())));
            state.setText(LearningUi.statusText(summary.getStatus(), summary.getJobStatus()));
            state.setForeground(LearningUi.statusColor(summary.getStatus()));
            setBackground(selected ? MainTheme.MINT : MainTheme.SURFACE);
            setOpaque(true);
            getAccessibleContext().setAccessibleName(describe(summary));
            return this;
        }
    }
}
