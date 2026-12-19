package com.studyconnect.server.view;

import com.studyconnect.common.ui.StateView;
import com.studyconnect.server.model.dto.AdminUserDTO;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Trang "Tài khoản" dùng bảng chung: lọc theo vai trò hệ thống, thao tác cần chọn dòng, trạng thái lỗi có "Thử lại". */
class UserManagementPanelTest {

    @Test
    void usesSharedTableWithRoleFilterSelectionActionsAndRetry() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            UserManagementPanel panel = new UserManagementPanel();
            List<String> calls = new ArrayList<>();
            panel.addRefreshListener(event -> calls.add("refresh"));
            panel.addDetailListener(event -> calls.add("detail:" + panel.getSelectedUser().username()));

            panel.setLoading(true);
            panel.setLoading(false);
            panel.showError("Không thể tải người dùng: mất kết nối");
            assertEquals(StateView.Kind.ERROR, panel.table().centerState());
            findState(panel).actionButton().doClick();
            assertEquals(List.of("refresh"), calls, "Thử lại chạy đúng thao tác Làm mới của controller");

            panel.setUsers(List.of(user(1, "an", "MODERATOR"), user(2, "binh", "USER"), user(3, "chi", "SUPER_ADMIN")));
            assertNull(panel.table().centerState());
            JComboBox<?> roles = boxes(panel).stream()
                    .filter(box -> "Tất cả vai trò".equals(box.getItemAt(0))).findFirst().orElseThrow();
            List<Object> options = new ArrayList<>();
            for (int i = 0; i < roles.getItemCount(); i++) options.add(roles.getItemAt(i));
            assertTrue(options.containsAll(List.of("USER", "MODERATOR", "ADMIN", "SUPER_ADMIN")), options.toString());
            roles.setSelectedItem("MODERATOR");
            assertEquals(1, panel.table().getVisibleItems().size());

            JButton detail = button(panel, "Xem chi tiết");
            assertFalse(detail.isEnabled(), "Chưa chọn dòng thì không bấm được");
            panel.table().table().setRowSelectionInterval(0, 0);
            assertTrue(detail.isEnabled());
            panel.table().table().getActionMap().get("studyconnect.openDetail").actionPerformed(null);
            assertEquals("detail:an", calls.get(calls.size() - 1));
        });
    }

    private static AdminUserDTO user(long id, String username, String role) {
        return new AdminUserDTO(id, username, username.toUpperCase(), username + "@example.test", null, role, "ACTIVE",
                false, 0L, 0L);
    }

    private static StateView findState(java.awt.Container root) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof StateView view) return view;
            if (component instanceof java.awt.Container container) {
                StateView found = findState(container);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JButton button(java.awt.Container root, String text) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof JButton button && text.equals(button.getText())) return button;
            if (component instanceof java.awt.Container container) {
                JButton found = button(container, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static List<JComboBox<?>> boxes(java.awt.Container root) {
        List<JComboBox<?>> result = new ArrayList<>();
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof JComboBox<?> box) result.add(box);
            if (component instanceof java.awt.Container container) result.addAll(boxes(container));
        }
        return result;
    }
}
