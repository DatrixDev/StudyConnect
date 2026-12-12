package com.studyconnect.client.view.call;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.CallDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Cửa sổ cuộc gọi: video đối phương, camera của mình, thời lượng và các nút điều khiển. */
public class VideoCallFrame extends JFrame {
    private static final Color VIDEO_BACKGROUND = new Color(16, 32, 52);
    private static final Color VIDEO_TEXT = new Color(214, 226, 238);
    /** Không nhận frame mới quá thời gian này thì bỏ hình cũ đang đứng yên. */
    private static final long REMOTE_STALE_MILLIS = 3000;

    private final boolean video;
    private final String otherName;
    private final Runnable onEnd;
    private final JLabel statusLabel;
    private final JLabel timerLabel;
    private final JLabel noticeLabel;
    private final VideoPanel remoteVideo;
    private final VideoPanel localVideo;
    private final ControlButton micButton;
    private final ControlButton cameraButton;
    private final Timer clock;

    private Runnable micListener;
    private Runnable cameraListener;
    private long connectedAt;
    private long lastRemoteFrameAt;
    private boolean ending;
    private volatile boolean cameraOn = true;

    public VideoCallFrame(CallDTO call, String otherName, Runnable onEnd) {
        this.video = "VIDEO".equalsIgnoreCase(call.getType());
        this.otherName = otherName;
        this.onEnd = onEnd;

        setTitle("StudyConnect - " + (video ? "Cuộc gọi video" : "Cuộc gọi thoại") + " với " + otherName);
        setSize(video ? 1000 : 640, video ? 700 : 500);
        setMinimumSize(new Dimension(video ? 760 : 520, video ? 560 : 420));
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

        JLabel nameLabel = new JLabel(otherName);
        nameLabel.setFont(MainTheme.font(Font.BOLD, 24));
        nameLabel.setForeground(MainTheme.NAVY);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        timerLabel = new JLabel("00:00");
        timerLabel.setFont(MainTheme.font(Font.PLAIN, 16));
        timerLabel.setForeground(MainTheme.MUTED);
        timerLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        noticeLabel = new JLabel(" ");
        noticeLabel.setFont(MainTheme.font(Font.PLAIN, 13));
        noticeLabel.setForeground(MainTheme.DANGER);
        noticeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        info.add(Box.createVerticalGlue());
        info.add(nameLabel);
        info.add(Box.createVerticalStrut(6));
        info.add(timerLabel);
        info.add(Box.createVerticalStrut(4));
        info.add(noticeLabel);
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

        header.add(userInfo, BorderLayout.CENTER);
        header.add(statusWrapper, BorderLayout.EAST);

        MainTheme.RoundedPanel videoArea = new MainTheme.RoundedPanel(28);
        videoArea.setFill(Color.WHITE);
        videoArea.setLayout(new BorderLayout());
        videoArea.setBorder(new EmptyBorder(16, 16, 20, 20));

        if (video) {
            remoteVideo = new VideoPanel("Đang chờ " + otherName + "...", false, 22);
            localVideo = new VideoPanel("Đang mở camera...", true, 16);
            localVideo.setPreferredSize(new Dimension(240, 180));

            // Camera của mình nằm đè ở góc dưới bên phải khung video đối phương.
            remoteVideo.setLayout(new GridBagLayout());
            GridBagConstraints corner = new GridBagConstraints();
            corner.weightx = 1;
            corner.weighty = 1;
            corner.anchor = GridBagConstraints.SOUTHEAST;
            corner.insets = new Insets(0, 0, 14, 14);
            remoteVideo.add(localVideo, corner);
            videoArea.add(remoteVideo, BorderLayout.CENTER);
        } else {
            remoteVideo = null;
            localVideo = null;
            videoArea.add(createAudioPlaceholder(), BorderLayout.CENTER);
        }

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 32, 0));
        controls.setOpaque(false);

        micButton = new ControlButton(new MicIcon(27), "Tắt mic", MainTheme.NAVY);
        micButton.button.addActionListener(event -> {
            if (micListener != null) micListener.run();
        });
        controls.add(micButton);

        if (video) {
            cameraButton = new ControlButton(MainTheme.svgIcon(MainTheme.IconType.VIDEO, 27, Color.WHITE),
                    "Tắt camera", MainTheme.NAVY);
            cameraButton.button.addActionListener(event -> {
                if (cameraListener != null) cameraListener.run();
            });
            controls.add(cameraButton);
        } else {
            cameraButton = null;
        }

        ControlButton endButton = new ControlButton(MainTheme.svgIcon(MainTheme.IconType.PHONE, 27, Color.WHITE),
                "Kết thúc", MainTheme.DANGER);
        endButton.button.addActionListener(event -> requestEndCall());
        controls.add(endButton);

        root.add(header, BorderLayout.NORTH);
        root.add(videoArea, BorderLayout.CENTER);
        root.add(controls, BorderLayout.SOUTH);
        setContentPane(root);

        clock = new Timer(1000, event -> tick());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                requestEndCall();
            }
        });
    }

    private JComponent createAudioPlaceholder() {
        JPanel center = new JPanel(new GridBagLayout());
        center.setOpaque(false);

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));

        JLabel icon = new JLabel(MainTheme.svgIcon(MainTheme.IconType.PHONE, 65, MainTheme.NAVY));
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel title = new JLabel("Cuộc gọi thoại");
        title.setFont(MainTheme.font(Font.BOLD, 22));
        title.setForeground(MainTheme.TEXT);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        content.add(icon);
        content.add(Box.createVerticalStrut(16));
        content.add(title);
        center.add(content);
        return center;
    }

    public void setMicListener(Runnable listener) {
        micListener = listener;
    }

    public void setCameraListener(Runnable listener) {
        cameraListener = listener;
    }

    /** Cuộc gọi đã được nhận: bắt đầu tính thời lượng. */
    public void markConnected() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::markConnected);
            return;
        }
        if (connectedAt > 0) return;
        connectedAt = System.currentTimeMillis();
        statusLabel.setText(video ? "Đang gọi video" : "Đang gọi thoại");
        if (remoteVideo != null && !remoteVideo.hasImage()) {
            remoteVideo.showMessage("Đang chờ hình ảnh từ " + otherName + "...");
        }
        updateTimer();
        clock.start();
    }

    public void setCallStatus(String status) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setCallStatus(status));
            return;
        }
        statusLabel.setText(status);
    }

    /** Thông báo lỗi nhỏ dưới tên (ví dụ không mở được micro). */
    public void showNotice(String notice) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showNotice(notice));
            return;
        }
        noticeLabel.setText(notice == null || notice.isBlank() ? " " : notice);
    }

    public void setMicEnabled(boolean enabled) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setMicEnabled(enabled));
            return;
        }
        micButton.setCaption(enabled ? "Tắt mic" : "Bật mic");
        micButton.setButtonColor(enabled ? MainTheme.NAVY : MainTheme.DANGER);
    }

    /** Máy không có micro: nút mic không còn tác dụng. */
    public void setMicUnavailable() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::setMicUnavailable);
            return;
        }
        micButton.button.setEnabled(false);
        micButton.setCaption("Không có mic");
    }

    public void setCameraEnabled(boolean enabled) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setCameraEnabled(enabled));
            return;
        }
        cameraOn = enabled;
        if (cameraButton == null) return;
        cameraButton.setCaption(enabled ? "Tắt camera" : "Bật camera");
        cameraButton.setButtonColor(enabled ? MainTheme.NAVY : MainTheme.DANGER);
        localVideo.showMessage(enabled ? "Đang mở camera..." : "Camera đã tắt");
    }

    /** Thông báo trong khung camera của mình, ví dụ "Không mở được camera". Gọi từ luồng nào cũng được. */
    public void showLocalMessage(String message) {
        SwingUtilities.invokeLater(() -> {
            if (localVideo != null && cameraOn) localVideo.showMessage(message);
        });
    }

    /** Ảnh xem trước từ camera của mình. Gọi từ luồng nào cũng được. */
    public void showLocalFrame(BufferedImage image) {
        SwingUtilities.invokeLater(() -> {
            if (localVideo != null && cameraOn) localVideo.showImage(image);
        });
    }

    /** Ảnh nhận từ đối phương. Gọi từ luồng nào cũng được. */
    public void showRemoteFrame(BufferedImage image) {
        SwingUtilities.invokeLater(() -> {
            if (remoteVideo == null || !isDisplayable()) return;
            lastRemoteFrameAt = System.currentTimeMillis();
            remoteVideo.showImage(image);
        });
    }

    /** Hiện thông báo thay cho video đối phương (ví dụ Server không hỗ trợ video). */
    public void showRemoteMessage(String message) {
        SwingUtilities.invokeLater(() -> {
            if (remoteVideo != null) remoteVideo.showMessage(message);
        });
    }

    @Override
    public void dispose() {
        clock.stop();
        super.dispose();
    }

    private void tick() {
        updateTimer();
        if (remoteVideo != null && remoteVideo.hasImage()
                && System.currentTimeMillis() - lastRemoteFrameAt > REMOTE_STALE_MILLIS) {
            remoteVideo.showMessage("Không có hình ảnh từ " + otherName);
        }
    }

    private void updateTimer() {
        long seconds = (System.currentTimeMillis() - connectedAt) / 1000;
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        timerLabel.setText(hours > 0
                ? String.format("%d:%02d:%02d", hours, minutes, secs)
                : String.format("%02d:%02d", minutes, secs));
    }

    private void requestEndCall() {
        if (ending) return;
        ending = true;
        clock.stop();
        if (onEnd != null) onEnd.run();
    }

    /** Khung hiển thị ảnh co giãn vừa khung, giữ tỉ lệ; không có ảnh thì hiện thông báo. */
    private static final class VideoPanel extends JPanel {
        private final boolean mirror;
        private final int arc;
        private BufferedImage image;
        private String message;

        VideoPanel(String message, boolean mirror, int arc) {
            this.message = message;
            this.mirror = mirror;
            this.arc = arc;
            setOpaque(false);
        }

        void showImage(BufferedImage next) {
            image = next;
            repaint();
        }

        void showMessage(String text) {
            image = null;
            message = text;
            repaint();
        }

        boolean hasImage() {
            return image != null;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            int width = getWidth();
            int height = getHeight();
            Shape shape = new RoundRectangle2D.Float(0, 0, width, height, arc, arc);
            g.setColor(VIDEO_BACKGROUND);
            g.fill(shape);

            if (image != null) {
                double scale = Math.min(width / (double) image.getWidth(), height / (double) image.getHeight());
                int drawWidth = (int) Math.round(image.getWidth() * scale);
                int drawHeight = (int) Math.round(image.getHeight() * scale);
                int x = (width - drawWidth) / 2;
                int y = (height - drawHeight) / 2;
                Graphics2D imageGraphics = (Graphics2D) g.create();
                imageGraphics.clip(shape);
                // Camera của mình hiển thị như soi gương.
                int left = mirror ? x + drawWidth : x;
                int right = mirror ? x : x + drawWidth;
                imageGraphics.drawImage(image, left, y, right, y + drawHeight,
                        0, 0, image.getWidth(), image.getHeight(), null);
                imageGraphics.dispose();
            } else if (message != null && !message.isBlank()) {
                g.setFont(MainTheme.font(Font.PLAIN, height < 250 ? 13 : 16));
                g.setColor(VIDEO_TEXT);
                FontMetrics metrics = g.getFontMetrics();
                g.drawString(message, (width - metrics.stringWidth(message)) / 2,
                        (height - metrics.getHeight()) / 2 + metrics.getAscent());
            }

            if (mirror) {
                g.setColor(new Color(255, 255, 255, 170));
                g.setStroke(new BasicStroke(2f));
                g.draw(new RoundRectangle2D.Float(1, 1, width - 2, height - 2, arc, arc));
            }
            g.dispose();
        }
    }

    /** Biểu tượng micro vẽ bằng Java2D (bộ icon SVG của ứng dụng không có micro). */
    private static final class MicIcon implements Icon {
        private final int size;

        MicIcon(int size) {
            this.size = size;
        }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(x, y);
            g.scale(size / 24.0, size / 24.0);
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new RoundRectangle2D.Float(9, 2, 6, 12, 6, 6));
            g.draw(new Arc2D.Float(5, 6, 14, 12, 180, 180, Arc2D.OPEN));
            g.draw(new Line2D.Float(12, 18, 12, 22));
            g.draw(new Line2D.Float(8, 22, 16, 22));
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }

    private static class ControlButton extends JPanel {

        private final JButton button;
        private final JLabel caption;

        ControlButton(Icon icon, String text, Color color) {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

            button = new JButton(icon);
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
