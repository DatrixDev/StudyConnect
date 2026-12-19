package com.studyconnect.server.view;

import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.RbacDAO;

import javax.swing.*;
import java.awt.*;
import java.util.Set;

/** Trang "Vai trò & quyền": danh sách vai trò và các tài khoản đang giữ vai trò quản trị. */
public class RolesPanel extends JPanel {
    private final DataTablePanel<RbacDAO.RoleRow> roles = new DataTablePanel<>(
            new String[]{"Mã", "Tên vai trò", "Cấp", "Loại", "Trạng thái", "Số quyền", "Số người giữ"},
            role -> new Object[]{role.code(), role.name(), role.rankLevel(), role.system() ? "Hệ thống" : "Tùy chỉnh",
                    role.active() ? "Hoạt động" : "Vô hiệu", role.permissions().size(), role.memberCount()},
            role -> role.code() + " " + role.name() + " " + role.description(),
            "Tìm mã hoặc tên vai trò...");
    private final DataTablePanel<RbacDAO.ElevatedUserRow> admins = new DataTablePanel<>(
            new String[]{"User ID", "Tài khoản", "Họ tên", "Trạng thái tài khoản", "Vai trò"},
            user -> new Object[]{user.userId(), user.username(), user.fullName(),
                    "ACTIVE".equals(user.accountStatus()) ? "Hoạt động" : "Bị khóa", String.join(", ", user.roles())},
            user -> user.username() + " " + user.fullName() + " " + String.join(" ", user.roles()),
            "Tìm tài khoản hoặc vai trò...");

    public RolesPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        roles.addFilter("Mọi loại", "Hệ thống", RbacDAO.RoleRow::system);
        roles.addFilter("Mọi loại", "Tùy chỉnh", role -> !role.system());
        roles.addFilter("Mọi trạng thái", "Hoạt động", RbacDAO.RoleRow::active);
        roles.addFilter("Mọi trạng thái", "Vô hiệu", role -> !role.active());
        roles.setEmptyText("Chưa đọc được vai trò. Kiểm tra kết nối database và migration V10.");
        roles.setColumnWidths(150, 220, 60, 100, 110, 90, 110);
        admins.addFilter("Mọi trạng thái", "Hoạt động", user -> "ACTIVE".equals(user.accountStatus()));
        admins.addFilter("Mọi trạng thái", "Bị khóa", user -> !"ACTIVE".equals(user.accountStatus()));
        admins.setEmptyText("Chưa có tài khoản nào giữ vai trò ngoài USER.");

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Vai trò", roles);
        tabs.addTab("Tài khoản quản trị", admins);
        add(tabs, BorderLayout.CENTER);
    }

    public DataTablePanel<RbacDAO.RoleRow> roles() { return roles; }
    public DataTablePanel<RbacDAO.ElevatedUserRow> admins() { return admins; }

    /** Mô tả vai trò kèm danh sách quyền theo nhóm. */
    public static String roleDetail(RbacDAO.RoleRow role) {
        StringBuilder text = new StringBuilder()
                .append("Mã: ").append(role.code())
                .append("\nTên: ").append(role.name())
                .append("\nCấp: ").append(role.rankLevel())
                .append("\nLoại: ").append(role.system() ? "Vai trò hệ thống" : "Vai trò tùy chỉnh")
                .append("\nTrạng thái: ").append(role.active() ? "Hoạt động" : "Vô hiệu")
                .append("\nSố người giữ: ").append(role.memberCount());
        if (role.description() != null && !role.description().isBlank()) {
            text.append("\nMô tả: ").append(role.description());
        }
        text.append("\n\nQuyền (").append(role.permissions().size()).append("):");
        appendPermissions(text, role.permissions());
        return text.toString();
    }

    static void appendPermissions(StringBuilder text, Set<Permission> granted) {
        for (Permission.Category category : Permission.Category.values()) {
            boolean header = false;
            for (Permission permission : Permission.values()) {
                if (permission.getCategory() != category || !granted.contains(permission)) continue;
                if (!header) {
                    text.append("\n\n").append(category.getLabel()).append(':');
                    header = true;
                }
                text.append("\n  • ").append(permission.getDescription()).append("  (").append(permission.name())
                        .append(')');
            }
        }
    }
}
