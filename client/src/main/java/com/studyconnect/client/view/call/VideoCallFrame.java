package com.studyconnect.client.view.call;

import com.formdev.flatlaf.FlatLightLaf;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.CallDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

public class VideoCallFrame extends JFrame {

    private final JLabel statusLabel;
    private final JLabel timerLabel;
    private final JLabel remoteVideoLabel;
    private final JLabel localVideoLabel;

    private final Timer callTimer;
    private final Runnable onEnd;

    private boolean micEnabled = true;
    private boolean cameraEnabled = true;
    private boolean sharing = false;
    private boolean callStarted = false;
    private boolean ending = false;

    private long startTime;

    public VideoCallFrame(CallDTO call, Runnable onEnd) {
        this.onEnd = onEnd;

        boolean video = "VIDEO".equalsIgnoreCase(call.getType());

        setTitle("StudyConnect - " + (video ? "Cuộc gọi video" : "Cuộc gọi thoại"));
        setSize(1000, 700);
        setMinimumSize(new Dimension(760, 520));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout(0, 20));
        root.setBackground(MainTheme.BACKGROUND);
        root.setBorder(new EmptyBorder(24, 28, 24, 28));

        // ===== HEADER =====
        JPanel header = new JPanel(new BorderLayout(18, 0));
        header.setOpaque(false);

        MainTheme.RoundedPanel avatar = new MainTheme.RoundedPanel(70);
        avatar.setFill(MainTheme.MINT);
        avatar.setLayout(new GridBagLayout());
        avatar.setPreferredSize(new Dimension(76, 76));

        avatar.add(new JLabel(MainTheme.svgIcon(MainTheme.IconType.USER, 40, MainTheme.NAVY)));

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));

        long otherUserId = call.getCallerId();

        JLabel nameLabel = new JLabel("Người dùng #" + otherUserId);
        nameLabel.setFont(MainTheme.font(Font.BOLD, 24));
        nameLabel.setForeground(MainTheme.NAVY);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        timerLabel = new JLabel("00:00:00");
        timerLabel.setFont(MainTheme.font(Font.PLAIN, 16));
        timerLabel.setForeground(MainTheme.MUTED);
        timerLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        info.add(Box.createVerticalGlue());
        info.add(nameLabel);
        info.add(Box.createVerticalStrut(8));
        info.add(timerLabel);
        info.add(Box.createVerticalGlue());

        JPanel userInfo = new JPanel(new BorderLayout(16, 0));
        userInfo.setOpaque(false);
        userInfo.add(avatar, BorderLayout.WEST);
        userInfo.add(info, BorderLayout.CENTER);

        statusLabel = new JLabel("Đang kết nối...");
        statusLabel.setFont(MainTheme.font(Font.BOLD, 14));
        statusLabel.setForeground(MainTheme.TEAL);
        statusLabel.setBorder(new EmptyBorder(12, 18, 12, 18));

        MainTheme.RoundedPanel statusPanel = new MainTheme.RoundedPanel(24);
        statusPanel.setFill(MainTheme.MINT);
        statusPanel.setLayout(new BorderLayout());
        statusPanel.add(statusLabel);

        JPanel statusWrapper = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 12));
        statusWrapper.setOpaque(false);
        statusWrapper.add(statusPanel);

        header.add(userInfo, BorderLayout.WEST);
        header.add(statusWrapper, BorderLayout.EAST);

        // ===== KHUNG VIDEO CHÍNH =====
        MainTheme.RoundedPanel videoArea = new MainTheme.RoundedPanel(28);
        videoArea.setFill(Color.WHITE);
        videoArea.setLayout(new BorderLayout(0, 10));
        videoArea.setBorder(new EmptyBorder(18, 18, 18, 18));

        JPanel remoteCenter = new JPanel(new GridBagLayout());
        remoteCenter.setOpaque(false);

        JPanel remoteContent = new JPanel();
        remoteContent.setOpaque(false);
        remoteContent.setLayout(new BoxLayout(remoteContent, BoxLayout.Y_AXIS));

        JLabel videoIcon = new JLabel(MainTheme.svgIcon(video ? MainTheme.IconType.VIDEO : MainTheme.IconType.PHONE, 65, MainTheme.NAVY));
        videoIcon.setAlignmentX(Component.CENTER_ALIGNMENT);

        remoteVideoLabel = new JLabel(video ? "Video người nhận" : "Cuộc gọi thoại");
        remoteVideoLabel.setFont(MainTheme.font(Font.BOLD, 22));
        remoteVideoLabel.setForeground(MainTheme.TEXT);
        remoteVideoLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel waitingLabel = new JLabel("Đang chờ kết nối...");
        waitingLabel.setFont(MainTheme.font(Font.PLAIN, 14));
        waitingLabel.setForeground(MainTheme.MUTED);
        waitingLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        remoteContent.add(videoIcon);
        remoteContent.add(Box.createVerticalStrut(16));
        remoteContent.add(remoteVideoLabel);
        remoteContent.add(Box.createVerticalStrut(8));
        remoteContent.add(waitingLabel);

        remoteCenter.add(remoteContent);
        videoArea.add(remoteCenter, BorderLayout.CENTER);

        // ===== CAMERA CỦA MÌNH =====
        MainTheme.RoundedPanel localCamera = new MainTheme.RoundedPanel(22);
        localCamera.setFill(MainTheme.MINT);
        localCamera.setLayout(new GridBagLayout());
        localCamera.setPreferredSize(new Dimension(220, 150));

        JPanel localContent = new JPanel();
        localContent.setOpaque(false);
        localContent.setLayout(new BoxLayout(localContent, BoxLayout.Y_AXIS));

        JLabel localIcon = new JLabel(MainTheme.svgIcon(MainTheme.IconType.VIDEO, 35, MainTheme.NAVY));
        localIcon.setAlignmentX(Component.CENTER_ALIGNMENT);

        localVideoLabel = new JLabel("Camera của bạn");
        localVideoLabel.setFont(MainTheme.font(Font.PLAIN, 14));
        localVideoLabel.setForeground(MainTheme.TEXT);
        localVideoLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        localContent.add(localIcon);
        localContent.add(Box.createVerticalStrut(10));
        localContent.add(localVideoLabel);

        localCamera.add(localContent);

        JPanel localWrapper = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        localWrapper.setOpaque(false);

        if (video) {
            localWrapper.add(localCamera);
        }

        videoArea.add(localWrapper, BorderLayout.SOUTH);

        // ===== THANH ĐIỀU KHIỂN =====
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 32, 0));
        controls.setOpaque(false);

        ControlButton micButton = new ControlButton(MainTheme.IconType.PHONE, "Tắt mic", MainTheme.NAVY);

        ControlButton cameraButton = new ControlButton(MainTheme.IconType.VIDEO, "Tắt camera", MainTheme.NAVY);

        ControlButton shareButton = new ControlButton(MainTheme.IconType.SHARE, "Chia sẻ", MainTheme.NAVY);

        ControlButton endButton = new ControlButton(MainTheme.IconType.PHONE, "Kết thúc", MainTheme.DANGER);

        micButton.button.addActionListener(e -> {
            micEnabled = !micEnabled;
            micButton.setCaption(micEnabled ? "Tắt mic" : "Bật mic");
            micButton.setButtonColor(micEnabled ? MainTheme.NAVY : MainTheme.DANGER);
        });

        cameraButton.button.addActionListener(e -> {
            cameraEnabled = !cameraEnabled;
            cameraButton.setCaption(cameraEnabled ? "Tắt camera" : "Bật camera");
            cameraButton.setButtonColor(cameraEnabled ? MainTheme.NAVY : MainTheme.DANGER);
            localVideoLabel.setText(cameraEnabled ? "Camera của bạn" : "Camera đã tắt");
        });

        shareButton.button.addActionListener(e -> {
            sharing = !sharing;
            shareButton.setCaption(sharing ? "Dừng chia sẻ" : "Chia sẻ");
            shareButton.setButtonColor(sharing ? MainTheme.TEAL : MainTheme.NAVY);
        });

        endButton.button.addActionListener(e -> endCall());

        controls.add(micButton);

        if (video) {
            controls.add(cameraButton);
            controls.add(shareButton);
        }

        controls.add(endButton);

        root.add(header, BorderLayout.NORTH);
        root.add(videoArea, BorderLayout.CENTER);
        root.add(controls, BorderLayout.SOUTH);

        setContentPane(root);

        // ===== ĐỒNG HỒ CUỘC GỌI =====
        callTimer = new Timer(1000, e -> updateTimer());

        if ("ACCEPTED".equalsIgnoreCase(call.getStatus())) {
            setCallStatus(video ? "Đang gọi video" : "Đang gọi thoại");
        }

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                endCall();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                callTimer.stop();
            }
        });
    }

    public void setCallStatus(String status) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setCallStatus(status));
            return;
        }

        statusLabel.setText(status);

        if (!callStarted && ("Đang gọi video".equals(status) || "Đang gọi thoại".equals(status))) {
            callStarted = true;
            startTime = System.currentTimeMillis();
            callTimer.start();
        }
    }

    private void updateTimer() {
        long seconds = (System.currentTimeMillis() - startTime) / 1000;

        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;

        timerLabel.setText(String.format("%02d:%02d:%02d", hours, minutes, secs));
    }

    private void endCall() {
        if (ending) return;
        ending = true;
        callTimer.stop();
        onEnd.run();
    }

    // ===== NÚT ĐIỀU KHIỂN =====
    private static class ControlButton extends JPanel {

        private final JButton button;
        private final JLabel caption;
        private final MainTheme.IconType iconType;
        private Color buttonColor;

        ControlButton(MainTheme.IconType icon, String text, Color color) {
            this.iconType = icon;
            this.buttonColor = color;

            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

            button = new JButton(MainTheme.svgIcon(iconType, 27, Color.WHITE));

            button.putClientProperty("JButton.buttonType", "roundRect");

            button.putClientProperty("JComponent.arc", 999);

            button.setBackground(buttonColor);
            button.setPreferredSize(new Dimension(70, 70));
            button.setMinimumSize(new Dimension(70, 70));
            button.setMaximumSize(new Dimension(70, 70));
            button.setAlignmentX(Component.CENTER_ALIGNMENT);

            button.setIcon(MainTheme.svgIcon(iconType, 27, Color.WHITE));
            button.setFocusPainted(false);
            button.setPreferredSize(new Dimension(70, 70));
            button.setMinimumSize(new Dimension(70, 70));
            button.setMaximumSize(new Dimension(70, 70));
            button.setAlignmentX(Component.CENTER_ALIGNMENT);
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            caption = new JLabel(text);
            caption.setFont(MainTheme.font(Font.PLAIN, 13));
            caption.setForeground(MainTheme.TEXT);
            caption.setAlignmentX(Component.CENTER_ALIGNMENT);

            add(button);
            add(Box.createVerticalStrut(10));
            add(caption);
        }

        void setCaption(String text) {
            caption.setText(text);
        }

        void setButtonColor(Color color) {
            buttonColor = color;
            button.repaint();
        }
    }

    // ===== CHẠY TEST GIAO DIỆN =====
    public static void main(String[] args) {
        FlatLightLaf.setup();

        SwingUtilities.invokeLater(() -> {
            CallDTO call = new CallDTO("TEST-001", 1L, 2L, "VIDEO", "ACCEPTED", System.currentTimeMillis());

            final VideoCallFrame[] holder = new VideoCallFrame[1];

            VideoCallFrame frame = new VideoCallFrame(call, () -> holder[0].dispose());

            holder[0] = frame;
            frame.setVisible(true);
        });
    }
}
