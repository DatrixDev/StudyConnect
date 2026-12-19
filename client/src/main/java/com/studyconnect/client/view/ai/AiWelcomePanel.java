package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.ui.DesignTokens;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.function.Consumer;

public class AiWelcomePanel extends JPanel {
    private final Consumer<String> onSuggestion;

    private final JPanel welcomeComposerHost = new JPanel(new BorderLayout());

    public AiWelcomePanel(Consumer<String> onSuggestion) {
        super(new BorderLayout());
        this.onSuggestion = onSuggestion;
        welcomeComposerHost.setOpaque(false);
        add(makeWelcome(), BorderLayout.CENTER);
    }
    public JPanel getComposerHost() {
        return welcomeComposerHost;
    }

    private JPanel featureCard(
            String title,
            String description,
            MainTheme.IconType icon,
            String prompt
    ) {
        MainTheme.RoundedPanel card =
                new MainTheme.RoundedPanel(18);

        card.setLayout(new BorderLayout());
        card.setFill(MainTheme.SURFACE);
        card.setBorder(new EmptyBorder(16, 18, 16, 18));

        card.setCursor(
                Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        );

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(
                new BoxLayout(content, BoxLayout.Y_AXIS)
        );

        MainTheme.RoundedPanel iconBox =
                new MainTheme.RoundedPanel(14);

        iconBox.setFill(MainTheme.MINT);
        iconBox.setLayout(new GridBagLayout());

        iconBox.setPreferredSize(new Dimension(44, 44));
        iconBox.setMaximumSize(new Dimension(44, 44));
        iconBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel iconLabel = new JLabel(
                MainTheme.svgIcon(icon, 25, MainTheme.TEAL)
        );

        iconBox.add(iconLabel);

        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(MainTheme.font(Font.BOLD, 16));
        titleLabel.setForeground(MainTheme.NAVY);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JTextArea descriptionArea = new JTextArea(description);

        descriptionArea.setFont(MainTheme.font(Font.PLAIN, 13));
        descriptionArea.setForeground(MainTheme.MUTED);
        descriptionArea.setOpaque(false);
        descriptionArea.setEditable(false);
        descriptionArea.setFocusable(false);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setRows(3);
        descriptionArea.setColumns(17);
        descriptionArea.setBorder(null);

        descriptionArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        descriptionArea.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 65)
        );

        content.add(iconBox);
        content.add(Box.createVerticalStrut(10));
        content.add(titleLabel);
        content.add(Box.createVerticalStrut(7));
        content.add(descriptionArea);

        card.add(content, BorderLayout.CENTER);

        MouseAdapter click = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                onSuggestion.accept(prompt);
            }
        };

        card.addMouseListener(click);
        content.addMouseListener(click);
        iconBox.addMouseListener(click);
        iconLabel.addMouseListener(click);
        titleLabel.addMouseListener(click);
        descriptionArea.addMouseListener(click);

        return card;
    }
    private JPanel makeWelcome() {
        JPanel outer = new WavePanel();
        outer.setLayout(new GridBagLayout());

        JPanel inner = vertical();
        inner.setOpaque(false);
        inner.setBorder(new EmptyBorder(20, 20, 20, 20));
        inner.setPreferredSize(new Dimension(790, 610));

        JLabel orb = new JLabel(new AiOrbIcon(126));
        orb.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel hello = new JLabel(
                "Xin chào! Mình là NEXORA AI",
                SwingConstants.CENTER
        );
        hello.setFont(MainTheme.font(Font.BOLD, 29));
        hello.setForeground(MainTheme.NAVY);
        hello.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel subtitle = new JLabel(
                "Hôm nay bạn muốn hỏi gì về bài viết, tài liệu hay nhóm học tập?",
                SwingConstants.CENTER
        );
        subtitle.setFont(MainTheme.font(Font.PLAIN, 15));
        subtitle.setForeground(MainTheme.MUTED);
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);

        welcomeComposerHost.setAlignmentX(Component.CENTER_ALIGNMENT);
        welcomeComposerHost.setPreferredSize(new Dimension(750, 145));
        welcomeComposerHost.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 145)
        );

        JPanel cards = new JPanel(new GridLayout(1, 3, 14, 0));
        cards.setOpaque(false);
        cards.setAlignmentX(Component.CENTER_ALIGNMENT);
        cards.setPreferredSize(new Dimension(750, 175));
        cards.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 175)
        );
        cards.add(featureCard(
                "Tóm tắt tài liệu",
                "Rút gọn nội dung chính, ý quan trọng và kết luận.",
                MainTheme.IconType.DOCUMENT,
                "Tóm tắt nội dung tài liệu"
        ));

        cards.add(featureCard(
                "Hỏi theo ngữ cảnh",
                "Đặt câu hỏi dựa trên tài liệu và bài viết đang học.",
                MainTheme.IconType.CHAT,
                "Giải thích nội dung bài viết"
        ));

        cards.add(featureCard(
                "Kiểm tra kiến thức",
                "Tạo câu hỏi ôn tập và trắc nghiệm.",
                MainTheme.IconType.DOCUMENT,
                "Tạo câu hỏi ôn tập"
        ));

        inner.add(orb);
        inner.add(Box.createVerticalStrut(10));
        inner.add(hello);
        inner.add(Box.createVerticalStrut(8));
        inner.add(subtitle);
        inner.add(Box.createVerticalStrut(24));
        inner.add(welcomeComposerHost);
        inner.add(Box.createVerticalStrut(22));
        inner.add(cards);

        outer.add(inner);

        return outer;
    }

    private static final class AiOrbIcon implements Icon {
        private final int size;

        AiOrbIcon(int size) {
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            int d = size - 30;
            int cx = x + size / 2;
            int cy = y + size / 2;

            for (int i = 12; i >= 1; i--) {
                g2.setColor(DesignTokens.alpha(MainTheme.TEAL, 5));
                g2.fillOval(
                        cx - d / 2 - i,
                        cy - d / 2 - i,
                        d + 2 * i,
                        d + 2 * i
                );
            }

            g2.setPaint(new GradientPaint(
                    cx - d / 2, cy - d / 2,
                    MainTheme.MINT,
                    cx + d / 2, cy + d / 2,
                    MainTheme.TEAL
            ));

            g2.fillOval(cx - d / 2, cy - d / 2, d, d);

            g2.setColor(DesignTokens.alpha(MainTheme.SURFACE, 190));
            g2.setStroke(new BasicStroke(2f));
            g2.drawOval(cx - d / 2, cy - d / 2, d, d);

            g2.setColor(MainTheme.ON_PRIMARY);

            Path2D left = new Path2D.Double();
            left.moveTo(cx - 2, cy - 13);
            left.quadTo(cx - 16, cy - 23, cx - 24, cy - 17);
            left.lineTo(cx - 24, cy + 13);
            left.quadTo(cx - 13, cy + 8, cx - 2, cy + 17);
            left.closePath();
            g2.fill(left);

            Path2D right = new Path2D.Double();
            right.moveTo(cx + 2, cy - 13);
            right.quadTo(cx + 16, cy - 23, cx + 24, cy - 17);
            right.lineTo(cx + 24, cy + 13);
            right.quadTo(cx + 13, cy + 8, cx + 2, cy + 17);
            right.closePath();
            g2.fill(right);

            g2.dispose();
        }
    }
    private static final class WavePanel extends JPanel {

        WavePanel() {
            setBackground(MainTheme.SURFACE);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            int w = getWidth();
            int h = getHeight();

            Path2D top = new Path2D.Double();
            top.moveTo(0, 0);
            top.lineTo(w, 0);
            top.lineTo(w, 75);
            top.curveTo(
                    w * 0.75, 145,
                    w * 0.50, 10,
                    w * 0.25, 85
            );
            top.curveTo(
                    w * 0.12, 120,
                    w * 0.06, 70,
                    0, 90
            );
            top.closePath();

            g2.setPaint(new GradientPaint(
                    0, 0, DesignTokens.alpha(MainTheme.TEAL, 10),
                    w, 120, DesignTokens.alpha(MainTheme.TEAL, 90)
            ));
            g2.fill(top);

            Path2D bottom = new Path2D.Double();
            bottom.moveTo(0, h - 85);
            bottom.curveTo(
                    w * 0.25, h - 15,
                    w * 0.55, h + 15,
                    w, h - 90
            );
            bottom.lineTo(w, h);
            bottom.lineTo(0, h);
            bottom.closePath();

            g2.setPaint(new GradientPaint(
                    0, h - 100, DesignTokens.alpha(MainTheme.TEAL, 18),
                    w, h, DesignTokens.alpha(MainTheme.TEAL, 98)
            ));
            g2.fill(bottom);

            g2.dispose();
        }
    }

    private static JPanel vertical() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS)
        );
        return panel;
    }

}
