package com.studyconnect.client.view.call;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.CallDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

public class VideoCallFrame extends JFrame {

    private final JLabel statusLabel;
    private final JLabel timerLabel;
    private final JLabel remoteVideoLabel;
    private final JLabel localVideoLabel;

    private final Timer callTimer;
    private final Runnable onEnd;

    private boolean callStarted = false;
    private boolean ending = false;
    private ActionListener endCallListener;

    private long startTime;

    private ControlButton micButton;
    private ControlButton cameraButton;
    private ControlButton shareButton;
    private ControlButton endButton;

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

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 32, 0));
        controls.setOpaque(false);

        micButton = new ControlButton(MainTheme.IconType.PHONE, "Tắt mic", MainTheme.NAVY);

        cameraButton = new ControlButton(MainTheme.IconType.VIDEO, "Tắt camera", MainTheme.NAVY);

        shareButton = new ControlButton(MainTheme.IconType.SHARE, "Chia sẻ", MainTheme.NAVY);

        endButton = new ControlButton(MainTheme.IconType.PHONE, "Kết thúc", MainTheme.DANGER);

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

        callTimer = new Timer(1000, e -> updateTimer());
        endButton.button.addActionListener(e -> requestEndCall());

        if ("ACCEPTED".equalsIgnoreCase(call.getStatus())) {
            setCallStatus(video ? "Đang gọi video" : "Đang gọi thoại");
        }

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                requestEndCall();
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

    public void setMicListener(ActionListener listener) {
        micButton.button.addActionListener(listener);
    }

    public void setCameraListener(ActionListener listener) {
        cameraButton.button.addActionListener(listener);
    }

    public void setShareListener(ActionListener listener) {
        shareButton.button.addActionListener(listener);
    }

    public void setEndCallListener(ActionListener listener) {
        endCallListener = listener;
    }

    public void setMicEnabled(boolean enabled) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setMicEnabled(enabled));
            return;
        }
        micButton.setCaption(enabled ? "Tắt mic" : "Bật mic");
        micButton.setButtonColor(enabled ? MainTheme.NAVY : MainTheme.DANGER);
    }

    public void setCameraEnabled(boolean enabled) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setCameraEnabled(enabled));
            return;
        }
        cameraButton.setCaption(enabled ? "Tắt camera" : "Bật camera");
        cameraButton.setButtonColor(enabled ? MainTheme.NAVY : MainTheme.DANGER);
        localVideoLabel.setText(enabled ? "Camera của bạn" : "Camera đã tắt");
    }

    public void setSharing(boolean sharing) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setSharing(sharing));
            return;
        }
        shareButton.setCaption(sharing ? "Dừng chia sẻ" : "Chia sẻ");
        shareButton.setButtonColor(sharing ? MainTheme.TEAL : MainTheme.NAVY);
    }

    private void requestEndCall() {
        if (ending) return;
        ending = true;
        callTimer.stop();
        if (endCallListener != null) {
            endCallListener.actionPerformed(new java.awt.event.ActionEvent(
                    endButton.button, java.awt.event.ActionEvent.ACTION_PERFORMED, "endCall"));
        } else if (onEnd != null) {
            onEnd.run();
        }
    }

    private static class ControlButton extends JPanel {

        private final JButton button;
        private final JLabel caption;

        ControlButton(MainTheme.IconType icon, String text, Color color) {

            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

            button = new JButton(MainTheme.svgIcon(icon, 27, Color.WHITE));

            button.putClientProperty("JButton.buttonType", "roundRect");

            button.putClientProperty("JComponent.arc", 999);

            button.setBackground(color);
            button.setPreferredSize(new Dimension(70, 70));
            button.setMinimumSize(new Dimension(70, 70));
            button.setMaximumSize(new Dimension(70, 70));
            button.setAlignmentX(Component.CENTER_ALIGNMENT);

            button.setFocusPainted(false);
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
            button.setBackground(color);
        }


    }


}
