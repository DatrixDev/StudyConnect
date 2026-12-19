package com.studyconnect.server.view;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import java.awt.*;
import java.util.Arrays;

/** Hộp thoại nhập tài khoản và mật khẩu quản trị trên GUI Server. */
public final class AdminLoginDialog {
    /** Kết quả; mảng mật khẩu do người nhận xóa trắng sau khi dùng. */
    public record Credentials(String account, char[] password, boolean bootstrap) {
    }

    private AdminLoginDialog() {
    }

    /**
     * @param offerBootstrap hiện nút thiết lập SUPER_ADMIN đầu tiên (chỉ khi hệ thống chưa có SUPER_ADMIN)
     * @return null khi người dùng hủy
     */
    public static Credentials show(Component parent, String title, String message, String error,
                                   boolean offerBootstrap) {
        JTextField account = new JTextField(22);
        JPasswordField password = new JPasswordField(22);
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, 10, 0);
        JLabel intro = new JLabel("<html><div style='width:300px'>" + escape(message) + "</div></html>");
        intro.setFont(ServerTheme.font(Font.PLAIN, 13));
        panel.add(intro, c);
        if (error != null && !error.isBlank()) {
            c.gridy++;
            JLabel errorLabel = new JLabel("<html><div style='width:300px'>" + escape(error) + "</div></html>");
            errorLabel.setForeground(ServerTheme.DANGER);
            errorLabel.setFont(ServerTheme.font(Font.BOLD, 12));
            panel.add(errorLabel, c);
        }
        c.gridwidth = 1;
        c.insets = new Insets(4, 0, 4, 10);
        c.gridy++;
        panel.add(new JLabel("Tài khoản hoặc email"), c);
        c.gridx = 1;
        panel.add(account, c);
        c.gridx = 0;
        c.gridy++;
        panel.add(new JLabel("Mật khẩu"), c);
        c.gridx = 1;
        panel.add(password, c);
        account.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent event) {
                SwingUtilities.invokeLater(account::requestFocusInWindow);
            }

            @Override
            public void ancestorRemoved(AncestorEvent event) {
            }

            @Override
            public void ancestorMoved(AncestorEvent event) {
            }
        });

        Object[] options = offerBootstrap
                ? new Object[]{"Đăng nhập", "Thiết lập SUPER_ADMIN đầu tiên…", "Hủy"}
                : new Object[]{"Đăng nhập", "Hủy"};
        int choice = JOptionPane.showOptionDialog(parent, panel, title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, ServerTheme.icon("shield", 34, ServerTheme.TEAL), options, options[0]);
        char[] secret = password.getPassword();
        password.setText("");
        if (choice == 0) return new Credentials(account.getText().trim(), secret, false);
        if (offerBootstrap && choice == 1) return new Credentials(account.getText().trim(), secret, true);
        Arrays.fill(secret, '\0');
        return null;
    }

    static String escape(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }
}
