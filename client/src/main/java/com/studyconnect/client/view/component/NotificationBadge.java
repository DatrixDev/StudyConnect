package com.studyconnect.client.view.component;

import javax.swing.*;
import java.awt.*;

public class NotificationBadge extends JComponent {
    private String text;

    public NotificationBadge(int count) {
        setCount(count);
    }

    public void setCount(int count) {
        text = badgeText(count);
        Dimension size = new Dimension(text != null && text.length() > 2 ? 32 : 24, 24);
        setPreferredSize(size);
        setMinimumSize(size);
        setMaximumSize(size);
        setVisible(text != null);
        revalidate();
        repaint();
    }

    /** Số hiển thị trên huy hiệu: null khi không có gì chưa đọc, tối đa "99+". */
    public static String badgeText(int count) {
        if (count <= 0) {
            return null;
        }
        return count > 99 ? "99+" : String.valueOf(count);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        if (text == null) {
            return;
        }
        int diameter = Math.min(getWidth(), getHeight());
        drawBadge(
                (Graphics2D) graphics,
                text,
                getWidth() - diameter, 0,
                diameter
        );
    }

    public static void drawBadge(Graphics2D g, String text,
                                 int x, int y, int diameter) {
        Graphics2D g2 = (Graphics2D) g.create();

        g2.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON
        );

        g2.setFont(MainTheme.font(Font.BOLD, text.length() > 2 ? 10 : 12));
        FontMetrics fm = g2.getFontMetrics();
        // Mở rộng thành viên thuốc khi chữ dài hơn đường kính (ví dụ "99+").
        int width = Math.max(diameter, fm.stringWidth(text) + 8);
        int left = x + diameter - width;

        g2.setColor(MainTheme.DANGER);
        g2.fillRoundRect(left, y, width, diameter, diameter, diameter);

        g2.setColor(Color.WHITE);
        int textX = left + (width - fm.stringWidth(text)) / 2;
        int textY = y + (diameter - fm.getHeight()) / 2 + fm.getAscent();

        g2.drawString(text, textX, textY);
        g2.dispose();
    }
}
