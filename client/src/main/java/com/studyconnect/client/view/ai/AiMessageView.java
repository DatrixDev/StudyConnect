package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.client.view.message.MessageBubble;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.ui.ThemeHtml;
import com.studyconnect.common.dto.AiSourceDTO;
import com.studyconnect.common.dto.MessageDTO;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.border.EmptyBorder;
import javax.swing.text.View;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Một tin nhắn trong hội thoại Nexora AI lưu ở Server. */
public final class AiMessageView extends JPanel {
    /** Thao tác người dùng bấm trên một câu trả lời. */
    public interface Actions {
        void cancel(AiMessageDTO message);

        void retry(AiMessageDTO message);

        /** Tiến trình của câu trả lời đang chờ ({@link AiJobEventDTO#QUEUED}/{@link AiJobEventDTO#RUNNING}); null nếu chưa biết. */
        default String progress(AiMessageDTO message) {
            return null;
        }
    }

    static final Color OCR_TINT = MainTheme.WARNING_SOFT;
    static final Color OCR_TEXT = MainTheme.WARNING;
    static final Color VISION_TINT = MainTheme.INFO_SOFT;
    static final Color VISION_TEXT = MainTheme.INFO;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private final AiMessageDTO message;
    private JButton copyButton;
    private JButton retryButton;
    private JButton cancelButton;

    public AiMessageView(AiMessageDTO message, boolean latest, Actions actions) {
        super(new BorderLayout());
        this.message = message;
        setOpaque(false);
        setAlignmentX(Component.CENTER_ALIGNMENT);
        if (message.isUser()) buildUser();
        else buildAssistant(latest, actions);
    }

    public AiMessageDTO getMessage() {
        return message;
    }

    JButton copyButton() {
        return copyButton;
    }

    JButton retryButton() {
        return retryButton;
    }

    JButton cancelButton() {
        return cancelButton;
    }

    private void buildUser() {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        if (message.getAttachmentName() != null && !message.getAttachmentName().isBlank()) {
            JLabel file = new JLabel(message.getAttachmentName(),
                    MainTheme.svgIcon(MainTheme.IconType.ATTACH, 14, MainTheme.TEAL_DARK), JLabel.RIGHT);
            file.setFont(MainTheme.font(Font.PLAIN, 12));
            file.setForeground(MainTheme.TEAL_DARK);
            file.setBorder(new EmptyBorder(2, 0, 2, 10));
            file.setAlignmentX(Component.RIGHT_ALIGNMENT);
            JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            row.setOpaque(false);
            row.add(file);
            column.add(row);
        }
        MessageDTO bubble = new MessageDTO();
        bubble.setContent(message.getContent());
        bubble.setCreatedAt(message.getCreatedAt());
        bubble.setSenderName("Bạn");
        column.add(new MessageBubble(bubble, true, time(message.getCreatedAt())));
        add(column, BorderLayout.CENTER);
    }

    private void buildAssistant(boolean latest, Actions actions) {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(16);
        card.setFill(AiMessageDTO.FAILED.equals(message.getStatus()) ? MainTheme.DANGER_SOFT : MainTheme.SURFACE);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(10, 14, 12, 16));

        JPanel header = row(FlowLayout.LEFT, 8);
        JLabel name = new JLabel("NEXORA AI", MainTheme.svgIcon(MainTheme.IconType.GRADUATION_CAP, 16, MainTheme.TEAL),
                JLabel.LEFT);
        name.setFont(MainTheme.font(Font.BOLD, 13));
        name.setForeground(MainTheme.NAVY);
        header.add(name);
        Pill badge = analysisBadge(message.getAnalysis());
        if (badge != null && !message.isPending()) header.add(badge);
        JLabel meta = new JLabel(meta());
        meta.setFont(MainTheme.font(Font.PLAIN, 11));
        meta.setForeground(MainTheme.MUTED);
        header.add(meta);
        card.add(header);
        card.add(Box.createVerticalStrut(6));

        String status = message.getStatus();
        if (message.isPending()) {
            JPanel waiting = row(FlowLayout.LEFT, 10);
            JProgressBar progress = new JProgressBar();
            progress.setIndeterminate(true);
            progress.setPreferredSize(new Dimension(90, 6));
            progress.setForeground(MainTheme.TEAL);
            String progressState = actions == null ? null : actions.progress(message);
            JLabel text = new JLabel(AiJobEventDTO.QUEUED.equals(progressState)
                    ? "Đang chờ đến lượt xử lý…" : "Nexora đang trả lời…");
            text.setFont(MainTheme.font(Font.ITALIC, 13));
            text.setForeground(MainTheme.MUTED);
            waiting.add(text);
            waiting.add(progress);
            card.add(waiting);
        } else if (AiMessageDTO.COMPLETED.equals(status)) {
            card.add(new HtmlView(SafeMarkdown.toHtml(message.getContent())));
        } else {
            String reason = AiMessageDTO.CANCELLED.equals(status)
                    ? "Đã dừng câu trả lời."
                    : message.getErrorMessage() == null || message.getErrorMessage().isBlank()
                    ? "Nexora AI không trả lời được câu hỏi này." : message.getErrorMessage();
            if (message.getContent() != null && !message.getContent().isBlank()) {
                card.add(new HtmlView(SafeMarkdown.toHtml(message.getContent())));
            }
            JLabel error = new JLabel(reason);
            error.setFont(MainTheme.font(Font.PLAIN, 13));
            error.setForeground(AiMessageDTO.CANCELLED.equals(status) ? MainTheme.MUTED : MainTheme.DANGER);
            JPanel errorRow = row(FlowLayout.LEFT, 0);
            errorRow.add(error);
            card.add(errorRow);
        }

        List<AiSourceDTO> sources = message.getSources();
        if (sources != null && !sources.isEmpty() && AiMessageDTO.COMPLETED.equals(status)) {
            card.add(Box.createVerticalStrut(6));
            JLabel title = new JLabel("Nguồn tham khảo");
            title.setFont(MainTheme.font(Font.BOLD, 12));
            title.setForeground(MainTheme.NAVY);
            JPanel titleRow = row(FlowLayout.LEFT, 0);
            titleRow.add(title);
            card.add(titleRow);
            int index = 1;
            for (AiSourceDTO source : sources) {
                JLabel item = new JLabel("[" + index++ + "] " + source.label(),
                        MainTheme.svgIcon(MainTheme.IconType.DOCUMENT, 13, MainTheme.TEAL_DARK), JLabel.LEFT);
                item.setFont(MainTheme.font(Font.PLAIN, 12));
                item.setForeground(MainTheme.TEXT);
                item.setToolTipText(source.getScore() == null ? null
                        : "Độ liên quan: " + String.format("%.2f", source.getScore()));
                JPanel itemRow = row(FlowLayout.LEFT, 0);
                itemRow.add(item);
                card.add(itemRow);
            }
        }

        JPanel tools = row(FlowLayout.LEFT, 4);
        if (message.isPending()) {
            if (message.getJobId() != null) {
                cancelButton = tool("Dừng", "Dừng câu trả lời này");
                cancelButton.addActionListener(event -> {
                    cancelButton.setEnabled(false);
                    actions.cancel(message);
                });
                tools.add(cancelButton);
            }
        } else {
            if (AiMessageDTO.COMPLETED.equals(status)) {
                copyButton = tool("Sao chép", "Sao chép câu trả lời");
                copyButton.addActionListener(event -> {
                    Toolkit.getDefaultToolkit().getSystemClipboard()
                            .setContents(new StringSelection(SafeMarkdown.plainText(message.getContent())), null);
                    copyButton.setText("Đã sao chép");
                });
                tools.add(copyButton);
            }
            if (latest) {
                retryButton = tool(AiMessageDTO.COMPLETED.equals(status) ? "Tạo lại" : "Thử lại",
                        AiMessageDTO.COMPLETED.equals(status) ? "Tạo câu trả lời khác" : "Gửi lại câu hỏi này");
                retryButton.addActionListener(event -> {
                    retryButton.setEnabled(false);
                    actions.retry(message);
                });
                tools.add(retryButton);
            }
        }
        if (tools.getComponentCount() > 0) {
            card.add(Box.createVerticalStrut(4));
            card.add(tools);
        }

        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.setBorder(new EmptyBorder(4, 6, 4, 48));
        holder.add(card, BorderLayout.CENTER);
        add(holder, BorderLayout.CENTER);
    }

    private String meta() {
        StringBuilder text = new StringBuilder(time(message.getCompletedAt() != null
                ? message.getCompletedAt() : message.getCreatedAt()));
        if (message.getLatencyMs() != null && message.getLatencyMs() > 0 && !message.isPending()) {
            text.append(" · ").append(String.format("%.1f", message.getLatencyMs() / 1000.0)).append(" giây");
        }
        return text.toString();
    }

    private static String time(long epochMillis) {
        return epochMillis <= 0 ? "" : HOUR.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()));
    }

    /** Nhãn cho biết câu trả lời dựa trên gì: Vision và OCR được phân biệt rõ. */
    static Pill analysisBadge(String analysis) {
        if (analysis == null) return null;
        return switch (analysis) {
            case AiMessageDTO.ANALYSIS_RAG -> new Pill("Tài liệu", MainTheme.MINT, MainTheme.TEAL_DARK,
                    "Trả lời dựa trên tài liệu bạn được phép xem");
            case AiMessageDTO.ANALYSIS_OCR -> new Pill("OCR", OCR_TINT, OCR_TEXT,
                    "Chữ trong ảnh/tài liệu quét được nhận dạng bằng OCR rồi mới phân tích");
            case AiMessageDTO.ANALYSIS_VISION -> new Pill("Vision", VISION_TINT, VISION_TEXT,
                    "Model đọc trực tiếp hình ảnh");
            case AiMessageDTO.ANALYSIS_FILE -> new Pill("Tệp đính kèm", MainTheme.MINT, MainTheme.NAVY,
                    "Trả lời dựa trên nội dung tệp bạn gửi");
            default -> null;
        };
    }

    private static JPanel row(int align, int gap) {
        JPanel row = new JPanel(new FlowLayout(align, gap, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    private static JButton tool(String text, String tooltip) {
        JButton button = new JButton(text);
        button.setFont(MainTheme.font(Font.BOLD, 12));
        button.setForeground(MainTheme.TEAL_DARK);
        button.setToolTipText(tooltip);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.putClientProperty("JButton.buttonType", "toolBarButton");
        button.setBorder(new EmptyBorder(4, 8, 4, 8));
        return button;
    }

    /** Nhãn bo tròn nhỏ. */
    static final class Pill extends JLabel {
        private final Color fill;

        Pill(String text, Color fill, Color foreground, String tooltip) {
            super(text);
            this.fill = fill;
            setFont(MainTheme.font(Font.BOLD, 11));
            setForeground(foreground);
            setToolTipText(tooltip);
            setBorder(new EmptyBorder(2, 8, 2, 8));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(fill);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    /**
     * Hiển thị HTML do {@link SafeMarkdown} tạo. Không cho sửa, không xử lý liên kết, không tải tài nguyên:
     * nội dung chỉ chứa các thẻ định dạng do SafeMarkdown sinh ra.
     */
    public static final class HtmlView extends JEditorPane {
        private final String bodyHtml;

        public HtmlView(String bodyHtml) {
            this.bodyHtml = bodyHtml;
            setEditable(false);
            setOpaque(false);
            setFocusable(true);
            setBorder(BorderFactory.createEmptyBorder());
            putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.FALSE);
            applyStyle();
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        /** Đổi chế độ Sáng/Tối: dựng lại stylesheet theo màu mới. */
        @Override
        public void updateUI() {
            super.updateUI();
            if (bodyHtml != null) applyStyle();
        }

        private void applyStyle() {
            HTMLEditorKit kit = new HTMLEditorKit();
            kit.setStyleSheet(styleSheet());
            setEditorKit(kit);
            setText("<html><body>" + bodyHtml + "</body></html>");
        }

        static StyleSheet styleSheet() {
            String text = ThemeHtml.css(MainTheme.TEXT);
            String heading = ThemeHtml.css(MainTheme.NAVY);
            String border = ThemeHtml.css(MainTheme.BORDER);
            String soft = ThemeHtml.css(MainTheme.MINT);
            StyleSheet css = new StyleSheet();
            css.addRule("body { font-family: 'Segoe UI', sans-serif; font-size: 13pt; color: " + text + "; margin: 0; }");
            css.addRule("p { margin-top: 0; margin-bottom: 6px; }");
            css.addRule("h2, h3, h4 { color: " + heading + "; margin-top: 4px; margin-bottom: 4px; }");
            css.addRule("code { font-family: Consolas, monospace; background-color: " + soft + "; color: "
                    + ThemeHtml.css(MainTheme.TEAL_DARK) + "; }");
            css.addRule("pre { font-family: Consolas, monospace; background-color: "
                    + ThemeHtml.css(MainTheme.SURFACE_SUNKEN) + "; color: " + text + "; "
                    + "border: 1px solid " + border + "; padding: 6px; margin-bottom: 6px; }");
            css.addRule("blockquote { color: " + ThemeHtml.css(MainTheme.MUTED) + "; border-left: 3px solid "
                    + ThemeHtml.css(MainTheme.TEAL) + "; padding-left: 8px; margin-left: 0; }");
            css.addRule("table { border: 1px solid " + border + "; margin-bottom: 6px; }");
            css.addRule("th { background-color: " + soft + "; color: " + heading + "; border: 1px solid " + border + "; }");
            css.addRule("td { border: 1px solid " + border + "; }");
            css.addRule("ul, ol { margin-top: 0; margin-bottom: 6px; margin-left: 22px; }");
            css.addRule(".math { font-family: Serif; color: " + heading + "; }");
            css.addRule("div.math { font-size: 14pt; margin-top: 2px; margin-bottom: 8px; margin-left: 16px; }");
            return css;
        }

        @Override
        public Dimension getPreferredSize() {
            java.awt.Container parent = getParent();
            int width = parent == null ? 0 : parent.getWidth() - parent.getInsets().left - parent.getInsets().right;
            if (width <= 0) return super.getPreferredSize();
            View root = getUI().getRootView(this);
            root.setSize(width, Integer.MAX_VALUE);
            int height = (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS));
            return new Dimension(width, height + 2);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }
}
