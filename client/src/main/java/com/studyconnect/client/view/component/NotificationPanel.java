package com.studyconnect.client.view.component;

import com.studyconnect.common.dto.NotificationDTO;
import com.studyconnect.common.dto.NotificationListDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Danh sách thông báo hiển thị trong popup của nút chuông. */
public class NotificationPanel extends JPanel {
    private static final Color UNREAD_BACKGROUND = new Color(234, 248, 245);

    private final List<NotificationDTO> notifications = new ArrayList<>();
    private final MainTheme.VerticalPanel listPanel = new MainTheme.VerticalPanel();
    private final JButton markAllButton = MainTheme.textButton("Đánh dấu tất cả đã đọc", false);
    private int unreadCount;
    private boolean loaded;

    private Consumer<NotificationDTO> openListener;
    private Runnable markAllReadListener;
    private IntConsumer unreadCountListener;

    public NotificationPanel() {
        super(new BorderLayout());
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(390, 460));

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(0, 0, 1, 0, MainTheme.BORDER),
                new EmptyBorder(12, 16, 10, 10)
        ));
        JLabel title = new JLabel("Thông báo");
        title.setFont(MainTheme.font(Font.BOLD, 17));
        title.setForeground(MainTheme.NAVY);
        markAllButton.setFont(MainTheme.font(Font.BOLD, 12));
        markAllButton.setBorder(new EmptyBorder(4, 6, 4, 6));
        markAllButton.setEnabled(false);
        markAllButton.addActionListener(event -> {
            if (markAllReadListener != null && unreadCount > 0) {
                markAllButton.setEnabled(false);
                markAllReadListener.run();
            }
        });
        header.add(title, BorderLayout.WEST);
        header.add(markAllButton, BorderLayout.EAST);

        listPanel.setOpaque(true);
        listPanel.setBackground(Color.WHITE);
        JScrollPane scroll = MainTheme.scrollPane(listPanel);
        scroll.getViewport().setOpaque(true);
        scroll.getViewport().setBackground(Color.WHITE);

        add(header, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        showMessage("Đang tải thông báo...", false);
    }

    public boolean isLoaded() {
        return loaded;
    }

    public int getUnreadCount() {
        return unreadCount;
    }

    public void showLoading() {
        if (!loaded) {
            showMessage("Đang tải thông báo...", false);
        }
    }

    public void showError(String message) {
        markAllButton.setEnabled(unreadCount > 0);
        if (!loaded) {
            showMessage(message == null || message.isBlank()
                    ? "Không thể tải thông báo."
                    : message, true);
        } else {
            JOptionPane.showMessageDialog(this, message, "Thông báo", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Danh sách và số chưa đọc lấy từ Server (GET/MARK_NOTIFICATIONS). */
    public void setNotifications(NotificationListDTO list) {
        notifications.clear();
        if (list != null && list.getNotifications() != null) {
            for (NotificationDTO notification : list.getNotifications()) {
                if (notification != null) {
                    notifications.add(notification);
                }
            }
        }
        loaded = true;
        setUnreadCount(list == null ? 0 : list.getUnreadCount());
        render();
    }

    /** NOTIFICATION_CREATED: thêm lên đầu, tăng số chưa đọc nếu là thông báo mới. */
    public void addNotification(NotificationDTO notification) {
        if (notification == null) {
            return;
        }
        boolean isNew = true;
        for (int index = 0; index < notifications.size(); index++) {
            if (notifications.get(index).getId() == notification.getId()) {
                notifications.remove(index);
                isNew = false;
                break;
            }
        }
        notifications.add(0, notification);
        if (isNew && !notification.isRead()) {
            setUnreadCount(unreadCount + 1);
        }
        if (loaded) {
            render();
        }
    }

    private void setUnreadCount(int count) {
        unreadCount = Math.max(0, count);
        markAllButton.setEnabled(unreadCount > 0);
        if (unreadCountListener != null) {
            unreadCountListener.accept(unreadCount);
        }
    }

    private void render() {
        listPanel.removeAll();
        if (notifications.isEmpty()) {
            showMessage("Bạn chưa có thông báo nào.", false);
            return;
        }
        for (NotificationDTO notification : notifications) {
            listPanel.add(createRow(notification));
        }
        listPanel.revalidate();
        listPanel.repaint();
    }

    private void showMessage(String text, boolean error) {
        listPanel.removeAll();
        JLabel label = new JLabel(
                "<html><div style='text-align:center;width:300px'>" + escapeHtml(text) + "</div></html>",
                SwingConstants.CENTER
        );
        label.setFont(MainTheme.font(Font.PLAIN, 13));
        label.setForeground(error ? MainTheme.DANGER : MainTheme.MUTED);
        label.setBorder(new EmptyBorder(40, 16, 40, 16));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setMaximumSize(new Dimension(Integer.MAX_VALUE, 140));
        listPanel.add(label);
        listPanel.revalidate();
        listPanel.repaint();
    }

    private JComponent createRow(NotificationDTO notification) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(true);
        row.setBackground(notification.isRead() ? Color.WHITE : UNREAD_BACKGROUND);
        row.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(0, 0, 1, 0, new Color(236, 241, 245)),
                new EmptyBorder(9, 14, 9, 12)
        ));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        String actorName = notification.getActorName();
        boolean hasActor = notification.getActorId() != null && notification.getActorId() > 0;
        AvatarView avatar = new AvatarView(hasActor ? actorName : "StudyConnect", 38);
        if (hasActor) {
            avatar.setAvatar(notification.getActorId(), notification.getActorAvatarUrl());
        } else {
            avatar.setAvatarResource(AvatarView.DEFAULT_AVATAR);
        }
        row.add(avatar, BorderLayout.WEST);

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JLabel message = new JLabel("<html><div style='width:250px'>" + messageHtml(notification) + "</div></html>");
        message.setFont(MainTheme.font(Font.PLAIN, 12));
        message.setForeground(MainTheme.TEXT);
        JLabel time = new JLabel(PostCard.formatRelativeTime(notification.getCreatedAt()));
        time.setFont(MainTheme.font(notification.isRead() ? Font.PLAIN : Font.BOLD, 11));
        time.setForeground(notification.isRead() ? MainTheme.MUTED : MainTheme.TEAL_DARK);
        text.add(message);
        text.add(Box.createVerticalStrut(3));
        text.add(time);
        row.add(text, BorderLayout.CENTER);

        if (!notification.isRead()) {
            JLabel dot = new JLabel("●");
            dot.setForeground(MainTheme.TEAL);
            dot.setFont(MainTheme.font(Font.BOLD, 12));
            row.add(dot, BorderLayout.EAST);
        }

        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        row.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (openListener != null) {
                    openListener.accept(notification);
                }
            }
        });
        return row;
    }

    /** "&lt;b&gt;Tên người&lt;/b&gt; đã thích bài viết ..." hoặc nội dung hệ thống (không có người thực hiện). */
    static String messageHtml(NotificationDTO notification) {
        String content = notification.getContent() == null ? "" : notification.getContent().trim();
        boolean hasActor = notification.getActorId() != null && notification.getActorId() > 0;
        String actor = notification.getActorName();
        if (!hasActor || actor == null || actor.isBlank()) {
            return escapeHtml(content);
        }
        return "<b>" + escapeHtml(actor.trim()) + "</b> " + escapeHtml(content);
    }

    public void setOpenListener(Consumer<NotificationDTO> listener) {
        this.openListener = listener;
    }

    public void setMarkAllReadListener(Runnable listener) {
        this.markAllReadListener = listener;
    }

    public void setUnreadCountListener(IntConsumer listener) {
        this.unreadCountListener = listener;
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
