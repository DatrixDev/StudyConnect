package com.studyconnect.common.ui;

import com.studyconnect.common.ui.DesignTokens.Token;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;

/**
 * Trạng thái đang tải / trống / lỗi dùng chung cho Client và GUI Server (spec §36). Mỗi trạng thái có biểu tượng và tiêu
 * đề riêng nên không chỉ dựa vào màu; lỗi có nút "Thử lại" khi màn hình cung cấp thao tác tải lại.
 */
public class StateView extends JPanel {

    public enum Kind {
        LOADING, EMPTY, ERROR, INFO
    }

    private static final int ICON_SIZE = 40;

    private final StateIcon icon = new StateIcon();
    private final JLabel title = new JLabel();
    private final JLabel detail = new JLabel();
    private final JButton action = new JButton();
    private final Timer spinner;
    private Runnable handler;
    private Kind kind = Kind.EMPTY;
    private String titleText = "";
    private String detailText = "";
    private int textWidth = 380;

    public StateView() {
        super(new GridBagLayout());
        setOpaque(false);
        setBorder(new EmptyBorder(DesignTokens.SPACE_XL, DesignTokens.SPACE_L, DesignTokens.SPACE_XL,
                DesignTokens.SPACE_L));

        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));

        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setHorizontalAlignment(SwingConstants.CENTER);
        title.setFont(DesignTokens.font(Font.BOLD, DesignTokens.FONT_SUBTITLE - 1));
        title.setForeground(DesignTokens.color(Token.HEADING));
        detail.setAlignmentX(Component.CENTER_ALIGNMENT);
        detail.setHorizontalAlignment(SwingConstants.CENTER);
        detail.setFont(DesignTokens.font(Font.PLAIN, DesignTokens.FONT_BODY));
        detail.setForeground(DesignTokens.color(Token.TEXT_MUTED));
        action.setAlignmentX(Component.CENTER_ALIGNMENT);
        action.setFocusable(true);
        action.addActionListener(event -> {
            Runnable current = handler;
            if (current != null) current.run();
        });

        column.add(icon);
        column.add(Box.createVerticalStrut(DesignTokens.SPACE_M));
        column.add(title);
        column.add(Box.createVerticalStrut(DesignTokens.SPACE_XS));
        column.add(detail);
        column.add(Box.createVerticalStrut(DesignTokens.SPACE_M));
        column.add(action);
        add(column);

        spinner = new Timer(90, event -> {
            icon.phase = (icon.phase + 30) % 360;
            icon.repaint();
        });
        spinner.setRepeats(true);
        showEmpty("Chưa có dữ liệu", null);
    }

    public StateView showLoading(String text) {
        return show(Kind.LOADING, text == null || text.isBlank() ? "Đang tải..." : text, null, null, null);
    }

    public StateView showEmpty(String text, String hint) {
        return show(Kind.EMPTY, text == null || text.isBlank() ? "Chưa có dữ liệu" : text, hint, null, null);
    }

    /** Trống kèm một thao tác gợi ý, ví dụ "Xóa bộ lọc" hoặc "Tạo mới". */
    public StateView showEmpty(String text, String hint, String actionText, Runnable onAction) {
        return show(Kind.EMPTY, text == null || text.isBlank() ? "Chưa có dữ liệu" : text, hint, actionText, onAction);
    }

    /** Lỗi; có nút "Thử lại" khi {@code retry} khác null. */
    public StateView showError(String text, Runnable retry) {
        return show(Kind.ERROR, "Không tải được dữ liệu",
                text == null || text.isBlank() ? "Đã xảy ra lỗi. Hãy thử lại sau." : text,
                retry == null ? null : "Thử lại", retry);
    }

    public StateView showInfo(String text, String hint) {
        return show(Kind.INFO, text, hint, null, null);
    }

    public StateView show(Kind nextKind, String heading, String hint, String actionText, Runnable onAction) {
        kind = nextKind == null ? Kind.EMPTY : nextKind;
        titleText = heading == null ? "" : heading;
        detailText = hint == null ? "" : hint;
        handler = onAction;
        icon.kind = kind;
        title.setText(wrap(titleText));
        detail.setText(wrap(detailText));
        detail.setVisible(!detailText.isBlank());
        action.setText(actionText == null ? "" : actionText);
        action.setVisible(actionText != null && onAction != null);
        updateSpinner();
        icon.repaint();
        revalidate();
        repaint();
        return this;
    }

    /** Độ rộng tối đa của chữ trước khi xuống dòng (pixel). */
    public void setTextWidth(int width) {
        textWidth = Math.max(160, width);
        title.setText(wrap(titleText));
        detail.setText(wrap(detailText));
    }

    public Kind kind() {
        return kind;
    }

    public String titleText() {
        return titleText;
    }

    public String detailText() {
        return detailText;
    }

    public JButton actionButton() {
        return action;
    }

    @Override
    public void addNotify() {
        super.addNotify();
        updateSpinner();
    }

    @Override
    public void removeNotify() {
        spinner.stop();
        super.removeNotify();
    }

    @Override
    public void setVisible(boolean visible) {
        super.setVisible(visible);
        updateSpinner();
    }

    private void updateSpinner() {
        if (kind == Kind.LOADING && isDisplayable() && isVisible()) spinner.start();
        else spinner.stop();
    }

    private String wrap(String text) {
        if (text == null || text.isBlank()) return "";
        return "<html><div style='text-align:center;width:" + textWidth + "px'>" + escape(text) + "</div></html>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    /** Biểu tượng vẽ bằng Java2D theo token màu, nên đổi theo chế độ Sáng/Tối. */
    private static final class StateIcon extends JComponent {
        private Kind kind = Kind.EMPTY;
        private int phase;

        StateIcon() {
            Dimension size = new Dimension(ICON_SIZE, ICON_SIZE);
            setPreferredSize(size);
            setMinimumSize(size);
            setMaximumSize(size);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                double size = Math.min(getWidth(), getHeight());
                double x = (getWidth() - size) / 2.0;
                double y = (getHeight() - size) / 2.0;
                Token soft = switch (kind) {
                    case ERROR -> Token.DANGER_SOFT;
                    case INFO -> Token.INFO_SOFT;
                    default -> Token.PRIMARY_SOFT;
                };
                Token strong = switch (kind) {
                    case ERROR -> Token.DANGER;
                    case INFO -> Token.INFO;
                    case LOADING -> Token.PRIMARY;
                    default -> Token.PRIMARY_STRONG;
                };
                g.setColor(DesignTokens.color(soft));
                g.fill(new Ellipse2D.Double(x, y, size, size));
                g.setColor(DesignTokens.color(strong));
                g.setStroke(new BasicStroke((float) (size / 16.0), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                double c = size / 2.0;
                double r = size * 0.24;
                switch (kind) {
                    case LOADING -> g.draw(new Arc2D.Double(x + c - r, y + c - r, 2 * r, 2 * r, -phase, 270, Arc2D.OPEN));
                    case ERROR, INFO -> {
                        double top = kind == Kind.ERROR ? y + c - r * 0.85 : y + c - r * 0.1;
                        double bottom = kind == Kind.ERROR ? y + c + r * 0.15 : y + c + r * 0.85;
                        double dot = kind == Kind.ERROR ? y + c + r * 0.75 : y + c - r * 0.75;
                        g.draw(new java.awt.geom.Line2D.Double(x + c, top, x + c, bottom));
                        double d = size / 12.0;
                        g.fill(new Ellipse2D.Double(x + c - d / 2, dot - d / 2, d, d));
                    }
                    default -> {
                        // Khay trống
                        double w = r * 2.1;
                        double h = r * 1.5;
                        double left = x + c - w / 2;
                        double topEdge = y + c - h / 2;
                        Path2D tray = new Path2D.Double();
                        tray.moveTo(left, topEdge + h * 0.55);
                        tray.lineTo(left + w * 0.3, topEdge + h * 0.55);
                        tray.lineTo(left + w * 0.38, topEdge + h * 0.75);
                        tray.lineTo(left + w * 0.62, topEdge + h * 0.75);
                        tray.lineTo(left + w * 0.7, topEdge + h * 0.55);
                        tray.lineTo(left + w, topEdge + h * 0.55);
                        g.draw(tray);
                        Path2D box = new Path2D.Double();
                        box.moveTo(left + w * 0.18, topEdge);
                        box.lineTo(left + w * 0.82, topEdge);
                        box.lineTo(left + w, topEdge + h * 0.55);
                        box.lineTo(left + w, topEdge + h);
                        box.lineTo(left, topEdge + h);
                        box.lineTo(left, topEdge + h * 0.55);
                        box.closePath();
                        g.draw(box);
                    }
                }
            } finally {
                g.dispose();
            }
        }
    }
}
