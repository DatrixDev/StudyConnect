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
    void allNineMenusNavigateAndPaintAtMinimumWindowSize() throws Exception {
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
                        "Quản lý người dùng", "Quản lý nội dung", "Quản lý giao tiếp", "Quản lý tệp",
                        "Quản lý Nexora AI", "Nhật ký hệ thống", "Cài đặt Server")) {
                    List<JButton> matches = buttons.stream().filter(button -> title.equals(button.getText())).toList();
                    assertEquals(1, matches.size(), title);
                    matches.get(0).doClick(0);
                    frame.validate();
                    BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = image.createGraphics();
                    try { frame.paint(graphics); } finally { graphics.dispose(); }
                }
                assertEquals(List.of("dashboard", "network", "users", "content", "communication",
                        "files", "ai", "logs", "settings"), visited);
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
                        "Nhóm học tập", "Thảo luận nhóm", "Tài liệu", "Báo cáo tài liệu")));
                assertTrue(tabTitles(frame.getCommunicationPanel()).containsAll(List.of("Tin nhắn", "Nhóm chat",
                        "Gọi thoại", "Gọi video", "Gọi nhóm")));
                assertTrue(tabTitles(frame.getFilePanel()).containsAll(List.of("Danh sách tệp", "Thư viện tài liệu",
                        "Phiên truyền tải")));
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
