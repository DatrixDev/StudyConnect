package com.studyconnect.client.view.moderation;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Biểu mẫu hạn chế quyền: chọn quyền nhóm Người dùng, thời hạn và lý do (bắt buộc). */
public final class RestrictionForm {
    public record Result(String permission, long minutes, String reason) {
    }

    private RestrictionForm() {
    }

    /** null khi người dùng hủy. Hạn chế vô thời hạn chỉ hiện khi có quyền USER_LOCK. */
    public static Result ask(Component parent, String userLabel, boolean canRestrictIndefinitely) {
        List<Permission> permissions = RestrictionDTO.restrictablePermissions();
        JComboBox<String> permission = new JComboBox<>();
        for (Permission item : permissions) permission.addItem(item.getDescription());
        List<Long> minutes = new ArrayList<>();
        JComboBox<String> duration = new JComboBox<>();
        for (Map.Entry<Long, String> entry : RestrictionDTO.DURATIONS.entrySet()) {
            if (entry.getKey() == 0 && !canRestrictIndefinitely) continue;
            minutes.add(entry.getKey());
            duration.addItem(entry.getValue());
        }
        duration.setSelectedItem("1 ngày");
        JTextArea reason = new JTextArea(4, 30);
        reason.setLineWrap(true);
        reason.setWrapStyleWord(true);
        reason.setFont(MainTheme.font(Font.PLAIN, 13));

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(4, 0, 4, 8);
        addRow(form, c, 0, "Người dùng:", new JLabel(userLabel));
        addRow(form, c, 1, "Quyền bị hạn chế:", permission);
        addRow(form, c, 2, "Thời hạn:", duration);
        c.anchor = GridBagConstraints.NORTHWEST;
        addRow(form, c, 3, "Lý do (bắt buộc):", new JScrollPane(reason));
        JLabel hint = new JLabel("<html>Người dùng nhận thông báo kèm lý do; quyền tự khôi phục khi hết hạn."
                + (canRestrictIndefinitely ? "" : "<br>Hạn chế vô thời hạn cần quyền khóa tài khoản.") + "</html>");
        hint.setFont(MainTheme.font(Font.PLAIN, 12));
        hint.setForeground(MainTheme.MUTED);
        c.gridx = 1;
        c.gridy = 4;
        form.add(hint, c);

        while (true) {
            int choice = JOptionPane.showConfirmDialog(parent, form, "Hạn chế quyền", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return null;
            if (reason.getText().isBlank()) {
                JOptionPane.showMessageDialog(parent, "Cần nhập lý do hạn chế.", "Hạn chế quyền",
                        JOptionPane.WARNING_MESSAGE);
                continue;
            }
            return new Result(permissions.get(Math.max(0, permission.getSelectedIndex())).name(),
                    minutes.get(Math.max(0, duration.getSelectedIndex())), reason.getText().trim());
        }
    }

    private static void addRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field) {
        c.gridx = 0;
        c.gridy = row;
        JLabel text = new JLabel(label);
        text.setFont(MainTheme.font(Font.PLAIN, 13));
        form.add(text, c);
        c.gridx = 1;
        form.add(field, c);
    }
}
