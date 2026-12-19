package com.studyconnect.client.view.component;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.DesignTokens.Token;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.net.URL;

public final class MainTheme {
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

    private MainTheme() { }
    public static Font font(int style, int size) {
        return DesignTokens.font(style, size);
    }

    public enum IconType {

        HOME("home.svg"),
        CHAT("message-circle.svg"),
        GROUP("group.svg"),
        DOCUMENT("file.svg"),
        USER("user.svg"),
        SEARCH("search.svg"),
        BELL("bell.svg"),
        IMAGE("image.svg"),
        POLL("chart-bar.svg"),
        SMILE("smile.svg"),
        SEND("send.svg"),
        EDIT("square-pen.svg"),
        SHARE("share-2.svg"),
        MORE("ellipsis.svg"),
        LIKE("thumbs-up.svg"),
        COMMENT("message-circle.svg"),
        ATTACH("paperclip.svg"),
        VIDEO("video.svg"),
        PHONE("phone.svg"),
        CALENDAR("calendar-days.svg"),
        SUN("sun.svg"),
        MOON("moon.svg"),
        SPARKLES("sparkles.svg"),
        GRADUATION_CAP("graduation-cap.svg"),
        FLAG("flag.svg");

        private final String fileName;

        IconType(String fileName) {
            this.fileName = fileName;
        }

        public String getResourcePath() {
            return "/icons/" + fileName;
        }
    }

    public static class RoundedPanel extends JPanel {
        private final int radius;
        private Color fill = SURFACE;
        public RoundedPanel(int radius) { this.radius = radius; setOpaque(false); }
        public void setFill(Color fill) { this.fill = fill; repaint(); }
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = quality(graphics);
            g.setColor(SHADOW);
            g.fillRoundRect(3, 4, Math.max(0, getWidth() - 5), Math.max(0, getHeight() - 5), radius, radius);
            g.setColor(fill);
            g.fillRoundRect(0, 0, Math.max(0, getWidth() - 4), Math.max(0, getHeight() - 4), radius, radius);
            g.setColor(BORDER);
            g.drawRoundRect(0, 0, Math.max(0, getWidth() - 5), Math.max(0, getHeight() - 5), radius, radius);
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    public static Icon svgIcon(
            IconType type,
            int size,
            Color color
    ) {
        URL resource = MainTheme.class.getResource(
                type.getResourcePath()
        );

        if (resource == null) {
            System.err.println(
                    "Không tìm thấy icon: "
                            + type.getResourcePath()
            );

            
            return new EmptyIcon(size, size);
        }

        FlatSVGIcon icon = new FlatSVGIcon(resource)
                .derive(size, size);

        
        icon.setColorFilter(
                new FlatSVGIcon.ColorFilter(
                        originalColor -> color
                )
        );

        return icon;
    }

    public static JButton iconButton(
            IconType type,
            int size,
            Color color,
            String tooltip
    ) {
        JButton button = new JButton(
                svgIcon(type, size, color)
        );

        button.setToolTipText(tooltip);
        button.setBorder(
                new EmptyBorder(7, 9, 7, 9)
        );

        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setOpaque(false);

        button.setCursor(
                Cursor.getPredefinedCursor(
                        Cursor.HAND_CURSOR
                )
        );

        button.putClientProperty(
                "JButton.buttonType",
                "borderless"
        );

        return button;
    }

    public static JButton textButton(String text, boolean primary) {
        JButton button = new JButton(text) {
            protected void paintComponent(Graphics graphics) {
                if (primary) {
                    Graphics2D g = quality(graphics);
                    // Nút chính bị vô hiệu dùng nền chìm để chữ mờ vẫn đọc được và không trông như bấm được.
                    g.setColor(!isEnabled() ? SURFACE_SUNKEN : getModel().isRollover() ? PRIMARY_HOVER : TEAL);
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                    g.dispose();
                }
                super.paintComponent(graphics);
            }
        };
        button.setFont(font(Font.BOLD, 14));
        button.setForeground(primary ? ON_PRIMARY : TEAL_DARK);
        button.setBorder(new EmptyBorder(10, 16, 10, 16));
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    public static JScrollPane scrollPane(Component view) {
        JScrollPane scroll = new JScrollPane(view);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(7, 0));
        return scroll;
    }

    public static class SearchField extends JTextField {

        private final String placeholder;
        private final Icon searchIcon;

        public SearchField(String placeholder) {
            this.placeholder = placeholder;

            this.searchIcon = svgIcon(
                    IconType.SEARCH,
                    16,
                    NAVY
            );

            setFont(font(Font.PLAIN, 14));
            setForeground(TEXT);
            setCaretColor(TEAL);
            setOpaque(false);

            
            setBorder(
                    new EmptyBorder(0, 46, 0, 15)
            );

            setPreferredSize(
                    new Dimension(600, 42)
            );
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = quality(graphics);

            
            g.setColor(SURFACE);

            g.fill(
                    new RoundRectangle2D.Double(
                            0.5,
                            0.5,
                            Math.max(0, getWidth() - 1.5),
                            Math.max(0, getHeight() - 1.5),
                            14,
                            14
                    )
            );

            
            g.setColor(
                    hasFocus()
                            ? TEAL
                            : BORDER
            );

            g.draw(
                    new RoundRectangle2D.Double(
                            1,
                            1,
                            Math.max(0, getWidth() - 2.5),
                            Math.max(0, getHeight() - 2.5),
                            14,
                            14
                    )
            );

            g.dispose();

            
            super.paintComponent(graphics);

            
            int iconX = 16;

            int iconY =
                    (getHeight()
                            - searchIcon.getIconHeight())
                            / 2;

            searchIcon.paintIcon(
                    this,
                    graphics,
                    iconX,
                    iconY
            );

            
            if (getText().isEmpty() && !hasFocus()) {
                Graphics2D placeholderGraphics =
                        quality(graphics);

                placeholderGraphics.setFont(getFont());
                placeholderGraphics.setColor(MUTED);

                FontMetrics metrics =
                        placeholderGraphics.getFontMetrics();

                int textY =
                        (getHeight() - metrics.getHeight())
                                / 2
                                + metrics.getAscent();

                placeholderGraphics.drawString(
                        placeholder,
                        46,
                        textY
                );

                placeholderGraphics.dispose();
            }
        }

        @Override
        protected void paintBorder(Graphics graphics) {
        }
    }

    public static class VerticalPanel extends JPanel implements Scrollable {
        public VerticalPanel() { setLayout(new BoxLayout(this, BoxLayout.Y_AXIS)); setOpaque(false); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 100; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }


    private static class EmptyIcon implements Icon {

        private final int width;
        private final int height;

        private EmptyIcon(int width, int height) {
            this.width = width;
            this.height = height;
        }

        @Override
        public int getIconWidth() {
            return width;
        }

        @Override
        public int getIconHeight() {
            return height;
        }

        @Override
        public void paintIcon(
                Component component,
                Graphics graphics,
                int x,
                int y
        ) {
        }
    }

    public static void installHover(JComponent component) {
        component.addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) { component.repaint(); }
            public void mouseExited(MouseEvent e) { component.repaint(); }
        });
    }

    private static Graphics2D quality(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }
}
