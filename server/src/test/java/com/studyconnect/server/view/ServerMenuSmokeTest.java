package com.studyconnect.server.view;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;


@EnabledIfSystemProperty(named = "studyconnect.test.gui", matches = "true")
class ServerMenuSmokeTest {
    @Test
    void allMenusNavigateAndPaintAtMinimumWindowSize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ServerFrame frame = new ServerFrame();
            try {
                frame.setSize(1280, 720);
                frame.addNotify();
                frame.validate();
                List<String> visited = new ArrayList<>();
                frame.addPageChangeListener(visited::add);
                List<JButton> buttons = new ArrayList<>();
                collectButtons(frame.getContentPane(), buttons);
                for (String title : List.of("Tổng quan hệ thống", "Giám sát mạng (TCP/UDP)",
                        "Quản lý người dùng", "Quản lý nội dung", "Kiểm duyệt", "Quản lý giao tiếp", "Quản lý tệp",
                        "Quản lý Nexora AI", "Vai trò & quyền", "Trung tâm bảo mật", "Nhật ký kiểm toán",
                        "Sao lưu & khôi phục", "Nhật ký hệ thống", "Cài đặt Server")) {
                    List<JButton> matches = buttons.stream().filter(button -> title.equals(button.getText())).toList();
                    assertEquals(1, matches.size(), title);
                    matches.get(0).doClick(0);
                    frame.validate();
                    BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = image.createGraphics();
                    try { frame.paint(graphics); } finally { graphics.dispose(); }
                }
                assertEquals(List.of("dashboard", "network", "users", "content", "moderation", "communication",
                        "files", "ai", "roles", "security", "audit", "backup", "logs", "settings"), visited);
                // Menu cuối vẫn nằm trong vùng nhìn thấy hoặc cuộn được ở 1280x720.
                JButton settings = buttons.stream().filter(b -> "Cài đặt Server".equals(b.getText())).findFirst()
                        .orElseThrow();
                assertNotNull(SwingUtilities.getAncestorOfClass(JScrollPane.class, settings));
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void pageGuardBlocksNavigationAndHeaderShowsTheAdmin() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ServerFrame frame = new ServerFrame();
            try {
                List<String> visited = new ArrayList<>();
                List<String> asked = new ArrayList<>();
                frame.addPageChangeListener(visited::add);
                frame.setPageGuard(page -> {
                    asked.add(page);
                    return !ServerFrame.ROLES_PAGE.equals(page);
                });
                frame.openPage(ServerFrame.ROLES_PAGE);
                frame.openPage(ServerFrame.AUDIT_PAGE);
                assertEquals(List.of("roles", "audit"), asked);
                assertEquals(List.of("audit"), visited, "Trang bị guard từ chối không được mở");
                frame.openPageUnchecked(ServerFrame.ROLES_PAGE);
                assertEquals(List.of("audit", "roles"), visited);

                List<JButton> buttons = new ArrayList<>();
                collectButtons(frame.getContentPane(), buttons);
                assertTrue(buttons.stream().anyMatch(b -> "Đăng nhập quản trị".equals(b.getText())));
                frame.setAdminIdentity("admin  •  SUPER_ADMIN", true);
                assertTrue(buttons.stream().anyMatch(b -> "Đăng xuất quản trị".equals(b.getText())));
                assertTrue(tabTitles(frame.getRolesPanel()).containsAll(List.of("Vai trò", "Tài khoản quản trị")));
                assertTrue(tabTitles(frame.getSecurityPanel()).containsAll(List.of("Tổng quan", "Sự kiện bảo mật")));
            } finally {
                frame.dispose();
            }
        });
    }


    @Test
    void groupFeaturesLiveInsideExistingMenus() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ServerFrame frame = new ServerFrame();
            try {
                assertTrue(tabTitles(frame.getUserPanel().getParent()).contains("Nhóm & vai trò"));
                assertTrue(tabTitles(frame.getContentPanel()).containsAll(List.of("Bài viết", "Bình luận", "Lượt thích",
                        "Nhóm học tập", "Thảo luận nhóm", "Tài liệu")));
                assertFalse(tabTitles(frame.getContentPanel()).contains("Báo cáo tài liệu"),
                        "báo cáo tài liệu đã chuyển sang trang Kiểm duyệt");
                assertEquals(List.of("Báo cáo vi phạm", "Hạn chế quyền", "Lịch sử kiểm duyệt", "Đề xuất của Nexora"),
                        tabTitles(frame.getModerationPanel()));
                assertEquals(List.of("Tổng quan", "Sự kiện bảo mật", "IP & tài khoản bị chặn", "Phân tích bảo mật"),
                        tabTitles(frame.getSecurityPanel()));
                assertEquals(List.of("Bản sao lưu", "Lịch sử khôi phục"), tabTitles(frame.getBackupPanel()));
                assertTrue(frame.getAuditPanel().auditLogs().columnNames().contains("Hành động"));
                assertEquals(List.of("Tổng quan", "Hàng đợi & chỉ mục", "Yêu cầu AI", "Lịch sử xử lý", "Theo người dùng",
                        "Tài liệu", "Dịch vụ", "Nhật ký AI"), tabTitles(frame.getAiPanel()));
                assertTrue(tabTitles(frame.getCommunicationPanel()).containsAll(List.of("Tin nhắn", "Nhóm chat",
                        "Gọi thoại", "Gọi video", "Gọi nhóm")));
                assertEquals(List.of("Danh sách tệp", "Thư viện tài liệu", "Thống kê tài liệu", "Dung lượng & quota",
                        "Tài liệu trùng lặp", "Phiên truyền tải"), tabTitles(frame.getFilePanel()));
            } finally {
                frame.dispose();
            }
        });
    }

    private static List<String> tabTitles(Container root) {
        List<String> titles = new ArrayList<>();
        if (root instanceof JTabbedPane tabs) {
            for (int i = 0; i < tabs.getTabCount(); i++) titles.add(tabs.getTitleAt(i));
        }
        for (Component component : root.getComponents()) {
            if (component instanceof Container child) titles.addAll(tabTitles(child));
        }
        return titles;
    }

    private static void collectButtons(Container root, List<JButton> result) {
        for (Component component : root.getComponents()) {
            if (component instanceof JButton button) result.add(button);
            if (component instanceof Container child) collectButtons(child, result);
        }
    }
}
