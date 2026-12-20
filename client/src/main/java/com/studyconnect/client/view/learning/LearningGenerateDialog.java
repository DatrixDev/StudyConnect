package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.LearningStatusDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hộp thoại tạo bản tóm tắt / đề trắc nghiệm / bộ thẻ: chọn nguồn (tài liệu thư viện, tệp trên máy, chủ đề,
 * cuộc trò chuyện Nexora) và tùy chọn. Chỉ kiểm tra đầu vào cơ bản; Server kiểm tra lại quyền và giới hạn.
 */
final class LearningGenerateDialog extends JDialog {
    static final String SOURCE_PRESET = "preset";
    static final String SOURCE_LIBRARY = "library";
    static final String SOURCE_FILE = "file";
    static final String SOURCE_TOPIC = "topic";
    static final String SOURCE_CHAT = "chat";

    record Result(LearningCommandDTO command, File upload) {
    }

    /** Lựa chọn trong combo: giá trị gửi Server + nhãn hiển thị. */
    record Option(String value, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final String kind;
    private final LearningSourceDTO preset;
    private final LearningPage.Actions actions;
    private final Map<String, JRadioButton> sourceButtons = new LinkedHashMap<>();
    private final CardLayout sourceCards = new CardLayout();
    private final JPanel sourceHost = new JPanel(sourceCards);
    private final JTextField documentQuery = new JTextField();
    private final DefaultListModel<DocumentDTO> documentModel = new DefaultListModel<>();
    private final JList<DocumentDTO> documentList = new JList<>(documentModel);
    private final JLabel documentState = LearningUi.muted(" ");
    private final JLabel fileLabel = LearningUi.muted("Chưa chọn tệp");
    private final JTextField topicField = new JTextField();
    private final JComboBox<AiConversationDTO> conversations = new JComboBox<>();
    private final JLabel conversationState = LearningUi.muted(" ");
    private final JComboBox<Option> modeBox = new JComboBox<>();
    private final JComboBox<Option> languageBox = new JComboBox<>();
    private final JComboBox<Option> difficultyBox = new JComboBox<>();
    private final JComboBox<Option> cardKindBox = new JComboBox<>();
    private final JSpinner countSpinner = new JSpinner();
    private final JTextField scopeField = new JTextField();
    private final JTextField titleField = new JTextField();
    private final JCheckBox pageRange = new JCheckBox("Chỉ dùng một khoảng trang");
    private final JSpinner pageFrom = new JSpinner(new SpinnerNumberModel(1, 1, 100000, 1));
    private final JSpinner pageTo = new JSpinner(new SpinnerNumberModel(10, 1, 100000, 1));
    private final JLabel error = new JLabel(" ");
    private File file;
    private Result result;
    private int searchGeneration;

    LearningGenerateDialog(Window owner, String kind, LearningSourceDTO preset, LearningPage.Actions actions,
                           LearningStatusDTO status) {
        super(owner, titleFor(kind), ModalityType.APPLICATION_MODAL);
        this.kind = kind;
        this.preset = preset;
        this.actions = actions;
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBackground(MainTheme.SURFACE);
        content.setBorder(new EmptyBorder(18, 20, 16, 20));
        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.add(section("Nguồn nội dung", sourcePanel()));
        form.add(Box.createVerticalStrut(12));
        form.add(section("Tùy chọn", optionsPanel()));
        if (status != null && status.getDailyLimit() > 0) {
            form.add(Box.createVerticalStrut(8));
            JLabel quota = LearningUi.muted("Mỗi lần tạo dùng 1 lượt AI (hôm nay đã dùng " + status.getUsedToday() + "/"
                    + status.getDailyLimit() + ").");
            quota.setAlignmentX(LEFT_ALIGNMENT);
            form.add(quota);
        }
        content.add(MainTheme.scrollPane(form), BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout(10, 0));
        south.setOpaque(false);
        error.setFont(MainTheme.font(Font.PLAIN, 12));
        error.setForeground(MainTheme.DANGER);
        south.add(error, BorderLayout.CENTER);
        JPanel buttons = LearningUi.row(FlowLayout.RIGHT, 8);
        JButton cancel = MainTheme.textButton("Hủy", false);
        JButton create = MainTheme.textButton(LearningCommandDTO.KIND_SUMMARY.equals(kind) ? "Tóm tắt" : "Tạo", true);
        cancel.addActionListener(event -> dispose());
        create.addActionListener(event -> submit());
        buttons.add(cancel);
        buttons.add(create);
        south.add(buttons, BorderLayout.EAST);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(create);
        getRootPane().registerKeyboardAction(event -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        selectInitialSource();
        setSize(620, LearningCommandDTO.KIND_SUMMARY.equals(kind) ? 560 : 680);
        setLocationRelativeTo(owner);
    }

    private static String titleFor(String kind) {
        return switch (kind) {
            case LearningCommandDTO.KIND_SUMMARY -> "Tóm tắt tài liệu";
            case LearningCommandDTO.KIND_QUIZ -> "Tạo đề trắc nghiệm";
            default -> "Tạo bộ thẻ ghi nhớ";
        };
    }

    private boolean summary() {
        return LearningCommandDTO.KIND_SUMMARY.equals(kind);
    }

    private static JComponent section(String title, JComponent body) {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        panel.setAlignmentX(LEFT_ALIGNMENT);
        panel.add(LearningUi.title(title, 15), BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    // ------------------------------------------------------------------ nguồn

    private JComponent sourcePanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        JPanel radios = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        radios.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        if (preset != null && preset.getId() != null && !LearningCommandDTO.SOURCE_DOCUMENT.equals(preset.getType())
                && !LearningCommandDTO.SOURCE_CONVERSATION.equals(preset.getType())) {
            addSource(radios, group, SOURCE_PRESET, "Nguồn đã chọn", presetPanel());
        }
        addSource(radios, group, SOURCE_LIBRARY, "Tài liệu thư viện", libraryPanel());
        addSource(radios, group, SOURCE_FILE, "Tệp trên máy", filePanel());
        if (!summary()) {
            addSource(radios, group, SOURCE_TOPIC, "Chủ đề", topicPanel());
            addSource(radios, group, SOURCE_CHAT, "Cuộc trò chuyện Nexora", chatPanel());
        }
        sourceHost.setOpaque(false);
        panel.add(radios, BorderLayout.NORTH);
        panel.add(sourceHost, BorderLayout.CENTER);
        return panel;
    }

    private void addSource(JPanel radios, ButtonGroup group, String key, String label, JComponent editor) {
        JRadioButton button = new JRadioButton(label);
        button.setOpaque(false);
        button.setFont(MainTheme.font(Font.PLAIN, 13));
        button.addActionListener(event -> showSource(key));
        group.add(button);
        radios.add(button);
        sourceButtons.put(key, button);
        sourceHost.add(editor, key);
    }

    private void selectInitialSource() {
        String key = SOURCE_LIBRARY;
        if (preset != null && preset.getId() != null) {
            if (LearningCommandDTO.SOURCE_CONVERSATION.equals(preset.getType()) && sourceButtons.containsKey(SOURCE_CHAT)) {
                key = SOURCE_CHAT;
            } else if (sourceButtons.containsKey(SOURCE_PRESET)) {
                key = SOURCE_PRESET;
            } else if (LearningCommandDTO.SOURCE_DOCUMENT.equals(preset.getType())) {
                DocumentDTO document = new DocumentDTO();
                document.setId(preset.getId());
                document.setTitle(preset.getName());
                documentModel.addElement(document);
                documentList.setSelectedIndex(0);
            }
        }
        sourceButtons.get(key).setSelected(true);
        showSource(key);
    }

    void selectSource(String key) {
        JRadioButton button = sourceButtons.get(key);
        if (button == null) throw new IllegalArgumentException("Nguồn không có trong hộp thoại: " + key);
        button.setSelected(true);
        showSource(key);
    }

    List<String> sources() {
        return new ArrayList<>(sourceButtons.keySet());
    }

    private String selectedSource() {
        for (Map.Entry<String, JRadioButton> entry : sourceButtons.entrySet()) {
            if (entry.getValue().isSelected()) return entry.getKey();
        }
        return SOURCE_LIBRARY;
    }

    private void showSource(String key) {
        sourceCards.show(sourceHost, key);
        boolean pages = SOURCE_LIBRARY.equals(key) || SOURCE_FILE.equals(key) || SOURCE_PRESET.equals(key);
        pageRange.setEnabled(pages);
        if (!pages) pageRange.setSelected(false);
        updatePages();
        if (SOURCE_LIBRARY.equals(key) && documentModel.isEmpty()) searchDocuments();
        if (SOURCE_CHAT.equals(key) && conversations.getItemCount() == 0) loadConversations();
    }

    private JComponent presetPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(LearningUi.muted(LearningUi.wrap(LearningUi.sourceText(preset, null), 520)), BorderLayout.NORTH);
        return panel;
    }

    private JComponent libraryPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        JPanel search = new JPanel(new BorderLayout(6, 0));
        search.setOpaque(false);
        documentQuery.setFont(MainTheme.font(Font.PLAIN, 13));
        documentQuery.putClientProperty("JTextField.placeholderText", "Tìm theo tên tài liệu...");
        documentQuery.addActionListener(event -> searchDocuments());
        JButton find = MainTheme.textButton("Tìm", false);
        find.addActionListener(event -> searchDocuments());
        search.add(documentQuery, BorderLayout.CENTER);
        search.add(find, BorderLayout.EAST);
        documentList.setVisibleRowCount(5);
        documentList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        documentList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focused) {
                DocumentDTO document = (DocumentDTO) value;
                String subject = document.getSubject() == null || document.getSubject().isBlank()
                        ? "" : " — " + document.getSubject();
                return super.getListCellRendererComponent(list, document.getTitle() + subject, index, selected, focused);
            }
        });
        JScrollPane scroll = new JScrollPane(documentList);
        scroll.setPreferredSize(new Dimension(520, 120));
        panel.add(search, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(documentState, BorderLayout.SOUTH);
        return panel;
    }

    private void searchDocuments() {
        if (actions == null) return;
        int generation = ++searchGeneration;
        documentState.setText("Đang tìm tài liệu...");
        actions.searchDocuments(documentQuery.getText().trim(), documents -> {
            if (generation != searchGeneration) return;
            DocumentDTO selected = documentList.getSelectedValue();
            documentModel.clear();
            if (documents != null) {
                for (DocumentDTO document : documents) {
                    if (DocumentDTO.ACTIVE.equals(document.getStatus())) documentModel.addElement(document);
                }
            }
            if (selected != null) {
                for (int i = 0; i < documentModel.size(); i++) {
                    if (documentModel.get(i).getId() == selected.getId()) documentList.setSelectedIndex(i);
                }
            }
            documentState.setText(documentModel.isEmpty() ? "Không tìm thấy tài liệu bạn được xem."
                    : "Chọn một tài liệu (chỉ hiện tài liệu bạn có quyền xem).");
        });
    }

    private JComponent filePanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 6));
        panel.setOpaque(false);
        JButton choose = MainTheme.textButton("Chọn tệp...", false);
        choose.addActionListener(event -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Chọn tệp cho Nexora AI");
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) setFile(chooser.getSelectedFile());
        });
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        top.add(choose, BorderLayout.WEST);
        top.add(fileLabel, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);
        panel.add(LearningUi.muted(LearningUi.wrap("PDF, Word, PowerPoint, Excel, văn bản hoặc ảnh. Tệp chỉ dùng "
                + "cho bạn và được tải lên Server trước khi Nexora đọc. Ảnh/PDF scan cần OCR trên máy AI.", 520)),
                BorderLayout.CENTER);
        return panel;
    }

    void setFile(File value) {
        file = value;
        fileLabel.setText(value == null ? "Chưa chọn tệp" : value.getName());
    }

    private JComponent topicPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        topicField.setFont(MainTheme.font(Font.PLAIN, 13));
        panel.add(topicField, BorderLayout.NORTH);
        panel.add(LearningUi.muted(LearningUi.wrap(LearningCommandDTO.KIND_QUIZ.equals(kind)
                ? "Ví dụ: Đạo hàm và ứng dụng; Lớp trừu tượng trong Java. Nexora soạn câu hỏi từ kiến thức chung."
                : "Ví dụ: Từ vựng chủ đề môi trường; Công thức lượng giác; Vòng lặp trong Python.", 520)),
                BorderLayout.CENTER);
        return panel;
    }

    void setTopic(String topic) {
        topicField.setText(topic);
    }

    private JComponent chatPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        conversations.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focused) {
                String text = value instanceof AiConversationDTO conversation ? conversation.getTitle() : "";
                return super.getListCellRendererComponent(list, text, index, selected, focused);
            }
        });
        if (preset != null && LearningCommandDTO.SOURCE_CONVERSATION.equals(preset.getType()) && preset.getId() != null) {
            AiConversationDTO conversation = new AiConversationDTO();
            conversation.setId(preset.getId());
            conversation.setTitle(preset.getName());
            conversations.addItem(conversation);
        }
        panel.add(conversations, BorderLayout.NORTH);
        panel.add(conversationState, BorderLayout.CENTER);
        return panel;
    }

    private void loadConversations() {
        if (actions == null) return;
        conversationState.setText("Đang tải cuộc trò chuyện...");
        actions.loadConversations(list -> {
            if (list != null) {
                for (AiConversationDTO conversation : list) {
                    boolean exists = false;
                    for (int i = 0; i < conversations.getItemCount(); i++) {
                        if (conversations.getItemAt(i).getId() == conversation.getId()) exists = true;
                    }
                    if (!exists) conversations.addItem(conversation);
                }
            }
            conversationState.setText(conversations.getItemCount() == 0
                    ? "Bạn chưa có cuộc trò chuyện nào với Nexora."
                    : "Nexora dùng các tin nhắn gần nhất của cuộc trò chuyện (chỉ của bạn).");
        });
    }

    // ------------------------------------------------------------------ tùy chọn

    private JComponent optionsPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        int row = 0;
        for (String language : LearningCommandDTO.languages()) {
            languageBox.addItem(new Option(language, LearningCommandDTO.languageLabel(language)));
        }
        if (summary()) {
            for (String mode : LearningCommandDTO.summaryModes()) {
                modeBox.addItem(new Option(mode, LearningCommandDTO.summaryModeLabel(mode)));
            }
            addRow(panel, row++, "Kiểu tóm tắt", modeBox);
            addRow(panel, row++, "Ngôn ngữ", languageBox);
            JLabel note = LearningUi.muted(LearningUi.wrap("Nexora đọc lần lượt toàn bộ tài liệu theo từng phần rồi mới "
                    + "viết bản tóm tắt. Tài liệu rất dài có thể chỉ đọc được một phần; số trang đã đọc luôn được ghi rõ.",
                    520));
            addRow(panel, row, null, note);
            return panel;
        }
        boolean quiz = LearningCommandDTO.KIND_QUIZ.equals(kind);
        countSpinner.setModel(quiz
                ? new SpinnerNumberModel(10, LearningCommandDTO.MIN_QUESTIONS, LearningCommandDTO.MAX_QUESTIONS, 1)
                : new SpinnerNumberModel(15, LearningCommandDTO.MIN_CARDS, LearningCommandDTO.MAX_CARDS, 1));
        addRow(panel, row++, quiz ? "Số câu hỏi" : "Số thẻ", countSpinner);
        for (String difficulty : LearningCommandDTO.difficulties()) {
            difficultyBox.addItem(new Option(difficulty, LearningCommandDTO.difficultyLabel(difficulty)));
        }
        selectValue(difficultyBox, quiz ? LearningCommandDTO.DIFFICULTY_MEDIUM : LearningCommandDTO.DIFFICULTY_MIXED);
        addRow(panel, row++, "Độ khó", difficultyBox);
        if (!quiz) {
            cardKindBox.addItem(new Option(null, "Tự động theo nguồn"));
            for (String cardKind : LearningCommandDTO.cardKinds()) {
                if (LearningCommandDTO.CARDS_DOCUMENT.equals(cardKind) || LearningCommandDTO.CARDS_CONVERSATION.equals(cardKind)) {
                    continue;
                }
                cardKindBox.addItem(new Option(cardKind, LearningCommandDTO.cardKindLabel(cardKind)));
            }
            addRow(panel, row++, "Loại thẻ", cardKindBox);
        }
        scopeField.setFont(MainTheme.font(Font.PLAIN, 13));
        addRow(panel, row++, "Phạm vi (không bắt buộc)", scopeField);
        JPanel pages = LearningUi.row(FlowLayout.LEFT, 6);
        pageRange.setOpaque(false);
        pageRange.addActionListener(event -> updatePages());
        pages.add(pageRange);
        pages.add(new JLabel("từ"));
        pages.add(pageFrom);
        pages.add(new JLabel("đến"));
        pages.add(pageTo);
        addRow(panel, row++, "Trang", pages);
        addRow(panel, row++, "Ngôn ngữ", languageBox);
        titleField.setFont(MainTheme.font(Font.PLAIN, 13));
        addRow(panel, row, quiz ? "Tên đề (không bắt buộc)" : "Tên bộ thẻ (không bắt buộc)", titleField);
        updatePages();
        return panel;
    }

    private void updatePages() {
        pageFrom.setEnabled(pageRange.isEnabled() && pageRange.isSelected());
        pageTo.setEnabled(pageRange.isEnabled() && pageRange.isSelected());
    }

    private static void addRow(JPanel panel, int row, String label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(4, 0, 4, 10);
        c.anchor = GridBagConstraints.WEST;
        if (label != null) {
            c.gridx = 0;
            JLabel text = new JLabel(label);
            text.setFont(MainTheme.font(Font.PLAIN, 13));
            text.setForeground(MainTheme.TEXT);
            panel.add(text, c);
        }
        c.gridx = label == null ? 0 : 1;
        c.gridwidth = label == null ? 2 : 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(field, c);
    }

    private static void selectValue(JComboBox<Option> box, String value) {
        for (int i = 0; i < box.getItemCount(); i++) {
            if (java.util.Objects.equals(box.getItemAt(i).value(), value)) box.setSelectedIndex(i);
        }
    }

    void setMode(String mode) {
        selectValue(modeBox, mode);
    }

    void setCount(int count) {
        countSpinner.setValue(count);
    }

    void setPages(Integer from, Integer to) {
        pageRange.setSelected(from != null || to != null);
        if (from != null) pageFrom.setValue(from);
        if (to != null) pageTo.setValue(to);
        updatePages();
    }

    // ------------------------------------------------------------------ kết quả

    private void submit() {
        try {
            result = build();
            dispose();
        } catch (IllegalArgumentException exception) {
            error.setText(exception.getMessage());
        }
    }

    Result result() {
        return result;
    }

    String errorText() {
        return error.getText();
    }

    /** Tạo lệnh gửi Server từ lựa chọn hiện tại; báo lỗi đầu vào bằng IllegalArgumentException. */
    Result build() {
        LearningCommandDTO command = new LearningCommandDTO();
        File upload = null;
        switch (selectedSource()) {
            case SOURCE_PRESET -> {
                command.setSourceType(preset.getType());
                command.setSourceId(preset.getId());
            }
            case SOURCE_LIBRARY -> {
                DocumentDTO document = documentList.getSelectedValue();
                if (document == null) throw new IllegalArgumentException("Hãy chọn một tài liệu trong thư viện.");
                command.setSourceType(LearningCommandDTO.SOURCE_DOCUMENT);
                command.setSourceId(document.getId());
            }
            case SOURCE_FILE -> {
                if (file == null) throw new IllegalArgumentException("Hãy chọn tệp trên máy.");
                if (!file.isFile()) throw new IllegalArgumentException("Không đọc được tệp đã chọn.");
                upload = file;
                command.setSourceType(LearningCommandDTO.SOURCE_AI_ATTACHMENT);
            }
            case SOURCE_TOPIC -> {
                String topic = topicField.getText().trim();
                if (topic.isEmpty()) throw new IllegalArgumentException("Hãy nhập chủ đề.");
                if (topic.length() > LearningCommandDTO.MAX_TOPIC_LENGTH) {
                    throw new IllegalArgumentException("Chủ đề tối đa " + LearningCommandDTO.MAX_TOPIC_LENGTH + " ký tự.");
                }
                command.setTopic(topic);
            }
            case SOURCE_CHAT -> {
                AiConversationDTO conversation = (AiConversationDTO) conversations.getSelectedItem();
                if (conversation == null) throw new IllegalArgumentException("Hãy chọn cuộc trò chuyện.");
                command.setSourceType(LearningCommandDTO.SOURCE_CONVERSATION);
                command.setSourceId(conversation.getId());
            }
            default -> throw new IllegalArgumentException("Hãy chọn nguồn nội dung.");
        }
        command.setLanguage(((Option) languageBox.getSelectedItem()).value());
        if (summary()) {
            command.setMode(((Option) modeBox.getSelectedItem()).value());
            return new Result(command, upload);
        }
        command.setCount((Integer) countSpinner.getValue());
        command.setDifficulty(((Option) difficultyBox.getSelectedItem()).value());
        if (cardKindBox.getItemCount() > 0) command.setCardKind(((Option) cardKindBox.getSelectedItem()).value());
        String scope = scopeField.getText().trim();
        if (scope.length() > LearningCommandDTO.MAX_SCOPE_LENGTH) {
            throw new IllegalArgumentException("Phạm vi tối đa " + LearningCommandDTO.MAX_SCOPE_LENGTH + " ký tự.");
        }
        if (!scope.isEmpty()) command.setScope(scope);
        String title = titleField.getText().trim();
        if (title.length() > LearningCommandDTO.MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Tên tối đa " + LearningCommandDTO.MAX_TITLE_LENGTH + " ký tự.");
        }
        if (!title.isEmpty()) command.setTitle(title);
        if (pageRange.isEnabled() && pageRange.isSelected()) {
            int from = (Integer) pageFrom.getValue();
            int to = (Integer) pageTo.getValue();
            if (from > to) throw new IllegalArgumentException("Trang bắt đầu phải nhỏ hơn hoặc bằng trang kết thúc.");
            command.setPageFrom(from);
            command.setPageTo(to);
        }
        return new Result(command, upload);
    }
}
