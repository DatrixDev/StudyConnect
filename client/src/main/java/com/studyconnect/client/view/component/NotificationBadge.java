package com.studyconnect.client.view.component;

import javax.swing.*;
import java.awt.*;

public class NotificationBadge extends JComponent {
    private String text;

    public NotificationBadge(int count) {
        this.text = String.valueOf(count);
        setPreferredSize(new Dimension(24, 24));
        setMinimumSize(new Dimension(24, 24));
        setMaximumSize(new Dimension(24, 24));
    }

    public void setCount(int count) {
        text = String.valueOf(count);
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        drawBadge(
                (Graphics2D) graphics,
                text,
                0, 0,
                Math.min(getWidth(), getHeight())
        );
    }
    public static void drawBadge(Graphics2D g, String text,
                                 int x, int y, int diameter) {
        Graphics2D g2 = (Graphics2D) g.create();

        g2.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON
        );

        g2.setColor(MainTheme.DANGER);
        g2.fillOval(x, y, diameter, diameter);

        g2.setColor(Color.WHITE);
        g2.setFont(MainTheme.font(Font.BOLD, 12));

        FontMetrics fm = g2.getFontMetrics();
        int textX = x + (diameter - fm.stringWidth(text)) / 2;
        int textY = y + (diameter - fm.getHeight()) / 2 + fm.getAscent();

        g2.drawString(text, textX, textY);
        g2.dispose();
    }
}