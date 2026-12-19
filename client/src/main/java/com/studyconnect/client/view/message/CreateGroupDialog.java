package com.studyconnect.client.view.message;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.UserDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;


public class CreateGroupDialog extends JDialog {
    public static final int MIN_OTHER_MEMBERS = 2;

    private final boolean createMode;
    private final int maxNameLength;
    private final JTextField nameField = new JTextField(28);
    private final UserPickerPanel picker;
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton confirmButton;
    private BiConsumer<String, List<Long>> confirmListener;
    private String confirmText;
    private String busyText;

    private CreateGroupDialog(Window owner, String title, boolean createMode, String groupName,
                              Set<Long> excludedIds, int maxSelection, int maxNameLength) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        this.createMode = createMode;
        this.maxNameLength = maxNameLength;
        this.picker = new UserPickerPanel(excludedIds, maxSelection);
        this.confirmButton = MainTheme.textButton(createMode ? "Tạo nhóm" : "Thêm vào nhóm", true);

        JPanel form = new JPanel(new BorderLayout(0, 10));
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(18, 22, 6, 22));
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        if (createMode) {
            top.add(label("Tên nhóm"));
            top.add(Box.createVerticalStrut(4));
            nameField.setAlignmentX(Component.LEFT_ALIGNMENT);
            nameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, nameField.getPreferredSize().height));
            nameField.getAccessibleContext().setAccessibleName("Tên nhóm");
            top.add(nameField);
            top.add(Box.createVerticalStrut(12));
            top.add(label("Thành viên (chọn ít nhất " + MIN_OTHER_MEMBERS + " người)"));
        } else {
            JLabel info = new JLabel("Nhóm: " + (groupName == null ? "" : groupName));
            info.setFont(MainTheme.font(Font.PLAIN, 12));
            info.setForeground(MainTheme.MUTED);
            info.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(info);
            top.add(Box.createVerticalStrut(6));
            JLabel policy = new JLabel("<html>Thành viên mới chỉ xem được tin nhắn gửi sau khi được thêm.</html>");
            policy.setFont(MainTheme.font(Font.PLAIN, 12));
            policy.setForeground(MainTheme.MUTED);
            policy.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(policy);
            top.add(Box.createVerticalStrut(10));
            top.add(label("Chọn người cần thêm"));
        }
        form.add(top, BorderLayout.NORTH);
        form.add(picker, BorderLayout.CENTER);
        statusLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        form.add(statusLabel, BorderLayout.SOUTH);

        JButton cancel = MainTheme.textButton("Hủy", false);
        cancel.addActionListener(event -> dispose());
        confirmButton.addActionListener(event -> submit());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setBackground(Color.WHITE);
        buttons.setBorder(new EmptyBorder(4, 22, 18, 22));
        buttons.add(cancel);
        buttons.add(confirmButton);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        pack();
        setMinimumSize(new Dimension(460, Math.max(520, getHeight())));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    
    public static CreateGroupDialog forCreate(Window owner, long currentUserId, int maxMembers, int maxNameLength) {
        return new CreateGroupDialog(owner, "Tạo nhóm chat", true, null, Set.of(currentUserId),
                Math.max(MIN_OTHER_MEMBERS, maxMembers - 1), maxNameLength);
    }

    public static CreateGroupDialog forAddMembers(Window owner, String groupName, Set<Long> currentMemberIds,
                                                  int remainingSlots) {
        return new CreateGroupDialog(owner, "Thêm thành viên", false, groupName, currentMemberIds,
                Math.max(1, remainingSlots), 100);
    }

    
    public static CreateGroupDialog forInvite(Window owner, String groupName, Set<Long> currentMemberIds,
                                              int maxInvites) {
        CreateGroupDialog dialog = new CreateGroupDialog(owner, "Mời vào nhóm học tập", false, groupName,
                currentMemberIds, Math.max(1, maxInvites), 100);
        dialog.confirmText = "Gửi lời mời";
        dialog.busyText = "Đang gửi lời mời...";
        dialog.confirmButton.setText(dialog.confirmText);
        return dialog;
    }

    public void setSearchListener(Consumer<String> listener) {
        picker.setSearchListener(listener);
    }

    public void setConfirmListener(BiConsumer<String, List<Long>> listener) {
        this.confirmListener = listener;
    }

    public void setSearchResults(List<UserDTO> users) {
        picker.setResults(users);
    }

    public void setSearchStatus(String text) {
        picker.setStatus(text);
    }

    
    public void open() {
        SwingUtilities.invokeLater(picker::searchNow);
        setVisible(true);
    }

    private JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.BOLD, 12));
        label.setForeground(MainTheme.NAVY);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private void submit() {
        String name = nameField.getText() == null ? "" : nameField.getText().trim().replaceAll("\\s+", " ");
        List<Long> ids = picker.getSelectedIds();
        if (createMode) {
            if (name.isEmpty()) {
                showError("Hãy nhập tên nhóm.");
                return;
            }
            if (name.length() > maxNameLength) {
                showError("Tên nhóm không được vượt quá " + maxNameLength + " ký tự.");
                return;
            }
            if (ids.size() < MIN_OTHER_MEMBERS) {
                showError("Hãy chọn ít nhất " + MIN_OTHER_MEMBERS + " người.");
                return;
            }
        } else if (ids.isEmpty()) {
            showError("Hãy chọn người cần thêm.");
            return;
        }
        if (confirmListener != null) confirmListener.accept(name, ids);
    }

    public void setBusy(boolean busy) {
        nameField.setEnabled(!busy);
        picker.setEnabled(!busy);
        confirmButton.setEnabled(!busy);
        confirmButton.setText(busy ? "Đang xử lý..." : confirmText != null ? confirmText
                : createMode ? "Tạo nhóm" : "Thêm vào nhóm");
        if (busy) {
            statusLabel.setForeground(MainTheme.MUTED);
            statusLabel.setText(busyText != null ? busyText : createMode ? "Đang tạo nhóm..." : "Đang thêm thành viên...");
        }
    }

    public void showError(String message) {
        statusLabel.setForeground(MainTheme.DANGER);
        statusLabel.setText(message == null || message.isBlank() ? "Đã xảy ra lỗi." : message);
    }
}
