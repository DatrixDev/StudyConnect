package com.studyconnect.client.view.document;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.util.DocumentFormats;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.util.List;
import java.util.UUID;


public final class DocumentEditDialog extends JDialog {
    
    public record GroupChoice(long id, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    
    public record Upload(File file, DocumentCommandDTO meta) {
    }

    private final boolean upload;
    private final long maxBytes;
    private final JLabel fileLabel = new JLabel("Chưa chọn tệp");
    private final JTextField titleField = new JTextField(32);
    private final JTextArea descriptionArea = new JTextArea(4, 32);
    private final JTextField subjectField = new JTextField(32);
    private final JRadioButton publicButton = new JRadioButton("Công khai (mọi người dùng StudyConnect)");
    private final JRadioButton groupButton = new JRadioButton("Chỉ thành viên nhóm học tập:");
    private final JComboBox<GroupChoice> groupBox = new JComboBox<>();
    private final JLabel errorLabel = new JLabel(" ");
    private File file;
    private DocumentCommandDTO result;

    private DocumentEditDialog(Window owner, boolean upload, long maxBytes, List<GroupChoice> groups, long fixedGroupId) {
        super(owner, upload ? "Tải tài liệu lên" : "Sửa thông tin tài liệu", ModalityType.APPLICATION_MODAL);
        this.upload = upload;
        this.maxBytes = maxBytes;
        for (GroupChoice group : groups) groupBox.addItem(group);
        ButtonGroup visibility = new ButtonGroup();
        visibility.add(publicButton);
        visibility.add(groupButton);
        publicButton.setOpaque(false);
        groupButton.setOpaque(false);
        publicButton.addActionListener(event -> groupBox.setEnabled(false));
        groupButton.addActionListener(event -> groupBox.setEnabled(true));
        if (fixedGroupId > 0) {

            selectGroup(fixedGroupId);
            groupButton.setSelected(true);
            publicButton.setEnabled(false);
            groupButton.setEnabled(false);
            groupBox.setEnabled(false);
        } else {
            publicButton.setSelected(true);
            groupBox.setEnabled(false);
            groupButton.setEnabled(!groups.isEmpty());
            if (groups.isEmpty()) groupButton.setToolTipText("Bạn chưa tham gia nhóm học tập nào");
        }
        setContentPane(createContent());
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    
    public static Upload showUpload(Window owner, long maxBytes, List<GroupChoice> groups, long fixedGroupId) {
        DocumentEditDialog dialog = new DocumentEditDialog(owner, true, maxBytes, groups, fixedGroupId);
        dialog.setVisible(true);
        if (dialog.result == null) return null;
        dialog.result.setRequestId(UUID.randomUUID().toString());
        return new Upload(dialog.file, dialog.result);
    }

    
    public static DocumentCommandDTO showEdit(Window owner, DocumentDTO document, List<GroupChoice> groups) {
        DocumentEditDialog dialog = new DocumentEditDialog(owner, false, 0, groups, 0);
        dialog.titleField.setText(document.getTitle());
        dialog.descriptionArea.setText(document.getDescription() == null ? "" : document.getDescription());
        dialog.subjectField.setText(document.getSubject() == null ? "" : document.getSubject());
        if (document.isGroupDocument()) {
            if (!dialog.selectGroup(document.getStudyGroupId())) {
                dialog.groupBox.addItem(new GroupChoice(document.getStudyGroupId(), DocumentLibraryPanel.shareLabel(document)));
                dialog.selectGroup(document.getStudyGroupId());
            }
            dialog.groupButton.setEnabled(true);
            dialog.groupButton.setSelected(true);
            dialog.groupBox.setEnabled(true);
        }
        dialog.setVisible(true);
        if (dialog.result == null) return null;
        dialog.result.setDocumentId(document.getId());
        return dialog.result;
    }

    private boolean selectGroup(long id) {
        for (int i = 0; i < groupBox.getItemCount(); i++) {
            if (groupBox.getItemAt(i).id() == id) {
                groupBox.setSelectedIndex(i);
                return true;
            }
        }
        return false;
    }

    private JComponent createContent() {
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(new EmptyBorder(16, 18, 14, 18));
        content.setBackground(Color.WHITE);
        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints label = new GridBagConstraints();
        label.gridx = 0;
        label.anchor = GridBagConstraints.NORTHWEST;
        label.insets = new Insets(6, 0, 6, 12);
        GridBagConstraints field = new GridBagConstraints();
        field.gridx = 1;
        field.weightx = 1;
        field.fill = GridBagConstraints.HORIZONTAL;
        field.insets = new Insets(4, 0, 4, 0);
        int row = 0;
        if (upload) {
            JButton choose = MainTheme.textButton("Chọn tệp...", false);
            choose.addActionListener(event -> chooseFile());
            JPanel fileRow = new JPanel(new BorderLayout(8, 0));
            fileRow.setOpaque(false);
            fileRow.add(fileLabel, BorderLayout.CENTER);
            fileRow.add(choose, BorderLayout.EAST);
            addRow(form, label, field, row++, "Tệp *", fileRow);
            JLabel hint = new JLabel("<html>Định dạng: " + String.join(", ", DocumentFormats.extensions())
                    + (maxBytes > 0 ? "<br>Dung lượng tối đa " + DocumentFormats.formatSize(maxBytes) : "") + "</html>");
            hint.setForeground(MainTheme.MUTED);
            hint.setFont(MainTheme.font(Font.PLAIN, 12));
            addRow(form, label, field, row++, "", hint);
        }
        addRow(form, label, field, row++, "Tiêu đề *", titleField);
        addRow(form, label, field, row++, "Môn học/Chủ đề *", subjectField);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        addRow(form, label, field, row++, "Mô tả", new JScrollPane(descriptionArea));
        JPanel share = new JPanel(new GridLayout(3, 1, 0, 2));
        share.setOpaque(false);
        share.add(publicButton);
        share.add(groupButton);
        share.add(groupBox);
        addRow(form, label, field, row, "Chia sẻ", share);
        content.add(form, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.setOpaque(false);
        errorLabel.setForeground(MainTheme.DANGER);
        bottom.add(errorLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        JButton cancel = MainTheme.textButton("Hủy", false);
        cancel.addActionListener(event -> dispose());
        JButton ok = MainTheme.textButton(upload ? "Tải lên" : "Lưu", true);
        ok.addActionListener(event -> submit());
        buttons.add(cancel);
        buttons.add(ok);
        bottom.add(buttons, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(event -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        return content;
    }

    private static void addRow(JPanel form, GridBagConstraints label, GridBagConstraints field, int row,
                               String text, JComponent component) {
        label.gridy = row;
        field.gridy = row;
        JLabel name = new JLabel(text);
        name.setFont(MainTheme.font(Font.BOLD, 13));
        form.add(name, label);
        form.add(component, field);
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn tài liệu");
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("Tài liệu được hỗ trợ",
                DocumentFormats.extensions().toArray(String[]::new)));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File chosen = chooser.getSelectedFile();
        String error = validateFile(chosen, maxBytes);
        if (error != null) {
            errorLabel.setText(error);
            return;
        }
        file = chosen;
        fileLabel.setText(chosen.getName() + " (" + DocumentFormats.formatSize(chosen.length()) + ")");
        errorLabel.setText(" ");
        if (titleField.getText().isBlank()) {
            String name = chosen.getName();
            int dot = name.lastIndexOf('.');
            titleField.setText(dot > 0 ? name.substring(0, dot) : name);
        }
    }

    private void submit() {
        GroupChoice group = groupButton.isSelected() ? (GroupChoice) groupBox.getSelectedItem() : null;
        String error = validateFields(titleField.getText(), descriptionArea.getText(), subjectField.getText(),
                groupButton.isSelected(), group);
        if (error == null && upload) error = file == null ? "Hãy chọn tệp cần tải lên" : validateFile(file, maxBytes);
        if (error != null) {
            errorLabel.setText(error);
            return;
        }
        DocumentCommandDTO command = new DocumentCommandDTO();
        command.setTitle(titleField.getText().trim());
        command.setDescription(descriptionArea.getText().isBlank() ? null : descriptionArea.getText().trim());
        command.setSubject(subjectField.getText().trim());
        command.setVisibility(group == null ? DocumentDTO.PUBLIC : DocumentDTO.STUDY_GROUP);
        command.setStudyGroupId(group == null ? 0 : group.id());
        result = command;
        dispose();
    }

    
    public static String validateFields(String title, String description, String subject, boolean toGroup,
                                        GroupChoice group) {
        if (title == null || title.isBlank()) return "Tiêu đề không được để trống";
        if (title.trim().length() > DocumentFormats.MAX_TITLE_LENGTH) {
            return "Tiêu đề tối đa " + DocumentFormats.MAX_TITLE_LENGTH + " ký tự";
        }
        if (subject == null || subject.isBlank()) return "Hãy nhập môn học/chủ đề";
        if (subject.trim().length() > DocumentFormats.MAX_SUBJECT_LENGTH) {
            return "Môn học tối đa " + DocumentFormats.MAX_SUBJECT_LENGTH + " ký tự";
        }
        if (description != null && description.trim().length() > DocumentFormats.MAX_DESCRIPTION_LENGTH) {
            return "Mô tả tối đa " + DocumentFormats.MAX_DESCRIPTION_LENGTH + " ký tự";
        }
        if (toGroup && group == null) return "Hãy chọn nhóm học tập để chia sẻ";
        return null;
    }

    
    public static String validateFile(File file, long maxBytes) {
        if (file == null || !file.isFile()) return "Tệp không tồn tại";
        try {
            DocumentFormats.sanitizeFileName(file.getName());
        } catch (IllegalArgumentException exception) {
            return exception.getMessage();
        }
        if (file.length() <= 0) return "Tệp không có dữ liệu";
        if (maxBytes > 0 && file.length() > maxBytes) {
            return "Tệp vượt quá giới hạn " + DocumentFormats.formatSize(maxBytes);
        }
        return null;
    }
}
