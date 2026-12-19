package com.studyconnect.client.view.component;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.net.URL;

public final class MainTheme {
    public static final Color NAVY = new Color(7, 59, 112);
    public static final Color TEAL = new Color(0, 155, 131);
    public static final Color TEAL_DARK = new Color(0, 120, 102);
    public static final Color MINT = new Color(234, 248, 245);
    public static final Color BACKGROUND = new Color(245, 252, 250);
    public static final Color TEXT = new Color(18, 49, 83);
    public static final Color MUTED = new Color(113, 128, 150);
    public static final Color BORDER = new Color(207, 220, 231);
    public static final Color SUCCESS = new Color(16, 165, 87);
    public static final Color DANGER = new Color(239, 68, 68);

    private MainTheme() { }
    public static Font font(int style, int size) {
        return new Font("Segoe UI", style, size);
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
        GRADUATION_CAP("graduation-cap.svg");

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
        private Color fill = Color.WHITE;
        public RoundedPanel(int radius) { this.radius = radius; setOpaque(false); }
        public void setFill(Color fill) { this.fill = fill; repaint(); }
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = quality(graphics);
            g.setColor(new Color(7, 59, 112, 12));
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
                    g.setColor(getModel().isRollover() ? TEAL_DARK : TEAL);
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                    g.dispose();
                }
                super.paintComponent(graphics);
            }
        };
        button.setFont(font(Font.BOLD, 14));
        button.setForeground(primary ? Color.WHITE : TEAL_DARK);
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

            
            g.setColor(Color.WHITE);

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
