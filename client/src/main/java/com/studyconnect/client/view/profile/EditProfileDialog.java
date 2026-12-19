package com.studyconnect.client.view.profile;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.UpdateProfileDTO;
import com.studyconnect.common.dto.UserDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;


public class EditProfileDialog extends JDialog {
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$");

    private final JTextField fullNameField = new JTextField(28);
    private final JTextField emailField = new JTextField(28);
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton saveButton = MainTheme.textButton("Lưu", true);
    private Consumer<UpdateProfileDTO> saveListener;

    public EditProfileDialog(Window owner, UserDTO user) {
        super(owner, "Chỉnh sửa hồ sơ", ModalityType.APPLICATION_MODAL);

        fullNameField.setText(user == null || user.getFullName() == null ? "" : user.getFullName());
        emailField.setText(user == null || user.getEmail() == null ? "" : user.getEmail());

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(20, 22, 6, 22));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;

        int row = 0;
        if (user != null && user.getUsername() != null) {
            c.gridy = row++;
            JLabel account = new JLabel("Tên đăng nhập: @" + user.getUsername());
            account.setFont(MainTheme.font(Font.PLAIN, 12));
            account.setForeground(MainTheme.MUTED);
            c.insets = new Insets(0, 0, 12, 0);
            form.add(account, c);
        }
        c.gridy = row++;
        c.insets = new Insets(0, 0, 4, 0);
        form.add(label("Họ và tên"), c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 12, 0);
        form.add(fullNameField, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 4, 0);
        form.add(label("Email"), c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 10, 0);
        form.add(emailField, c);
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
        setMinimumSize(new Dimension(420, getHeight()));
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
        String fullName = fullNameField.getText().trim();
        String email = emailField.getText().trim();
        if (fullName.isEmpty()) {
            showError("Họ tên không được để trống.");
            return;
        }
        if (fullName.length() > 100) {
            showError("Họ tên không được vượt quá 100 ký tự.");
            return;
        }
        if (email.isEmpty() || !EMAIL_PATTERN.matcher(email).matches()) {
            showError("Email không hợp lệ.");
            return;
        }
        if (saveListener != null) {
            saveListener.accept(new UpdateProfileDTO(fullName, email));
        }
    }

    public void setSaveListener(Consumer<UpdateProfileDTO> listener) {
        this.saveListener = listener;
    }

    public void setSaving(boolean saving) {
        fullNameField.setEnabled(!saving);
        emailField.setEnabled(!saving);
        saveButton.setEnabled(!saving);
        saveButton.setText(saving ? "Đang lưu..." : "Lưu");
        if (saving) {
            statusLabel.setForeground(MainTheme.MUTED);
            statusLabel.setText("Đang lưu hồ sơ...");
        }
    }

    public void showError(String message) {
        statusLabel.setForeground(MainTheme.DANGER);
        statusLabel.setText(message == null || message.isBlank() ? "Không thể lưu hồ sơ." : message);
    }
}
