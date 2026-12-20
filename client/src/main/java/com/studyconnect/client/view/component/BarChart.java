package com.studyconnect.client.view.component;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** Biểu đồ cột nhóm đơn giản cho Client (cùng cách vẽ với GUI Server, không cần thư viện ngoài). */
public class BarChart extends JComponent {
    public record Series(String name, Color color, long[] values) {
    }

    private List<String> labels = List.of();
    private List<Series> series = List.of();
    private String emptyText = "Chưa có dữ liệu.";

    public BarChart() {
        setPreferredSize(new Dimension(560, 220));
        setMinimumSize(new Dimension(320, 180));
        setFont(MainTheme.font(Font.PLAIN, 11));
        getAccessibleContext().setAccessibleName("Biểu đồ");
    }

    /** JComponent trần không có AccessibleContext; biểu đồ cần tên và mô tả cho trình đọc màn hình. */
    @Override
    public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override
                public javax.accessibility.AccessibleRole getAccessibleRole() {
                    return javax.accessibility.AccessibleRole.PANEL;
                }
            };
        }
        return accessibleContext;
    }

    public void setData(List<String> labels, List<Series> series) {
        this.labels = labels == null ? List.of() : List.copyOf(labels);
        this.series = series == null ? List.of() : List.copyOf(series);
        StringBuilder description = new StringBuilder();
        for (Series item : this.series) {
            long total = 0;
            for (long value : item.values()) total += value;
            if (description.length() > 0) description.append(", ");
            description.append(item.name()).append(": ").append(total);
        }
        getAccessibleContext().setAccessibleDescription(description.toString());
        repaint();
    }

    public void setEmptyText(String text) {
        this.emptyText = text;
        repaint();
    }

    public List<String> labels() {
        return labels;
    }

    public List<Series> series() {
        return series;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(MainTheme.SURFACE);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setFont(getFont());
            FontMetrics metrics = g.getFontMetrics();
            long max = 0;
            for (Series item : series) for (long value : item.values()) max = Math.max(max, value);
            if (labels.isEmpty() || series.isEmpty() || max == 0) {
                g.setColor(MainTheme.MUTED);
                int width = metrics.stringWidth(emptyText);
                g.drawString(emptyText, (getWidth() - width) / 2, getHeight() / 2);
                return;
            }
            int legendHeight = metrics.getHeight() + 6;
            int left = Math.max(36, metrics.stringWidth(String.valueOf(max)) + 12);
            int right = 10;
            int top = legendHeight + 8;
            int bottom = metrics.getHeight() + 8;
            int plotWidth = Math.max(1, getWidth() - left - right);
            int plotHeight = Math.max(1, getHeight() - top - bottom);

            int x = left;
            for (Series item : series) {
                g.setColor(item.color());
                g.fillRoundRect(x, 4, 10, 10, 3, 3);
                g.setColor(MainTheme.TEXT);
                g.drawString(item.name(), x + 14, 4 + metrics.getAscent() - 1);
                x += 14 + metrics.stringWidth(item.name()) + 16;
            }

            g.setColor(MainTheme.BORDER);
            for (int step = 0; step <= 4; step++) {
                int y = top + plotHeight - plotHeight * step / 4;
                g.drawLine(left, y, left + plotWidth, y);
            }
            g.setColor(MainTheme.MUTED);
            for (int step = 0; step <= 4; step += 2) {
                long value = Math.round(max * step / 4.0);
                String text = String.valueOf(value);
                int y = top + plotHeight - plotHeight * step / 4;
                g.drawString(text, left - metrics.stringWidth(text) - 6, y + metrics.getAscent() / 2 - 1);
            }

            int groups = labels.size();
            double groupWidth = plotWidth / (double) groups;
            int bars = series.size();
            double barWidth = Math.max(2, (groupWidth * 0.72) / bars);
            int labelEvery = Math.max(1, (int) Math.ceil(groups / Math.max(1.0, plotWidth / 56.0)));
            for (int i = 0; i < groups; i++) {
                double groupStart = left + i * groupWidth + groupWidth * 0.14;
                for (int s = 0; s < bars; s++) {
                    long[] values = series.get(s).values();
                    long value = i < values.length ? values[i] : 0;
                    int height = (int) Math.round(plotHeight * (value / (double) max));
                    if (value > 0 && height < 2) height = 2;
                    g.setColor(series.get(s).color());
                    g.fillRect((int) Math.round(groupStart + s * barWidth), top + plotHeight - height,
                            (int) Math.max(1, Math.floor(barWidth) - 1), height);
                }
                if (i % labelEvery == 0) {
                    String label = labels.get(i);
                    int center = (int) Math.round(left + i * groupWidth + groupWidth / 2);
                    g.setColor(MainTheme.MUTED);
                    g.drawString(label, center - metrics.stringWidth(label) / 2, getHeight() - 4);
                }
            }
        } finally {
            g.dispose();
        }
    }

    /** Tiện ích: tách một trường của danh sách điểm thành mảng giá trị. */
    public static <T> long[] values(List<T> points, java.util.function.ToLongFunction<T> field) {
        long[] values = new long[points.size()];
        for (int i = 0; i < points.size(); i++) values[i] = field.applyAsLong(points.get(i));
        return values;
    }

    public static <T> List<String> labels(List<T> points, java.util.function.Function<T, String> label) {
        List<String> labels = new ArrayList<>(points.size());
        for (T point : points) labels.add(label.apply(point));
        return labels;
    }
}
