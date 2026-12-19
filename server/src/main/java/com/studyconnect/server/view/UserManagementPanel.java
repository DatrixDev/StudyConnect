package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminUserDTO;
import com.studyconnect.server.model.dto.AdminUserDetailDTO;
import com.studyconnect.server.security.DefaultRoles;
import com.studyconnect.server.util.ServerConfig;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trang "Tài khoản": dùng bảng chung {@link DataTablePanel} (tìm kiếm, bộ lọc, sắp xếp, phân trang, nhấp đúp hoặc Enter để
 * xem chi tiết, menu chuột phải, trạng thái đang tải / trống / lỗi). Thao tác trên tài khoản cần chọn một dòng.
 */
public class UserManagementPanel extends JPanel {
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final String[] COLUMNS = {"ID", "Username", "Họ tên", "Email", "Avatar", "Vai trò", "Tài khoản",
            "Kết nối", "Ngày tạo", "Lần cuối hoạt động"};

    private final DataTablePanel<AdminUserDTO> table;
    private final JButton refreshButton;
    private final JButton detailButton;
    private final JButton roleButton;
    private final JButton toggleStatusButton;
    private final Map<String, Icon> avatarCache = new ConcurrentHashMap<>();
    private final Set<String> loadingAvatars = ConcurrentHashMap.newKeySet();
    private final Icon defaultAvatar = loadDefaultAvatar();

    public UserManagementPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        setBorder(new EmptyBorder(0, 0, 8, 6));
        table = new DataTablePanel<>(COLUMNS, this::row,
                user -> safe(user.username()) + " " + safe(user.fullName()) + " " + safe(user.email()),
                "Tìm username, họ tên hoặc email...");
        table.addFilter("Tất cả kết nối", "Online", AdminUserDTO::online);
        table.addFilter("Tất cả kết nối", "Offline", user -> !user.online());
        table.addFilter("Tất cả trạng thái", "ACTIVE", user -> "ACTIVE".equalsIgnoreCase(user.status()));
        table.addFilter("Tất cả trạng thái", "LOCKED", user -> "LOCKED".equalsIgnoreCase(user.status()));
        for (String role : DefaultRoles.SYSTEM_CODES) {
            table.addFilter("Tất cả vai trò", role, user -> role.equalsIgnoreCase(user.role()));
        }
        // Hành vi do ServerController gắn qua add...Listener; nút cần dòng được chọn cũng có trong menu chuột phải.
        refreshButton = table.addAction("Làm mới", false, false, ignored -> { });
        detailButton = table.addAction("Xem chi tiết", false, true, ignored -> { });
        roleButton = table.addAction("Vai trò…", false, true, ignored -> { });
        toggleStatusButton = table.addAction("Khóa / Mở khóa", true, true, ignored -> { });
        table.setDoubleClickAction(ignored -> detailButton.doClick());
        table.setEmptyText("Chưa có người dùng nào.");
        table.table().setRowHeight(40);
        add(table, BorderLayout.CENTER);
    }

    public void setUsers(List<AdminUserDTO> newUsers) {
        table.setItems(newUsers);
    }

    public AdminUserDTO getSelectedUser() {
        return table.getSelected();
    }

    /** Bảng bên trong, dùng cho test. */
    DataTablePanel<AdminUserDTO> table() {
        return table;
    }

    private Object[] row(AdminUserDTO user) {
        return new Object[]{
                user.id(),
                user.username(),
                user.fullName(),
                user.email(),
                avatarFor(user.avatarUrl()),
                user.role(),
                user.status(),
                user.online() ? "Online" : "Offline",
                formatTime(user.createdAt()),
                formatTime(user.lastSeen())
        };
    }

    public void showUserDetail(Component parent, AdminUserDTO user, AdminUserDetailDTO detail) {
        String message = "ID: " + user.id()
                + "\nUsername: " + user.username()
                + "\nHọ tên: " + user.fullName()
                + "\nEmail: " + user.email()
                + "\nẢnh đại diện: " + (user.avatarUrl() == null || user.avatarUrl().isBlank()
                ? "Mặc định" : user.avatarUrl())
                + "\nVai trò: " + user.role()
                + "\nTrạng thái: " + user.status()
                + "\nKết nối: " + (user.online() ? "Online" : "Offline")
                + "\nNgày tạo: " + formatTime(user.createdAt())
                + "\nLần cuối hoạt động: " + formatTime(user.lastSeen())
                + "\n\nBài viết hiển thị: " + detail.visiblePosts()
                + "\nBài viết đã ẩn/xóa: " + detail.hiddenPosts()
                + "\nBình luận: " + detail.comments()
                + "\nLượt thích đã cho: " + detail.likesGiven()
                + "\nNgười theo dõi: " + detail.followers()
                + "\nĐang theo dõi: " + detail.following()
                + "\nTin nhắn gửi/nhận: " + detail.messagesSent() + " / " + detail.messagesReceived()
                + "\nCuộc gọi: " + detail.calls()
                + "\nTệp đã tải lên: " + detail.attachments();
        ServerTheme.showDetail(parent, "Chi tiết người dùng", message);
    }

    public void setLoading(boolean loading) {
        refreshButton.setEnabled(!loading);
        table.setLoading(loading);
    }

    public void showError(String message) {
        table.showError(message == null ? "Không thể tải người dùng." : message);
    }

    public void addRefreshListener(ActionListener listener) { refreshButton.addActionListener(listener); }
    public void addDetailListener(ActionListener listener) { detailButton.addActionListener(listener); }
    public void addToggleStatusListener(ActionListener listener) { toggleStatusButton.addActionListener(listener); }
    public void addRoleListener(ActionListener listener) { roleButton.addActionListener(listener); }

    private String formatTime(long value) {
        if (value <= 0) return "--";
        return Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()).format(DATE_TIME);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private Icon avatarFor(String avatarUrl) {
        if (avatarUrl == null || avatarUrl.isBlank()) return defaultAvatar;
        Icon cached = avatarCache.get(avatarUrl);
        if (cached != null) return cached;
        if (loadingAvatars.add(avatarUrl)) {
            new SwingWorker<Icon, Void>() {
                @Override
                protected Icon doInBackground() {
                    try {
                        URL resource;
                        if (avatarUrl.startsWith("avatar:")) {
                            java.nio.file.Path file = java.nio.file.Paths.get(
                                    ServerConfig.current().getAvatarDirectory(),
                                    avatarUrl.substring("avatar:".length())).normalize();
                            if (!java.nio.file.Files.isRegularFile(file)) return defaultAvatar;
                            BufferedImage image = ImageIO.read(file.toFile());
                            return image == null ? defaultAvatar : scaleAvatar(image);
                        }
                        if (avatarUrl.startsWith("http://")
                                || avatarUrl.startsWith("https://")) {
                            URLConnection connection = new URL(avatarUrl).openConnection();
                            connection.setConnectTimeout(4_000);
                            connection.setReadTimeout(4_000);
                            try (java.io.InputStream input = connection.getInputStream()) {
                                BufferedImage image = ImageIO.read(input);
                                return image == null ? defaultAvatar : scaleAvatar(image);
                            }
                        }
                        resource = UserManagementPanel.class.getResource(avatarUrl);
                        if (resource == null) return defaultAvatar;
                        BufferedImage image = ImageIO.read(resource);
                        return image == null ? defaultAvatar : scaleAvatar(image);
                    } catch (IOException exception) {
                        return defaultAvatar;
                    }
                }

                @Override
                protected void done() {
                    try {
                        avatarCache.put(avatarUrl, get());
                    } catch (Exception exception) {
                        avatarCache.put(avatarUrl, defaultAvatar);
                    } finally {
                        loadingAvatars.remove(avatarUrl);
                        table.refreshRows();
                    }
                }
            }.execute();
        }
        return defaultAvatar;
    }

    private Icon loadDefaultAvatar() {
        URL resource = UserManagementPanel.class.getResource(
                "/images/default-avatar.png"
        );
        if (resource == null) return UIManager.getIcon("Tree.leafIcon");
        try {
            BufferedImage image = ImageIO.read(resource);
            return image == null ? UIManager.getIcon("Tree.leafIcon") : scaleAvatar(image);
        } catch (IOException exception) {
            return UIManager.getIcon("Tree.leafIcon");
        }
    }

    private Icon scaleAvatar(BufferedImage image) {
        Image scaled = image.getScaledInstance(30, 30, Image.SCALE_SMOOTH);
        return new ImageIcon(scaled);
    }
}
