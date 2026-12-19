package com.studyconnect.client.view.study;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;


public class StudyGroupEditDialog extends JDialog {
    private static final String[] TYPES = {StudyGroupDTO.TYPE_SUBJECT, StudyGroupDTO.TYPE_CLASS, StudyGroupDTO.TYPE_TOPIC};
    private static final String[] POLICIES = {StudyGroupDTO.JOIN_APPROVAL, StudyGroupDTO.JOIN_OPEN, StudyGroupDTO.JOIN_INVITE_ONLY};

    private final StudyGroupDTO editing;
    private final JComboBox<Object> chatBox = new JComboBox<>();
    private final JTextField nameField = new JTextField(30);
    private final JTextField subjectField = new JTextField(30);
    private final JComboBox<String> typeBox = new JComboBox<>(new String[]{"Môn học", "Lớp học", "Chủ đề"});
    private final JComboBox<String> visibilityBox = new JComboBox<>(new String[]{
            "Công khai — ai cũng tìm thấy", "Riêng tư — chỉ thành viên và người được mời thấy"});
    private final JComboBox<String> policyBox = new JComboBox<>(new String[]{
            "Cần quản lý nhóm duyệt", "Tham gia tự do", "Chỉ qua lời mời"});
    private final JTextArea descriptionArea = new JTextArea(4, 30);
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton confirmButton;
    private final String requestId = java.util.UUID.randomUUID().toString();
    private Consumer<StudyGroupCommandDTO> confirmListener;

    private StudyGroupEditDialog(Window owner, StudyGroupDTO editing, List<ConversationDTO> ownedChats, int maxNameLength) {
        super(owner, editing == null ? "Tạo nhóm học tập" : "Chỉnh sửa nhóm học tập", ModalityType.APPLICATION_MODAL);
        this.editing = editing;
        confirmButton = MainTheme.textButton(editing == null ? "Tạo nhóm" : "Lưu thay đổi", true);
        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(16, 20, 8, 20));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.insets = new Insets(4, 0, 4, 0);

        if (editing == null) {
            chatBox.addItem("Tạo hội thoại nhóm mới cho nhóm học tập");
            if (ownedChats != null) for (ConversationDTO chat : ownedChats) chatBox.addItem(new ChatChoice(chat));
            chatBox.addActionListener(event -> nameField.setEnabled(chatBox.getSelectedIndex() == 0));
            addRow(form, c, "Hội thoại nhóm (mục Tin nhắn)", chatBox);
        }
        nameField.setDocument(new LimitedDocument(maxNameLength));
        addRow(form, c, "Tên nhóm", nameField);
        subjectField.setDocument(new LimitedDocument(100));
        addRow(form, c, "Môn học / lớp / chủ đề", subjectField);
        addRow(form, c, "Loại nhóm", typeBox);
        addRow(form, c, "Hiển thị", visibilityBox);
        addRow(form, c, "Cách tham gia", policyBox);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setDocument(new LimitedDocument(1000));
        JScrollPane descriptionScroll = new JScrollPane(descriptionArea);
        addRow(form, c, "Mô tả (không bắt buộc)", descriptionScroll);
        visibilityBox.addActionListener(event -> syncPolicy());

        if (editing != null) {
            nameField.setText(editing.getName());
            subjectField.setText(editing.getSubject());
            typeBox.setSelectedIndex(indexOf(TYPES, editing.getGroupType()));
            visibilityBox.setSelectedIndex(editing.isPrivate() ? 1 : 0);
            policyBox.setSelectedIndex(indexOf(POLICIES, editing.getJoinPolicy()));
            descriptionArea.setText(editing.getDescription() == null ? "" : editing.getDescription());
        }
        syncPolicy();

        statusLabel.setForeground(MainTheme.DANGER);
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBackground(Color.WHITE);
        buttons.setBorder(new EmptyBorder(6, 20, 14, 20));
        buttons.add(statusLabel, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        JButton cancel = MainTheme.textButton("Hủy", false);
        cancel.addActionListener(event -> dispose());
        confirmButton.addActionListener(event -> submit());
        right.add(cancel);
        right.add(confirmButton);
        buttons.add(right, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(confirmButton);
        pack();
        setMinimumSize(new Dimension(520, getHeight()));
        setLocationRelativeTo(owner);
    }

    public static StudyGroupEditDialog forCreate(Window owner, List<ConversationDTO> ownedChats, int maxNameLength) {
        return new StudyGroupEditDialog(owner, null, ownedChats, maxNameLength);
    }

    public static StudyGroupEditDialog forEdit(Window owner, StudyGroupDTO group, int maxNameLength) {
        return new StudyGroupEditDialog(owner, group, List.of(), maxNameLength);
    }

    public void setConfirmListener(Consumer<StudyGroupCommandDTO> listener) {
        this.confirmListener = listener;
    }

    private void syncPolicy() {
        boolean privateGroup = visibilityBox.getSelectedIndex() == 1;
        if (privateGroup) policyBox.setSelectedIndex(2);
        policyBox.setEnabled(!privateGroup);
    }

    private void submit() {
        boolean linking = editing == null && chatBox.getSelectedItem() instanceof ChatChoice;
        String name = nameField.getText().trim();
        if (!linking && name.isEmpty()) {
            showError("Hãy nhập tên nhóm.");
            return;
        }
        if (subjectField.getText().isBlank()) {
            showError("Hãy nhập môn học, lớp hoặc chủ đề.");
            return;
        }
        if (confirmListener == null) return;
        confirmListener.accept(buildCommand());
    }

    
    StudyGroupCommandDTO buildCommand() {
        StudyGroupCommandDTO command = editing == null ? new StudyGroupCommandDTO()
                : StudyGroupCommandDTO.forGroup(editing.getId());
        if (editing == null) {
            if (chatBox.getSelectedItem() instanceof ChatChoice choice) {
                command.setChatGroupId(choice.chat.getGroupId());
            } else {
                command.setRequestId(requestId);
            }
        }
        command.setName(nameField.getText().trim());
        command.setSubject(subjectField.getText().trim());
        command.setGroupType(TYPES[Math.max(0, typeBox.getSelectedIndex())]);
        command.setVisibility(visibilityBox.getSelectedIndex() == 1 ? StudyGroupDTO.PRIVATE : StudyGroupDTO.PUBLIC);
        command.setJoinPolicy(POLICIES[Math.max(0, policyBox.getSelectedIndex())]);
        command.setDescription(descriptionArea.getText().strip());
        return command;
    }

    public void setBusy(boolean busy) {
        confirmButton.setEnabled(!busy);
        statusLabel.setForeground(MainTheme.MUTED);
        statusLabel.setText(busy ? "Đang lưu..." : " ");
    }

    public void showError(String message) {
        statusLabel.setForeground(MainTheme.DANGER);
        statusLabel.setText("<html>" + StudyGroupsPanel.escape(message) + "</html>");
        confirmButton.setEnabled(true);
    }

    void fillForTest(String name, String subject, boolean privateGroup) {
        nameField.setText(name);
        subjectField.setText(subject);
        visibilityBox.setSelectedIndex(privateGroup ? 1 : 0);
    }

    private static int indexOf(String[] values, String value) {
        for (int index = 0; index < values.length; index++) if (values[index].equals(value)) return index;
        return 0;
    }

    private static void addRow(JPanel form, GridBagConstraints c, String label, JComponent field) {
        JLabel text = new JLabel(label);
        text.setFont(MainTheme.font(Font.BOLD, 13));
        text.setForeground(MainTheme.TEXT);
        text.setLabelFor(field);
        field.getAccessibleContext().setAccessibleName(label);
        form.add(text, c);
        c.gridy++;
        form.add(field, c);
        c.gridy++;
    }

    private record ChatChoice(ConversationDTO chat) {
        @Override
        public String toString() {
            return "Liên kết nhóm chat “" + chat.getGroupName() + "” (" + chat.getMemberCount() + " thành viên)";
        }
    }

    
    private static final class LimitedDocument extends javax.swing.text.PlainDocument {
        private final int max;

        LimitedDocument(int max) {
            this.max = max;
        }

        @Override
        public void insertString(int offset, String text, javax.swing.text.AttributeSet attributes)
                throws javax.swing.text.BadLocationException {
            if (text == null) return;
            int allowed = max - getLength();
            if (allowed <= 0) return;
            super.insertString(offset, text.length() > allowed ? text.substring(0, allowed) : text, attributes);
        }
    }
}
