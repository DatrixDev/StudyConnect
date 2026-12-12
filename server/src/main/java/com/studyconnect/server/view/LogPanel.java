package com.studyconnect.server.view;

import com.studyconnect.server.util.ServerLog;

import javax.swing.*;
import java.awt.*;

/** Menu "Nhật ký hệ thống": lọc theo nhóm, mức, thời gian và từ khóa; xuất ra file. */
public class LogPanel extends JPanel {
    private final JLabel storageInfo = new JLabel(" ");
    private final DataTablePanel<ServerLog.Entry> entries = new DataTablePanel<>(
            new String[]{"Thời gian", "Nhóm", "Mức", "Nội dung"},
            entry -> new Object[]{ServerTheme.formatTime(entry.time()), categoryText(entry.category()),
                    entry.error() ? "Lỗi" : "Thông tin", entry.message()},
            ServerLog.Entry::message,
            "Tìm từ khóa trong nhật ký...");

    public LogPanel() {
        setLayout(new BorderLayout(0, 8));
        setBackground(ServerTheme.BACKGROUND);
        for (ServerLog.Category category : ServerLog.Category.values()) {
            entries.addFilter("Mọi nhóm", categoryText(category), entry -> entry.category() == category);
        }
        entries.addFilter("Mọi mức", "Lỗi", ServerLog.Entry::error);
        entries.addFilter("Mọi mức", "Thông tin", entry -> !entry.error());
        entries.addFilter("Mọi thời gian", "15 phút qua", entry -> isWithin(entry, 15));
        entries.addFilter("Mọi thời gian", "1 giờ qua", entry -> isWithin(entry, 60));
        entries.addFilter("Mọi thời gian", "24 giờ qua", entry -> isWithin(entry, 24 * 60));
        entries.setColumnWidths(150, 110, 80, 900);
        entries.setEmptyText("Chưa có nhật ký trong bộ nhớ.");
        storageInfo.setFont(ServerTheme.font(Font.PLAIN, 12));
        storageInfo.setForeground(ServerTheme.MUTED);
        JPanel info = ServerTheme.card(new BorderLayout());
        info.add(storageInfo, BorderLayout.CENTER);
        add(info, BorderLayout.NORTH);
        add(entries, BorderLayout.CENTER);
    }

    private static boolean isWithin(ServerLog.Entry entry, long minutes) {
        return entry.time() >= System.currentTimeMillis() - minutes * 60_000L;
    }

    public static String categoryText(ServerLog.Category category) {
        return switch (category) {
            case SERVER -> "Server";
            case CONNECTION -> "Kết nối";
            case AUTH -> "Xác thực";
            case ADMIN -> "Quản trị";
            case ERROR -> "Lỗi";
            case AI -> "Nexora AI";
        };
    }

    public void setStorageInfo(String text) {
        storageInfo.setText(text);
    }

    public DataTablePanel<ServerLog.Entry> entries() { return entries; }
}
