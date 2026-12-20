package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.LearningSourceDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;


final class LearningUi {
    static final String PENDING = "PENDING";
    static final String READY = "READY";
    static final String FAILED = "FAILED";
    static final String CANCELLED = "CANCELLED";
    static final Color WARNING = MainTheme.WARNING;
    static final Color SELECTED_ROW = MainTheme.SELECTED;

    static final String PILL_COLOR = "learning.pillColor";

    private LearningUi() {
    }

    static MainTheme.RoundedPanel card(LayoutManager layout) {
        MainTheme.RoundedPanel panel = new MainTheme.RoundedPanel(18);
        panel.setLayout(layout);
        panel.setBorder(new EmptyBorder(14, 16, 16, 18));
        return panel;
    }

    static JLabel title(String text, int size) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.BOLD, size));
        label.setForeground(MainTheme.TEXT);
        return label;
    }

    static JLabel muted(String text) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.PLAIN, 12));
        label.setForeground(MainTheme.MUTED);
        return label;
    }

    static JPanel row(int align, int gap) {
        JPanel row = new JPanel(new FlowLayout(align, gap, 0));
        row.setOpaque(false);
        return row;
    }


    static JToggleButton pill(String text) {
        JToggleButton button = new JToggleButton(text) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int arc = getHeight();
                if (isSelected()) {
                    g.setColor(getModel().isRollover() ? MainTheme.PRIMARY_HOVER : MainTheme.TEAL);
                    g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                } else {
                    g.setColor(getModel().isRollover() ? MainTheme.MINT : MainTheme.SURFACE);
                    g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                    g.setColor(MainTheme.BORDER);
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                }
                g.dispose();
                Object normal = getClientProperty(PILL_COLOR);
                setForeground(isSelected() ? MainTheme.ON_PRIMARY : normal instanceof Color color ? color : MainTheme.TEXT);
                super.paintComponent(graphics);
            }
        };
        button.setFont(MainTheme.font(Font.BOLD, 13));
        button.setBorder(new EmptyBorder(7, 14, 7, 14));
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setRolloverEnabled(true);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }


    static String statusText(String status, String jobStatus) {
        if (PENDING.equals(status)) {
            if (AiJobEventDTO.RUNNING.equals(jobStatus)) return "Đang tạo...";
            return "Đang chờ trong hàng đợi";
        }
        if (FAILED.equals(status)) return "Lỗi";
        if (CANCELLED.equals(status)) return "Đã hủy";
        return "Sẵn sàng";
    }

    static Color statusColor(String status) {
        if (PENDING.equals(status)) return WARNING;
        if (FAILED.equals(status)) return MainTheme.DANGER;
        if (CANCELLED.equals(status)) return MainTheme.MUTED;
        return MainTheme.SUCCESS;
    }


    static String sourceText(LearningSourceDTO source, String topic) {
        if (source != null && source.getName() != null && !source.getName().isBlank()) {
            return LearningSourceDTO.typeLabel(source.getType()) + ": " + source.getName();
        }
        if (topic != null && !topic.isBlank()) return "Chủ đề: " + topic;
        return "";
    }


    static String meta(String... parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isBlank()) continue;
            if (!text.isEmpty()) text.append(" • ");
            text.append(part);
        }
        return text.toString();
    }

    static String dateTime(long millis) {
        return millis <= 0 ? "" : new SimpleDateFormat("HH:mm dd/MM/yyyy").format(new Date(millis));
    }

    static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }


    static String wrap(String text, int width) {
        return "<html><div style='width:" + width + "px'>" + escape(text).replace("\n", "<br>") + "</div></html>";
    }

    static boolean confirm(Component parent, String message, String title) {
        return JOptionPane.showConfirmDialog(parent, message, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }


    static String askTitle(Component parent, String label, String current, int max) {
        Object value = JOptionPane.showInputDialog(parent, label, "Đổi tên", JOptionPane.PLAIN_MESSAGE, null, null,
                current);
        if (value == null) return null;
        String title = value.toString().trim();
        if (title.isEmpty() || title.equals(current)) return null;
        if (title.length() > max) {
            JOptionPane.showMessageDialog(parent, "Tên tối đa " + max + " ký tự.", "Đổi tên",
                    JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return title;
    }


    static final class Message extends JPanel {
        private final JLabel label = new JLabel("", SwingConstants.CENTER);

        Message() {
            super(new GridBagLayout());
            setOpaque(false);
            label.setFont(MainTheme.font(Font.PLAIN, 14));
            add(label);
        }

        void show(String text, boolean error) {
            label.setText("<html><div style='text-align:center;width:380px'>" + escape(text) + "</div></html>");
            label.setForeground(error ? MainTheme.DANGER : MainTheme.MUTED);
        }

        String text() {
            return label.getText().replaceAll("<[^>]+>", "");
        }
    }


    static final class Tile extends MainTheme.RoundedPanel {
        private final JLabel value = new JLabel("--");
        private final JLabel caption = new JLabel();

        Tile(String text) {
            super(16);
            setLayout(new GridLayout(2, 1, 0, 2));
            setBorder(new EmptyBorder(12, 14, 14, 16));
            value.setFont(MainTheme.font(Font.BOLD, 22));
            value.setForeground(MainTheme.TEAL_DARK);
            caption.setText(text);
            caption.setFont(MainTheme.font(Font.PLAIN, 12));
            caption.setForeground(MainTheme.MUTED);
            add(value);
            add(caption);
        }

        void set(String text) {
            value.setText(text);
            getAccessibleContext().setAccessibleName(caption.getText() + ": " + text);
        }

        String value() {
            return value.getText();
        }
    }
}
