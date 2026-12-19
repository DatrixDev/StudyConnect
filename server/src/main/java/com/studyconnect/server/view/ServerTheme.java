package com.studyconnect.server.view;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.StateView;
import com.studyconnect.common.ui.DesignTokens.Token;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;

public final class ServerTheme {
    public static final Color NAVY = DesignTokens.color(Token.HEADING);
    public static final Color TEAL = DesignTokens.color(Token.PRIMARY);
    public static final Color TEAL_DARK = DesignTokens.color(Token.PRIMARY_STRONG);
    public static final Color MINT = DesignTokens.color(Token.PRIMARY_SOFT);
    public static final Color BACKGROUND = DesignTokens.color(Token.BACKGROUND);
    public static final Color TEXT = DesignTokens.color(Token.TEXT);
    public static final Color MUTED = DesignTokens.color(Token.TEXT_MUTED);
    public static final Color BORDER = DesignTokens.color(Token.BORDER);
    public static final Color SUCCESS = DesignTokens.color(Token.SUCCESS);
    public static final Color DANGER = DesignTokens.color(Token.DANGER);
    public static final Color SURFACE = DesignTokens.color(Token.SURFACE);
    public static final Color SURFACE_ALT = DesignTokens.color(Token.SURFACE_ALT);
    public static final Color SURFACE_SUNKEN = DesignTokens.color(Token.SURFACE_SUNKEN);
    public static final Color HOVER = DesignTokens.color(Token.HOVER);
    public static final Color SELECTED = DesignTokens.color(Token.SELECTED);
    public static final Color BORDER_STRONG = DesignTokens.color(Token.BORDER_STRONG);
    public static final Color DIVIDER = DesignTokens.color(Token.DIVIDER);
    public static final Color PLACEHOLDER = DesignTokens.color(Token.PLACEHOLDER);
    public static final Color PRIMARY_HOVER = DesignTokens.color(Token.PRIMARY_HOVER);
    public static final Color DISABLED = DesignTokens.color(Token.DISABLED);
    public static final Color ON_PRIMARY = DesignTokens.color(Token.ON_PRIMARY);
    public static final Color SUCCESS_SOFT = DesignTokens.color(Token.SUCCESS_SOFT);
    public static final Color WARNING = DesignTokens.color(Token.WARNING);
    public static final Color WARNING_SOFT = DesignTokens.color(Token.WARNING_SOFT);
    public static final Color DANGER_SOFT = DesignTokens.color(Token.DANGER_SOFT);
    public static final Color DANGER_SOLID = DesignTokens.color(Token.DANGER_SOLID);
    public static final Color SUCCESS_SOLID = DesignTokens.color(Token.SUCCESS_SOLID);
    public static final Color INFO = DesignTokens.color(Token.INFO);
    public static final Color INFO_SOFT = DesignTokens.color(Token.INFO_SOFT);
    public static final Color SHADOW = DesignTokens.color(Token.SHADOW);
    public static final Color SCRIM = DesignTokens.color(Token.SCRIM);
    public static final Color MEDIA_BACKGROUND = DesignTokens.color(Token.MEDIA_BACKGROUND);
    public static final Color MEDIA_SURFACE = DesignTokens.color(Token.MEDIA_SURFACE);
    public static final Color MEDIA_CONTROL = DesignTokens.color(Token.MEDIA_CONTROL);
    public static final Color ON_MEDIA = DesignTokens.color(Token.ON_MEDIA);
    public static final Color ON_MEDIA_MUTED = DesignTokens.color(Token.ON_MEDIA_MUTED);
    public static final Color MEDIA_ACTIVE = DesignTokens.color(Token.MEDIA_ACTIVE);
    public static final Color MEDIA_ALERT = DesignTokens.color(Token.MEDIA_ALERT);

    private ServerTheme() {
    }

    public static Font font(int style, int size) {
        return DesignTokens.font(style, size);
    }

    public static Icon icon(String name, int size, Color color) {
        URL resource = ServerTheme.class.getResource(
                "/server-icons/" + name + ".svg"
        );
        if (resource == null) {
            return UIManager.getIcon("Tree.leafIcon");
        }
        FlatSVGIcon icon = new FlatSVGIcon(resource).derive(size, size);
        icon.setColorFilter(new FlatSVGIcon.ColorFilter(ignored -> color));
        return icon;
    }

    public static Icon imageIcon(
            String resourcePath,
            int width,
            int height
    ) {
        URL resource = ServerTheme.class.getResource(
                resourcePath
        );

        if (resource == null) {
            System.err.println(
                    "Không tìm thấy hình ảnh: "
                            + resourcePath
            );

            return UIManager.getIcon(
                    "OptionPane.informationIcon"
            );
        }

        try {
            BufferedImage source = ImageIO.read(resource);

            if (source == null) {
                throw new IOException(
                        "Không thể đọc hình ảnh"
                );
            }

            BufferedImage scaled = new BufferedImage(
                    width,
                    height,
                    BufferedImage.TYPE_INT_ARGB
            );

            Graphics2D graphics = scaled.createGraphics();

            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC
            );
            graphics.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );
            graphics.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            double scale = Math.min(
                    (double) width / source.getWidth(),
                    (double) height / source.getHeight()
            );

            int scaledWidth = Math.max(
                    1,
                    (int) Math.round(
                            source.getWidth() * scale
                    )
            );

            int scaledHeight = Math.max(
                    1,
                    (int) Math.round(
                            source.getHeight() * scale
                    )
            );

            int x = (width - scaledWidth) / 2;
            int y = (height - scaledHeight) / 2;

            graphics.drawImage(
                    source,
                    x,
                    y,
                    scaledWidth,
                    scaledHeight,
                    null
            );

            graphics.dispose();

            return new ImageIcon(scaled);

        } catch (IOException exception) {
            System.err.println(
                    "Không thể tải hình ảnh "
                            + resourcePath
                            + ": "
                            + exception.getMessage()
            );

            return UIManager.getIcon(
                    "OptionPane.informationIcon"
            );
        }
    }

    public static JPanel card(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setBackground(SURFACE);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(14, 16, 14, 16)
        ));
        return panel;
    }

    public static JButton primaryButton(String text) {
        JButton button = new JButton(text);
        button.setFont(font(Font.BOLD, 13));
        button.setForeground(ON_PRIMARY);
        button.setBackground(TEAL);
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(9, 16, 9, 16));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    public static JButton secondaryButton(String text) {
        JButton button = new JButton(text);
        button.setFont(font(Font.BOLD, 13));
        button.setForeground(NAVY);
        button.setBackground(SURFACE);
        button.setFocusPainted(false);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(8, 14, 8, 14)
        ));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    private static final java.time.format.DateTimeFormatter DATE_TIME =
            java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");


    public static String formatTime(long epochMillis) {
        if (epochMillis <= 0) return "--";
        return java.time.Instant.ofEpochMilli(epochMillis)
                .atZone(java.time.ZoneId.systemDefault()).format(DATE_TIME);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit]);
    }

    public static String formatDuration(long millis) {
        long seconds = Math.max(0, millis / 1000);
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3600;
        long minutes = seconds % 3600 / 60;
        if (days > 0) return days + " ngày " + hours + " giờ";
        if (hours > 0) return hours + " giờ " + minutes + " phút";
        if (minutes > 0) return minutes + " phút " + seconds % 60 + " giây";
        return seconds % 60 + " giây";
    }


    public static void showDetail(Component parent, String title, String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(font(Font.PLAIN, 13));
        area.setForeground(TEXT);
        area.setBorder(new EmptyBorder(8, 8, 8, 8));
        area.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(560, 360));
        JOptionPane.showMessageDialog(parent, scroll, title, JOptionPane.PLAIN_MESSAGE);
    }

    /**
     * Bảng nhỏ không dùng {@link DataTablePanel}: khi bảng không có dòng thì hiện trạng thái trống chung thay cho một
     * khung bảng rỗng (spec §36). Tự chuyển lại khi model có dữ liệu.
     */
    public static JComponent withEmptyState(JScrollPane scroll, JTable table, String title, String hint) {
        CardLayout layout = new CardLayout();
        JPanel host = new JPanel(layout);
        host.setOpaque(false);
        StateView state = new StateView().showEmpty(title, hint);
        state.setTextWidth(260);
        host.add(scroll, "table");
        host.add(state, "state");
        Runnable update = () -> layout.show(host, table.getRowCount() == 0 ? "state" : "table");
        table.getModel().addTableModelListener(event -> SwingUtilities.invokeLater(update));
        update.run();
        return host;
    }

    public static void configureTable(JTable table) {
        table.setRowHeight(34);
        table.setShowVerticalLines(false);
        table.setGridColor(DIVIDER);
        table.setSelectionBackground(SELECTED);
        table.setSelectionForeground(TEXT);
        table.setFont(font(Font.PLAIN, 13));
        table.getTableHeader().setFont(font(Font.BOLD, 12));
        table.getTableHeader().setBackground(SURFACE_SUNKEN);
        table.getTableHeader().setForeground(NAVY);
        table.setFillsViewportHeight(true);
    }
}
