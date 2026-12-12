package com.studyconnect.client.view.call;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.CallDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

public class IncomingCallDialog extends JDialog {
    private boolean answered = false;

    public IncomingCallDialog(
            Window owner,
            CallDTO call,
            String callerName,
            Runnable onAccept,
            Runnable onReject
    ) {
        super(owner, "Cuộc gọi đến", ModalityType.MODELESS);

        setSize(390, 460);
        setMinimumSize(new Dimension(360, 420));
        setLocationRelativeTo(owner);
        setResizable(false);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(30, 28, 28, 28));

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));

        JLabel avatar = new JLabel(
                MainTheme.svgIcon(
                        MainTheme.IconType.USER, 58, MainTheme.NAVY
                )
        );
        avatar.setHorizontalAlignment(SwingConstants.CENTER);
        avatar.setAlignmentX(Component.CENTER_ALIGNMENT);
        avatar.setOpaque(true);
        avatar.setBackground(MainTheme.MINT);
        avatar.setPreferredSize(new Dimension(110, 110));
        avatar.setMaximumSize(new Dimension(110, 110));

        JLabel name = new JLabel(callerName);
        name.setFont(MainTheme.font(Font.BOLD, 23));
        name.setForeground(MainTheme.NAVY);
        name.setAlignmentX(Component.CENTER_ALIGNMENT);

        boolean video = "VIDEO".equalsIgnoreCase(call.getType());

        JLabel status = new JLabel(
                video ? "Cuộc gọi video đến..." : "Cuộc gọi thoại đến..."
        );
        status.setFont(MainTheme.font(Font.PLAIN, 14));
        status.setForeground(MainTheme.MUTED);
        status.setAlignmentX(Component.CENTER_ALIGNMENT);

        content.add(Box.createVerticalStrut(35));
        content.add(avatar);
        content.add(Box.createVerticalStrut(20));
        content.add(name);
        content.add(Box.createVerticalStrut(10));
        content.add(status);

        JPanel actions = new JPanel(new GridLayout(1, 2, 18, 0));
        actions.setOpaque(false);

        JButton accept = MainTheme.textButton("Nhận", true);
        accept.setIcon(MainTheme.svgIcon(
                MainTheme.IconType.PHONE, 19, Color.WHITE
        ));

        JButton reject = new JButton("Từ chối");
        reject.setFont(MainTheme.font(Font.BOLD, 14));
        reject.setForeground(Color.WHITE);
        reject.setBackground(MainTheme.DANGER);
        reject.setOpaque(true);
        reject.setFocusPainted(false);
        reject.setBorder(new EmptyBorder(12, 16, 12, 16));
        reject.setIcon(MainTheme.svgIcon(
                MainTheme.IconType.PHONE, 19, Color.WHITE
        ));

        accept.addActionListener(event -> {
            if (answered) return;
            answered = true;
            accept.setEnabled(false);
            reject.setEnabled(false);
            status.setText("Đang kết nối...");
            onAccept.run();
        });

        reject.addActionListener(event -> {
            if (answered) return;
            answered = true;
            accept.setEnabled(false);
            reject.setEnabled(false);
            status.setText("Đang từ chối...");
            onReject.run();
        });
        actions.add(reject);
        actions.add(accept);

        // Đóng cửa sổ khi chưa trả lời được xem là từ chối.
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent event) {
                reject.doClick();
            }
        });

        root.add(content, BorderLayout.CENTER);
        root.add(actions, BorderLayout.SOUTH);

        setContentPane(root);
    }
}
