package com.studyconnect.client.view.component;

import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.dto.UpdatePostDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.Consumer;


public class PostEditorDialog extends JDialog {
    private static final int MIN_TITLE_LENGTH = 3;
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_CONTENT_LENGTH = 20_000;
    private static final String[] SUBJECTS = {"Chung", "Lập trình", "AI", "Toán", "Tiếng Nhật"};

    private final long postId;
    private final JTextField titleField = new JTextField();
    private final JTextArea contentArea = new JTextArea(9, 40);
    private final JComboBox<String> subjectBox = new JComboBox<>(SUBJECTS);
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton saveButton = MainTheme.textButton("Lưu thay đổi", true);
    private final JButton cancelButton = MainTheme.textButton("Hủy", false);
    private Consumer<UpdatePostDTO> saveListener;

    public PostEditorDialog(Window owner, PostDTO post) {
        super(owner, "Chỉnh sửa bài viết", ModalityType.APPLICATION_MODAL);
        this.postId = post.getId();

        titleField.setText(post.getTitle() == null ? "" : post.getTitle());
        contentArea.setText(post.getContent() == null ? "" : post.getContent());
        subjectBox.setEditable(true);
        subjectBox.setSelectedItem(post.getSubject() == null || post.getSubject().isBlank()
                ? "Chung"
                : post.getSubject().trim());

        titleField.setFont(MainTheme.font(Font.BOLD, 14));
        contentArea.setFont(MainTheme.font(Font.PLAIN, 13));
        contentArea.setLineWrap(true);
        contentArea.setWrapStyleWord(true);
        contentArea.setMargin(new Insets(8, 10, 8, 10));
        subjectBox.setFont(MainTheme.font(Font.PLAIN, 13));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(18, 20, 8, 20));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.anchor = GridBagConstraints.WEST;

        c.gridy = 0;
        form.add(label("Tiêu đề"), c);
        c.gridy = 1;
        c.insets = new Insets(4, 0, 12, 0);
        form.add(titleField, c);
        c.gridy = 2;
        c.insets = new Insets(0, 0, 0, 0);
        form.add(label("Chủ đề"), c);
        c.gridy = 3;
        c.insets = new Insets(4, 0, 12, 0);
        form.add(subjectBox, c);
        c.gridy = 4;
        c.insets = new Insets(0, 0, 0, 0);
        form.add(label("Nội dung"), c);
        c.gridy = 5;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(4, 0, 8, 0);
        JScrollPane contentScroll = new JScrollPane(contentArea);
        contentScroll.setBorder(BorderFactory.createLineBorder(MainTheme.BORDER));
        form.add(contentScroll, c);
        c.gridy = 6;
        c.weighty = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        statusLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        form.add(statusLabel, c);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setBackground(Color.WHITE);
        buttons.setBorder(new EmptyBorder(4, 20, 16, 20));
        buttons.add(cancelButton);
        buttons.add(saveButton);

        cancelButton.addActionListener(event -> dispose());
        saveButton.addActionListener(event -> submit());

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(saveButton);

        setSize(620, 520);
        setMinimumSize(new Dimension(480, 420));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.BOLD, 12));
        label.setForeground(MainTheme.NAVY);
        return label;
    }

    private void submit() {
        String title = titleField.getText().trim();
        String content = contentArea.getText().trim();
        Object selected = subjectBox.getEditor().getItem();
        String subject = selected == null ? "" : selected.toString().trim();

        if (title.length() < MIN_TITLE_LENGTH) {
            showError("Tiêu đề phải có ít nhất " + MIN_TITLE_LENGTH + " ký tự.");
            return;
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            showError("Tiêu đề không được vượt quá " + MAX_TITLE_LENGTH + " ký tự.");
            return;
        }
        if (content.isEmpty()) {
            showError("Nội dung bài viết không được để trống.");
            return;
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            showError("Nội dung bài viết không được vượt quá " + MAX_CONTENT_LENGTH + " ký tự.");
            return;
        }
        if (saveListener != null) {
            saveListener.accept(new UpdatePostDTO(postId, title, content, subject.isEmpty() ? "Chung" : subject));
        }
    }

    public void setSaveListener(Consumer<UpdatePostDTO> listener) {
        this.saveListener = listener;
    }

    public void setSaving(boolean saving) {
        titleField.setEnabled(!saving);
        contentArea.setEnabled(!saving);
        subjectBox.setEnabled(!saving);
        saveButton.setEnabled(!saving);
        saveButton.setText(saving ? "Đang lưu..." : "Lưu thay đổi");
        if (saving) {
            statusLabel.setForeground(MainTheme.MUTED);
            statusLabel.setText("Đang lưu thay đổi...");
        }
    }

    public void showError(String message) {
        statusLabel.setForeground(MainTheme.DANGER);
        statusLabel.setText(message == null || message.isBlank() ? "Không thể lưu bài viết." : message);
    }
}
