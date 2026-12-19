package com.studyconnect.client.view.call;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;


public class GroupCallFrame extends JFrame {
    private static final Color VIDEO_BACKGROUND = new Color(16, 32, 52);
    private static final Color VIDEO_TEXT = new Color(214, 226, 238);
    private static final Color SPEAKING = new Color(46, 204, 113);
    private static final long STALE_MILLIS = 3000;

    private final long selfUserId;
    private final boolean video;
    private final Runnable onLeave;
    private final JLabel statusLabel = new JLabel("Đang kết nối...");
    private final JLabel timerLabel = new JLabel("00:00");
    private final JLabel noticeLabel = new JLabel(" ");
    private final JPanel grid = new JPanel();
    private final DefaultListModel<String> participantModel = new DefaultListModel<>();
    private final Map<Long, Tile> tiles = new LinkedHashMap<>();
    private final JButton micButton = new JButton("Tắt mic");
    private final JButton cameraButton = new JButton("Tắt camera");
    private final JButton leaveButton = new JButton("Rời cuộc gọi");
    private final JButton endAllButton = new JButton("Kết thúc cho mọi người");
    private final Timer clock;
    private Runnable micListener;
    private Runnable cameraListener;
    private Runnable endAllListener;
    private long connectedAt;
    private boolean leaving;

    public GroupCallFrame(GroupCallDTO call, long selfUserId, String selfName, boolean canEndForAll, Runnable onLeave) {
        this.selfUserId = selfUserId;
        this.video = call.isVideo();
        this.onLeave = onLeave;
        String groupName = call.getGroupName() == null || call.getGroupName().isBlank() ? "Nhóm" : call.getGroupName();
        setTitle("StudyConnect - " + (video ? "Gọi video nhóm" : "Gọi thoại nhóm") + " · " + groupName);
        setSize(video ? 1100 : 820, video ? 720 : 560);
        setMinimumSize(new Dimension(760, 520));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(MainTheme.BACKGROUND);
        root.setBorder(new EmptyBorder(18, 22, 18, 22));

        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setOpaque(false);
        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        JLabel nameLabel = new JLabel(groupName);
        nameLabel.setFont(MainTheme.font(Font.BOLD, 22));
        nameLabel.setForeground(MainTheme.NAVY);
        timerLabel.setFont(MainTheme.font(Font.PLAIN, 14));
        timerLabel.setForeground(MainTheme.MUTED);
        noticeLabel.setFont(MainTheme.font(Font.PLAIN, 13));
        noticeLabel.setForeground(MainTheme.DANGER);
        info.add(nameLabel);
        info.add(Box.createVerticalStrut(4));
        info.add(timerLabel);
        info.add(Box.createVerticalStrut(2));
        info.add(noticeLabel);
        header.add(info, BorderLayout.CENTER);
        statusLabel.setFont(MainTheme.font(Font.BOLD, 14));
        statusLabel.setForeground(MainTheme.TEAL);
        statusLabel.setBorder(new EmptyBorder(10, 16, 10, 16));
        MainTheme.RoundedPanel statusPanel = new MainTheme.RoundedPanel(22);
        statusPanel.setFill(MainTheme.MINT);
        statusPanel.setLayout(new BorderLayout());
        statusPanel.add(statusLabel);
        JPanel statusWrapper = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 6));
        statusWrapper.setOpaque(false);
        statusWrapper.add(statusPanel);
        header.add(statusWrapper, BorderLayout.EAST);

        grid.setOpaque(false);
        MainTheme.RoundedPanel stage = new MainTheme.RoundedPanel(24);
        stage.setFill(Color.WHITE);
        stage.setLayout(new BorderLayout());
        stage.setBorder(new EmptyBorder(12, 12, 12, 12));
        stage.add(grid, BorderLayout.CENTER);

        JList<String> participantList = new JList<>(participantModel);
        participantList.setFont(MainTheme.font(Font.PLAIN, 13));
        participantList.setFocusable(false);
        JScrollPane participantScroll = new JScrollPane(participantList);
        participantScroll.setPreferredSize(new Dimension(230, 200));
        participantScroll.setBorder(BorderFactory.createTitledBorder("Thành viên nhóm"));

        JPanel center = new JPanel(new BorderLayout(12, 0));
        center.setOpaque(false);
        center.add(stage, BorderLayout.CENTER);
        center.add(participantScroll, BorderLayout.EAST);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 0));
        controls.setOpaque(false);
        styleControl(micButton, MainTheme.NAVY);
        micButton.addActionListener(event -> {
            if (micListener != null) micListener.run();
        });
        controls.add(micButton);
        if (video) {
            styleControl(cameraButton, MainTheme.NAVY);
            cameraButton.addActionListener(event -> {
                if (cameraListener != null) cameraListener.run();
            });
            controls.add(cameraButton);
        }
        styleControl(leaveButton, MainTheme.DANGER);
        leaveButton.addActionListener(event -> requestLeave());
        controls.add(leaveButton);
        if (canEndForAll) {
            styleControl(endAllButton, new Color(120, 30, 30));
            endAllButton.setToolTipText("Người bắt đầu, chủ nhóm hoặc quản trị viên nhóm có thể kết thúc cho mọi người");
            endAllButton.addActionListener(event -> {
                int choice = JOptionPane.showConfirmDialog(this, "Kết thúc cuộc gọi cho tất cả thành viên?",
                        "Kết thúc cuộc gọi nhóm", JOptionPane.YES_NO_OPTION);
                if (choice == JOptionPane.YES_OPTION && endAllListener != null) endAllListener.run();
            });
            controls.add(endAllButton);
        }

        root.add(header, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        root.add(controls, BorderLayout.SOUTH);
        setContentPane(root);

        tiles.put(selfUserId, new Tile(selfUserId, (selfName == null ? "Bạn" : selfName) + " (Bạn)", true));
        clock = new Timer(1000, event -> tick());
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                requestLeave();
            }
        });
        updateCall(call);
    }

    private static void styleControl(JButton button, Color color) {
        button.setFont(MainTheme.font(Font.BOLD, 13));
        button.setForeground(Color.WHITE);
        button.setBackground(color);
        button.putClientProperty("JButton.buttonType", "roundRect");
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(12, 20, 12, 20));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    public void setMicListener(Runnable listener) {
        micListener = listener;
    }

    public void setCameraListener(Runnable listener) {
        cameraListener = listener;
    }

    public void setEndForAllListener(Runnable listener) {
        endAllListener = listener;
    }

    public void markConnected() {
        onEdt(() -> {
            if (connectedAt == 0) {
                connectedAt = System.currentTimeMillis();
                clock.start();
            }
        });
    }

    
    public void updateCall(GroupCallDTO call) {
        onEdt(() -> {
            List<Long> joined = new ArrayList<>();
            participantModel.clear();
            for (GroupCallParticipantDTO participant : call.getParticipants()) {
                String name = participant.getDisplayName() == null ? "Người dùng #" + participant.getUserId()
                        : participant.getDisplayName();
                String suffix = participant.getUserId() == selfUserId ? " (Bạn)" : "";
                participantModel.addElement(name + suffix + " — " + stateText(participant));
                if (participant.isJoined() && participant.getUserId() != selfUserId) {
                    joined.add(participant.getUserId());
                    Tile tile = tiles.computeIfAbsent(participant.getUserId(),
                            id -> new Tile(id, name, false));
                    tile.micOff = !participant.isMicEnabled();
                    tile.cameraOff = video && !participant.isCameraEnabled();
                    if (tile.cameraOff) tile.image = null;
                }
            }
            tiles.keySet().removeIf(id -> id != selfUserId && !joined.contains(id));
            int count = call.joinedCount();
            statusLabel.setText(count + "/" + call.getMaxParticipants() + " người đang tham gia");
            statusLabel.setToolTipText("Mỗi cuộc gọi nhóm tối đa " + call.getMaxParticipants() + " người cùng lúc");
            layoutTiles();
        });
    }

    private void layoutTiles() {
        int count = tiles.size();
        int columns = count <= 1 ? 1 : count <= 4 ? 2 : count <= 6 ? 3 : 4;
        int rows = (count + columns - 1) / columns;
        grid.removeAll();
        grid.setLayout(new GridLayout(rows, columns, 10, 10));
        for (Tile tile : tiles.values()) grid.add(tile);
        grid.revalidate();
        grid.repaint();
    }

    public static String stateText(GroupCallParticipantDTO participant) {
        String state = participant.getState() == null ? "" : participant.getState();
        return switch (state) {
            case GroupCallParticipantDTO.JOINED -> participant.isMicEnabled() ? "đang tham gia" : "đang tham gia (tắt mic)";
            case GroupCallParticipantDTO.INVITED -> "đang được mời";
            case GroupCallParticipantDTO.DECLINED -> "đã từ chối";
            case GroupCallParticipantDTO.MISSED -> "bỏ lỡ";
            case GroupCallParticipantDTO.REMOVED -> "không còn trong nhóm";
            case GroupCallParticipantDTO.LEFT -> "MEDIA_TIMEOUT".equals(participant.getLeaveReason())
                    ? "mất kết nối media" : "DISCONNECTED".equals(participant.getLeaveReason())
                    ? "mất kết nối" : "đã rời";
            default -> state;
        };
    }

    public void showLocalFrame(BufferedImage image) {
        onEdt(() -> {
            Tile tile = tiles.get(selfUserId);
            if (tile != null && !tile.cameraOff) tile.showImage(image);
        });
    }

    public void showLocalMessage(String message) {
        onEdt(() -> {
            Tile tile = tiles.get(selfUserId);
            if (tile != null) {
                tile.image = null;
                tile.message = message;
                tile.repaint();
            }
        });
    }

    
    public void showRemoteFrame(long senderId, BufferedImage image) {
        onEdt(() -> {
            Tile tile = tiles.get(senderId);
            if (tile != null && senderId != selfUserId && !tile.cameraOff) tile.showImage(image);
        });
    }

    public void setSpeakers(Set<Long> speakers, boolean localSpeaking) {
        onEdt(() -> {
            long now = System.currentTimeMillis();
            for (Tile tile : tiles.values()) {
                boolean speaking = tile.userId == selfUserId ? localSpeaking : speakers.contains(tile.userId);
                boolean stale = tile.image != null && now - tile.lastFrameAt > STALE_MILLIS;
                if (stale) tile.image = null;
                if (tile.speaking != speaking || stale) {
                    tile.speaking = speaking;
                    tile.repaint();
                }
            }
        });
    }

    public void setMicEnabled(boolean enabled) {
        onEdt(() -> {
            micButton.setText(enabled ? "Tắt mic" : "Bật mic");
            micButton.setBackground(enabled ? MainTheme.NAVY : MainTheme.DANGER);
            Tile tile = tiles.get(selfUserId);
            if (tile != null) {
                tile.micOff = !enabled;
                tile.repaint();
            }
        });
    }

    public void setMicUnavailable() {
        onEdt(() -> {
            micButton.setEnabled(false);
            micButton.setText("Không có micro");
            showNotice("Không mở được micro — bạn vẫn nghe được mọi người");
        });
    }

    public void setCameraEnabled(boolean enabled) {
        onEdt(() -> {
            cameraButton.setText(enabled ? "Tắt camera" : "Bật camera");
            cameraButton.setBackground(enabled ? MainTheme.NAVY : MainTheme.DANGER);
            Tile tile = tiles.get(selfUserId);
            if (tile != null) {
                tile.cameraOff = !enabled;
                if (!enabled) tile.image = null;
                tile.message = enabled ? "Đang mở camera..." : null;
                tile.repaint();
            }
        });
    }

    public void showNotice(String notice) {
        onEdt(() -> noticeLabel.setText(notice == null || notice.isBlank() ? " " : notice));
    }

    public void setBusy(boolean busy) {
        onEdt(() -> {
            leaveButton.setEnabled(!busy);
            endAllButton.setEnabled(!busy);
        });
    }

    private void requestLeave() {
        if (leaving) return;
        leaving = true;
        if (onLeave != null) onLeave.run();
    }

    private void tick() {
        long seconds = Math.max(0, (System.currentTimeMillis() - connectedAt) / 1000);
        timerLabel.setText(String.format("%02d:%02d", seconds / 60, seconds % 60));
    }

    
    public int tileCount() {
        return tiles.size();
    }

    public boolean hasTileFor(long userId) {
        return tiles.containsKey(userId);
    }

    @Override
    public void dispose() {
        clock.stop();
        super.dispose();
    }

    private static void onEdt(Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) task.run();
        else SwingUtilities.invokeLater(task);
    }

    
    private static final class Tile extends JPanel {
        private final long userId;
        private final String name;
        private final boolean mirror;
        private BufferedImage image;
        private String message;
        private long lastFrameAt;
        private boolean speaking;
        private boolean micOff;
        private boolean cameraOff;

        Tile(long userId, String name, boolean mirror) {
            this.userId = userId;
            this.name = name;
            this.mirror = mirror;
            setOpaque(false);
            setPreferredSize(new Dimension(240, 180));
        }

        void showImage(BufferedImage next) {
            image = next;
            message = null;
            lastFrameAt = System.currentTimeMillis();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int width = getWidth();
            int height = getHeight();
            Shape shape = new RoundRectangle2D.Float(0, 0, width, height, 18, 18);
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
                int left = mirror ? x + drawWidth : x;
                int right = mirror ? x : x + drawWidth;
                imageGraphics.drawImage(image, left, y, right, y + drawHeight,
                        0, 0, image.getWidth(), image.getHeight(), null);
                imageGraphics.dispose();
            } else {
                int size = Math.max(40, Math.min(width, height) / 3);
                g.setColor(MainTheme.TEAL);
                g.fill(new Ellipse2D.Float((width - size) / 2f, (height - size) / 2f - 10, size, size));
                g.setColor(Color.WHITE);
                g.setFont(MainTheme.font(Font.BOLD, size / 2));
                String initials = initials(name);
                FontMetrics metrics = g.getFontMetrics();
                g.drawString(initials, (width - metrics.stringWidth(initials)) / 2,
                        (height - size) / 2 - 10 + (size - metrics.getHeight()) / 2 + metrics.getAscent());
                if (message != null && !message.isBlank()) {
                    g.setFont(MainTheme.font(Font.PLAIN, 12));
                    g.setColor(VIDEO_TEXT);
                    FontMetrics small = g.getFontMetrics();
                    g.drawString(message, (width - small.stringWidth(message)) / 2, height - 40);
                }
            }
            String label = name + (micOff ? "  · tắt mic" : "");
            g.setFont(MainTheme.font(Font.BOLD, 12));
            FontMetrics metrics = g.getFontMetrics();
            int labelWidth = Math.min(width - 16, metrics.stringWidth(label) + 16);
            g.setColor(new Color(0, 0, 0, 140));
            g.fillRoundRect(8, height - 30, labelWidth, 22, 10, 10);
            g.setColor(micOff ? new Color(255, 160, 160) : Color.WHITE);
            g.drawString(label, 16, height - 14);
            if (speaking) {
                g.setColor(SPEAKING);
                g.setStroke(new BasicStroke(4f));
                g.draw(new RoundRectangle2D.Float(2, 2, width - 4, height - 4, 18, 18));
            }
            g.dispose();
        }

        private static String initials(String value) {
            if (value == null || value.isBlank()) return "?";
            String[] parts = value.replace("(Bạn)", "").trim().split("\\s+");
            String first = parts[0].isEmpty() ? "?" : parts[0].substring(0, 1);
            String last = parts.length > 1 && !parts[parts.length - 1].isEmpty()
                    ? parts[parts.length - 1].substring(0, 1) : "";
            return (first + last).toUpperCase();
        }
    }
}
