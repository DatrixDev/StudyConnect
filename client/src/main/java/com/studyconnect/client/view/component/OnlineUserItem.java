package com.studyconnect.client.view.component;

import com.studyconnect.common.dto.UserDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Một dòng người dùng (danh sách online, kết quả tìm kiếm, người theo dõi). */
public class OnlineUserItem extends JPanel {
    private static final Color HOVER = new Color(234, 248, 245);

    public OnlineUserItem(UserDTO user) {
        this(user, true, null);
    }

    /**
     * @param online hiện chấm xanh và dòng "Đang trực tuyến"; ngược lại hiện @username
     * @param onOpen chạy khi nhấn vào dòng (null: không nhấn được)
     */
    public OnlineUserItem(UserDTO user, boolean online, Runnable onOpen) {
        setOpaque(false);
        setLayout(new BorderLayout(10, 0));
        setBorder(new EmptyBorder(3, 4, 3, 4));
        setMaximumSize(
                new Dimension(
                        Integer.MAX_VALUE,
                        54
                )
        );
        setAlignmentX(Component.LEFT_ALIGNMENT);

        String name = resolveName(user);

        AvatarView avatar =
                new AvatarView(name, 42);

        avatar.setOnline(online);
        avatar.setAvatar(
                user == null ? 0L : user.getId(),
                user == null ? null : user.getAvatarUrl()
        );

        add(avatar, BorderLayout.WEST);

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(
                new BoxLayout(
                        text,
                        BoxLayout.Y_AXIS
                )
        );

        JLabel title = new JLabel(name);
        title.setFont(
                MainTheme.font(
                        Font.BOLD,
                        13
                )
        );
        title.setForeground(MainTheme.NAVY);

        String username = user == null || user.getUsername() == null || user.getUsername().isBlank()
                ? ""
                : "@" + user.getUsername().trim();
        JLabel detail = new JLabel(online ? "Đang trực tuyến" : username);

        detail.setFont(
                MainTheme.font(
                        Font.PLAIN,
                        11
                )
        );
        detail.setForeground(online ? MainTheme.SUCCESS : MainTheme.MUTED);

        text.add(title);
        text.add(Box.createVerticalStrut(2));
        text.add(detail);

        add(text, BorderLayout.CENTER);

        if (onOpen != null) {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Xem trang cá nhân của " + name);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    onOpen.run();
                }

                @Override
                public void mouseEntered(MouseEvent event) {
                    setOpaque(true);
                    setBackground(HOVER);
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    setOpaque(false);
                    repaint();
                }
            });
        }
    }

    public static String resolveName(UserDTO user) {
        if (user == null) {
            return "Người dùng StudyConnect";
        }

        if (user.getFullName() != null
                && !user.getFullName().isBlank()) {
            return user.getFullName().trim();
        }

        if (user.getUsername() != null
                && !user.getUsername().isBlank()) {
            return user.getUsername().trim();
        }

        return "Người dùng StudyConnect";
    }
}
