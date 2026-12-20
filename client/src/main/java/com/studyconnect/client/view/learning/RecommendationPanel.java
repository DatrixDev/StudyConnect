package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Tab "Gợi ý tài liệu": tùy chọn quan tâm (người dùng tự quyết định có dùng lịch sử xem/tải hay không) và danh sách
 * tài liệu gợi ý. Server chỉ gợi ý tài liệu người dùng có quyền xem; thống kê làm bằng SQL, phần "nội dung tương tự"
 * dùng Qdrant khi đã cấu hình.
 */
public class RecommendationPanel extends JPanel {
    private final LearningPage page;
    private final JTextField interests = new JTextField();
    private final JCheckBox useHistory = new JCheckBox(
            "Dùng tài liệu tôi đã xem/tải gần đây để gợi ý (chỉ dùng cho tài khoản của bạn)");
    private final JButton save = MainTheme.textButton("Lưu tùy chọn", true);
    private final JLabel semantic = LearningUi.muted(" ");
    private final DefaultListModel<RecommendationDTO.Item> model = new DefaultListModel<>();
    private final JList<RecommendationDTO.Item> list = new JList<>(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final CardLayout cards = new CardLayout();
    private final JPanel host = new JPanel(cards);
    private final StateView stateView = new StateView();
    private final JButton preview = MainTheme.textButton("Xem trước", false);
    private final JButton learn = MainTheme.textButton("Học với Nexora", false);
    private final JButton refresh = MainTheme.textButton("Làm mới", false);

    RecommendationPanel(LearningPage page) {
        super(new BorderLayout(0, 12));
        this.page = page;
        setOpaque(false);
        add(preferencesCard(), BorderLayout.NORTH);
        add(listCard(), BorderLayout.CENTER);
        stateView.showEmpty("Chưa tải gợi ý.", null);
        showState();
    }

    private JComponent preferencesCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 8));
        card.add(LearningUi.title("Bạn muốn học gì?", 15), BorderLayout.NORTH);
        JPanel body = new JPanel(new BorderLayout(10, 6));
        body.setOpaque(false);
        interests.setFont(MainTheme.font(Font.PLAIN, 13));
        interests.putClientProperty("JTextField.placeholderText",
                "Chủ đề quan tâm, cách nhau bằng dấu phẩy. Ví dụ: Java, cấu trúc dữ liệu, tiếng Anh");
        interests.addActionListener(event -> savePreferences());
        body.add(interests, BorderLayout.CENTER);
        save.addActionListener(event -> savePreferences());
        body.add(save, BorderLayout.EAST);
        useHistory.setOpaque(false);
        useHistory.setFont(MainTheme.font(Font.PLAIN, 13));
        body.add(useHistory, BorderLayout.SOUTH);
        card.add(body, BorderLayout.CENTER);
        card.add(semantic, BorderLayout.SOUTH);
        return card;
    }

    private JComponent listCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 10));
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(LearningUi.title("Tài liệu gợi ý cho bạn", 15), BorderLayout.WEST);
        JPanel buttons = LearningUi.row(FlowLayout.RIGHT, 6);
        preview.addActionListener(event -> {
            RecommendationDTO.Item item = list.getSelectedValue();
            if (item != null && page.actions() != null) page.actions().previewDocument(item.getDocumentId());
        });
        JPopupMenu menu = new JPopupMenu();
        addLearnItem(menu, "Tóm tắt tài liệu", LearningCommandDTO.KIND_SUMMARY);
        addLearnItem(menu, "Tạo đề trắc nghiệm", LearningCommandDTO.KIND_QUIZ);
        addLearnItem(menu, "Tạo thẻ ghi nhớ", LearningCommandDTO.KIND_FLASHCARD);
        learn.addActionListener(event -> menu.show(learn, 0, learn.getHeight()));
        refresh.addActionListener(event -> reload());
        buttons.add(preview);
        buttons.add(learn);
        buttons.add(refresh);
        header.add(buttons, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);
        list.setCellRenderer(new Renderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Tài liệu gợi ý");
        list.addListSelectionListener(event -> updateButtons());
        host.setOpaque(false);
        host.add(MainTheme.scrollPane(list), "list");
        host.add(stateView, "state");
        card.add(host, BorderLayout.CENTER);
        updateButtons();
        return card;
    }

    /** Tải lại gợi ý (nút "Làm mới" và "Thử lại" dùng chung). */
    private void reload() {
        if (page.actions() != null) page.actions().loadRecommendations();
    }

    private void addLearnItem(JPopupMenu menu, String label, String kind) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(event -> {
            RecommendationDTO.Item selected = list.getSelectedValue();
            if (selected == null) return;
            page.openGenerator(kind, new LearningSourceDTO(LearningCommandDTO.SOURCE_DOCUMENT, selected.getDocumentId(),
                    selected.getTitle()));
        });
        menu.add(item);
    }

    private void updateButtons() {
        boolean selected = list.getSelectedValue() != null;
        preview.setEnabled(selected);
        learn.setEnabled(selected);
    }

    private void savePreferences() {
        String text = interests.getText().trim();
        if (text.length() > LearningCommandDTO.MAX_INTERESTS_LENGTH) {
            page.showNotice("Chủ đề quan tâm tối đa " + LearningCommandDTO.MAX_INTERESTS_LENGTH + " ký tự.", true);
            return;
        }
        if (page.actions() != null) page.actions().savePreferences(useHistory.isSelected(), text);
    }

    public void setPreferences(LearningCommandDTO preferences) {
        if (preferences == null) return;
        interests.setText(preferences.getInterests() == null ? "" : preferences.getInterests());
        useHistory.setSelected(Boolean.TRUE.equals(preferences.getUseHistory()));
    }

    public void showLoading() {
        if (model.isEmpty()) {
            stateView.showLoading("Đang tìm tài liệu phù hợp...");
            showState();
        }
    }

    public void showError(String text) {
        if (model.isEmpty()) {
            stateView.showError(text, page.actions() == null ? null : this::reload);
            showState();
        } else {
            page.showNotice(text, true);
        }
    }

    public void setRecommendations(RecommendationDTO value) {
        if (value == null) {
            showError("Server không trả về gợi ý.");
            return;
        }
        interests.setText(value.getInterests() == null ? "" : value.getInterests());
        useHistory.setSelected(value.isUseHistory());
        semantic.setText(LearningUi.wrap(semanticText(value), 900));
        model.clear();
        if (value.getItems() != null) for (RecommendationDTO.Item item : value.getItems()) model.addElement(item);
        if (model.isEmpty()) {
            stateView.showEmpty("Chưa có gợi ý phù hợp.",
                    "Hãy nhập chủ đề quan tâm ở trên, hoặc bật dùng lịch sử xem/tải tài liệu.");
            showState();
        } else {
            cards.show(host, "list");
        }
        updateButtons();
    }

    static String semanticText(RecommendationDTO value) {
        String state = value.getSemanticState();
        String base = RecommendationDTO.SEMANTIC_READY.equals(state)
                ? "Đã kết hợp tìm theo nội dung tương tự (Nexora) với thống kê thư viện."
                : RecommendationDTO.SEMANTIC_PENDING.equals(state)
                ? "Đang tìm thêm tài liệu có nội dung tương tự; danh sách sẽ đầy đủ hơn khi bấm Làm mới."
                : RecommendationDTO.SEMANTIC_UNAVAILABLE.equals(state)
                ? "Tạm thời chỉ gợi ý theo thống kê thư viện (máy AI chưa sẵn sàng)."
                : "Gợi ý theo môn học, chủ đề quan tâm và mức độ được tải trong thư viện.";
        String message = value.getMessage();
        return message == null || message.isBlank() || base.equals(message) ? base : base + " " + message;
    }

    private void showState() {
        cards.show(host, "state");
    }

    // Kiểm thử
    List<String> rows() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) rows.add(model.get(i).getTitle() + " — " + model.get(i).getReasonText());
        return rows;
    }

    String semanticLabel() {
        return semantic.getText().replaceAll("<[^>]+>", "");
    }

    boolean historyChecked() {
        return useHistory.isSelected();
    }

    String interestsText() {
        return interests.getText();
    }

    void setInterests(String text, boolean history) {
        interests.setText(text);
        useHistory.setSelected(history);
    }

    void save() {
        savePreferences();
    }

    private static final class Renderer extends JPanel implements ListCellRenderer<RecommendationDTO.Item> {
        private final JLabel name = new JLabel();
        private final JLabel sub = new JLabel();
        private final JLabel reason = new JLabel();

        Renderer() {
            super(new BorderLayout(10, 2));
            setBorder(new EmptyBorder(9, 10, 9, 10));
            name.setFont(MainTheme.font(Font.BOLD, 14));
            name.setForeground(MainTheme.TEXT);
            sub.setFont(MainTheme.font(Font.PLAIN, 12));
            sub.setForeground(MainTheme.MUTED);
            reason.setFont(MainTheme.font(Font.BOLD, 12));
            reason.setForeground(MainTheme.TEAL_DARK);
            JPanel text = new JPanel(new GridLayout(3, 1, 0, 2));
            text.setOpaque(false);
            text.add(name);
            text.add(sub);
            text.add(reason);
            add(text, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends RecommendationDTO.Item> source,
                                                      RecommendationDTO.Item item, int index, boolean selected,
                                                      boolean focused) {
            name.setText(item.getTitle());
            List<String> parts = new ArrayList<>();
            if (item.getSubject() != null && !item.getSubject().isBlank()) parts.add(item.getSubject());
            if (item.getFileType() != null && !item.getFileType().isBlank()) parts.add(item.getFileType().toUpperCase());
            if (item.getOwnerName() != null && !item.getOwnerName().isBlank()) parts.add(item.getOwnerName());
            parts.add(item.getDownloads() + " lượt tải");
            sub.setText(String.join(" • ", parts));
            reason.setText(item.getReasonText() == null ? " " : item.getReasonText());
            setBackground(selected ? MainTheme.MINT : MainTheme.SURFACE);
            setOpaque(true);
            getAccessibleContext().setAccessibleName(item.getTitle() + ", " + sub.getText() + ", " + reason.getText());
            return this;
        }
    }
}
