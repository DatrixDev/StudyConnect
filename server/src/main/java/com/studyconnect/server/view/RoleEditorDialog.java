package com.studyconnect.server.view;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.RbacDAO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Hộp thoại tạo hoặc sửa vai trò. Kiểm tra quyền thật sự nằm ở RoleManagementService. */
public final class RoleEditorDialog {
    public record Result(String code, String name, String description, int rankLevel, boolean active,
                         Set<Permission> permissions) {
    }

    private RoleEditorDialog() {
    }

    /**
     * @param existing  null khi tạo vai trò mới
     * @param grantable các quyền người đang thao tác được phép cấp; quyền khác bị khóa chọn
     * @param maxRank   cấp cao nhất được đặt cho vai trò (nhỏ hơn cấp của người thao tác)
     * @return null khi hủy
     */
    public static Result show(Component parent, RbacDAO.RoleRow existing, Set<Permission> grantable, int maxRank) {
        boolean creating = existing == null;
        boolean system = !creating && existing.system();
        JTextField code = new JTextField(creating ? "" : existing.code(), 24);
        code.setEditable(creating);
        code.setToolTipText("3-50 ký tự A-Z, 0-9, _; bắt đầu bằng chữ");
        JTextField name = new JTextField(creating ? "" : existing.name(), 24);
        JTextArea description = new JTextArea(creating ? "" : nullToEmpty(existing.description()), 3, 24);
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        int upper = Math.max(1, Math.min(99, maxRank));
        int initialRank = creating ? Math.min(20, upper) : existing.rankLevel();
        JSpinner rank = new JSpinner(new SpinnerNumberModel(Math.max(1, Math.min(initialRank, system ? 100 : upper)),
                1, system ? 100 : upper, 1));
        rank.setEnabled(!system);
        JCheckBox active = new JCheckBox("Đang hoạt động", creating || existing.active());
        active.setEnabled(!system);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(3, 0, 3, 10);
        c.fill = GridBagConstraints.HORIZONTAL;
        addRow(form, c, "Mã vai trò", code);
        addRow(form, c, "Tên hiển thị", name);
        addRow(form, c, "Mô tả", new JScrollPane(description));
        addRow(form, c, "Cấp (1-" + (system ? 100 : upper) + ")", rank);
        addRow(form, c, "", active);
        if (system) {
            c.gridx = 0;
            c.gridwidth = 2;
            c.gridy++;
            JLabel note = new JLabel("Vai trò hệ thống: không đổi cấp hoặc vô hiệu hóa được.");
            note.setForeground(ServerTheme.MUTED);
            form.add(note, c);
        }

        Map<Permission, JCheckBox> boxes = new EnumMap<>(Permission.class);
        JPanel permissionList = new JPanel();
        permissionList.setLayout(new BoxLayout(permissionList, BoxLayout.Y_AXIS));
        for (Permission.Category category : Permission.Category.values()) {
            JLabel header = new JLabel(category.getLabel());
            header.setFont(ServerTheme.font(Font.BOLD, 13));
            header.setForeground(ServerTheme.NAVY);
            header.setBorder(new EmptyBorder(8, 0, 2, 0));
            permissionList.add(header);
            for (Permission permission : Permission.values()) {
                if (permission.getCategory() != category) continue;
                JCheckBox box = new JCheckBox(permission.getDescription() + "  (" + permission.name() + ")",
                        !creating && existing.permissions().contains(permission));
                boolean allowed = grantable.contains(permission);
                box.setEnabled(allowed);
                if (!allowed) box.setToolTipText("Bạn không có quyền này nên không thể cấp hoặc bỏ.");
                boxes.put(permission, box);
                permissionList.add(box);
            }
        }
        JScrollPane permissionScroll = new JScrollPane(permissionList);
        permissionScroll.setPreferredSize(new Dimension(520, 320));
        permissionScroll.getVerticalScrollBar().setUnitIncrement(16);

        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.add(form, BorderLayout.NORTH);
        panel.add(permissionScroll, BorderLayout.CENTER);

        String title = creating ? "Tạo vai trò" : "Sửa vai trò " + existing.code();
        while (true) {
            int choice = JOptionPane.showConfirmDialog(parent, panel, title, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return null;
            String codeValue = code.getText().trim().toUpperCase(java.util.Locale.ROOT);
            String nameValue = name.getText().trim();
            if (creating && !codeValue.matches("[A-Z][A-Z0-9_]{2,49}")) {
                JOptionPane.showMessageDialog(parent, "Mã vai trò gồm 3-50 ký tự A-Z, 0-9, _ và bắt đầu bằng chữ.",
                        title, JOptionPane.WARNING_MESSAGE);
                continue;
            }
            if (nameValue.isEmpty() || nameValue.length() > 100) {
                JOptionPane.showMessageDialog(parent, "Tên vai trò không được để trống và tối đa 100 ký tự.",
                        title, JOptionPane.WARNING_MESSAGE);
                continue;
            }
            Set<Permission> selected = EnumSet.noneOf(Permission.class);
            boxes.forEach((permission, box) -> {
                if (box.isSelected()) selected.add(permission);
            });
            return new Result(codeValue, nameValue, description.getText().trim(), (Integer) rank.getValue(),
                    active.isSelected(), selected);
        }
    }

    private static void addRow(JPanel form, GridBagConstraints c, String label, JComponent field) {
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        form.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        form.add(field, c);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
