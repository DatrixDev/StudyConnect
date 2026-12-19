package com.studyconnect.client.view.profile;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.ChangePasswordDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.Arrays;
import java.util.function.Consumer;


public class ChangePasswordDialog extends JDialog {
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int MAX_PASSWORD_LENGTH = 256;

    private final JPasswordField currentField = new JPasswordField(26);
    private final JPasswordField newField = new JPasswordField(26);
    private final JPasswordField confirmField = new JPasswordField(26);
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton saveButton = MainTheme.textButton("Đổi mật khẩu", true);
    private Consumer<ChangePasswordDTO> saveListener;

    public ChangePasswordDialog(Window owner) {
        super(owner, "Đổi mật khẩu", ModalityType.APPLICATION_MODAL);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(20, 22, 6, 22));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;

        int row = 0;
        row = addField(form, c, row, "Mật khẩu hiện tại", currentField);
        row = addField(form, c, row, "Mật khẩu mới (ít nhất 6 ký tự)", newField);
        row = addField(form, c, row, "Nhập lại mật khẩu mới", confirmField);

        JLabel note = new JLabel("<html><div style='width:300px'>Sau khi đổi, các thiết bị khác đang đăng nhập "
                + "tài khoản này sẽ bị đăng xuất.</div></html>");
        note.setFont(MainTheme.font(Font.PLAIN, 11));
        note.setForeground(MainTheme.MUTED);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 8, 0);
        form.add(note, c);
        c.gridy = row;
        statusLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        form.add(statusLabel, c);

        JButton cancel = MainTheme.textButton("Hủy", false);
        cancel.addActionListener(event -> dispose());
        saveButton.addActionListener(event -> submit());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setBackground(Color.WHITE);
        buttons.setBorder(new EmptyBorder(4, 22, 18, 22));
        buttons.add(cancel);
        buttons.add(saveButton);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(saveButton);
        pack();
        setMinimumSize(new Dimension(400, getHeight()));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private int addField(JPanel form, GridBagConstraints c, int row, String text, JPasswordField field) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.BOLD, 12));
        label.setForeground(MainTheme.NAVY);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 4, 0);
        form.add(label, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 12, 0);
        form.add(field, c);
        return row;
    }

    private void submit() {
        char[] current = currentField.getPassword();
        char[] next = newField.getPassword();
        char[] confirm = confirmField.getPassword();
        try {
            if (current.length == 0 || next.length == 0 || confirm.length == 0) {
                showError("Vui lòng nhập đầy đủ các ô mật khẩu.");
                return;
            }
            if (next.length < MIN_PASSWORD_LENGTH) {
                showError("Mật khẩu mới phải có ít nhất " + MIN_PASSWORD_LENGTH + " ký tự.");
                return;
            }
            if (next.length > MAX_PASSWORD_LENGTH) {
                showError("Mật khẩu không được vượt quá " + MAX_PASSWORD_LENGTH + " ký tự.");
                return;
            }
            if (!Arrays.equals(next, confirm)) {
                showError("Mật khẩu xác nhận không khớp.");
                return;
            }
            if (Arrays.equals(current, next)) {
                showError("Mật khẩu mới phải khác mật khẩu hiện tại.");
                return;
            }
            if (saveListener != null) {
                saveListener.accept(new ChangePasswordDTO(new String(current), new String(next)));
            }
        } finally {
            Arrays.fill(current, '\0');
            Arrays.fill(next, '\0');
            Arrays.fill(confirm, '\0');
        }
    }

    public void setSaveListener(Consumer<ChangePasswordDTO> listener) {
        this.saveListener = listener;
    }

    public void setSaving(boolean saving) {
        currentField.setEnabled(!saving);
        newField.setEnabled(!saving);
        confirmField.setEnabled(!saving);
        saveButton.setEnabled(!saving);
        saveButton.setText(saving ? "Đang đổi..." : "Đổi mật khẩu");
        if (saving) {
            statusLabel.setForeground(MainTheme.MUTED);
            statusLabel.setText("Đang đổi mật khẩu...");
        }
    }

    public void showError(String message) {
        statusLabel.setForeground(MainTheme.DANGER);
        statusLabel.setText(message == null || message.isBlank() ? "Không thể đổi mật khẩu." : message);
    }
}
