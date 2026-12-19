package com.studyconnect.client.view.moderation;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.ReportDTO;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * Khung "Nexora gợi ý" trong chi tiết báo cáo. Chỉ hiển thị đề xuất; mọi xử lý vẫn qua các nút của người kiểm duyệt
 * và Server không tự làm gì theo đề xuất này.
 */
final class NexoraReviewCard extends JPanel {
    static final String DISCLAIMER = "AI chỉ gợi ý, có thể sai. Bạn quyết định bằng các nút xử lý bên dưới.";

    private final JLabel status = new JLabel(" ");
    private final JTextArea body = new JTextArea();
    private final JButton analyzeButton = MainTheme.textButton("Phân tích bằng Nexora", false);
    private final JLabel disclaimer = new JLabel(DISCLAIMER);

    NexoraReviewCard() {
        super(new BorderLayout(0, 6));
        setBackground(MainTheme.MINT);
        setBorder(new CompoundBorder(BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                new EmptyBorder(10, 12, 10, 12)));
        JLabel title = new JLabel("Nexora gợi ý");
        title.setFont(MainTheme.font(Font.BOLD, 13));
        title.setForeground(MainTheme.TEAL_DARK);
        status.setFont(MainTheme.font(Font.PLAIN, 12));
        status.setForeground(MainTheme.MUTED);
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(status, BorderLayout.CENTER);
        analyzeButton.setFont(MainTheme.font(Font.BOLD, 12));
        header.add(analyzeButton, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        body.setEditable(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        body.setFont(MainTheme.font(Font.PLAIN, 12));
        body.setForeground(MainTheme.TEXT);
        body.setBackground(MainTheme.MINT);
        body.setBorder(null);
        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(MainTheme.MINT);
        scroll.setPreferredSize(new Dimension(280, 150));
        add(scroll, BorderLayout.CENTER);

        disclaimer.setFont(MainTheme.font(Font.ITALIC, 11));
        disclaimer.setForeground(MainTheme.MUTED);
        add(disclaimer, BorderLayout.SOUTH);
    }

    JButton analyzeButton() {
        return analyzeButton;
    }

    void showMessage(String state, String text) {
        status.setText(state == null ? " " : state);
        body.setText(text == null ? "" : text);
        body.setCaretPosition(0);
    }

    /** Hiển thị đề xuất mới nhất của báo cáo (danh sách đã sắp mới nhất trước). */
    void showReviews(List<AiReviewDTO> reviews) {
        if (reviews == null || reviews.isEmpty()) {
            showMessage("Chưa phân tích", "Nexora chưa phân tích báo cáo này. Bấm \"Phân tích bằng Nexora\" để nhận "
                    + "gợi ý về mức độ vi phạm và hướng xử lý.");
            return;
        }
        AiReviewDTO latest = reviews.get(0);
        showMessage(AiReviewDTO.statusLabel(latest.getStatus()), reviewText(latest)
                + (reviews.size() > 1 ? "\n\n(" + (reviews.size() - 1) + " lần phân tích trước đó)" : ""));
    }

    boolean pending(List<AiReviewDTO> reviews) {
        return reviews != null && !reviews.isEmpty() && AiReviewDTO.PENDING.equals(reviews.get(0).getStatus());
    }

    String bodyText() {
        return body.getText();
    }

    String statusText() {
        return status.getText();
    }

    static String reviewText(AiReviewDTO review) {
        StringBuilder text = new StringBuilder();
        switch (review.getStatus() == null ? "" : review.getStatus()) {
            case AiReviewDTO.PENDING -> text.append("Nexora đang đọc nội dung và các dấu hiệu, kết quả sẽ tự hiện ở đây.");
            case AiReviewDTO.READY -> {
                text.append("Nhận định: ").append(AiReviewDTO.categoryLabel(review.getCategory()))
                        .append(" • Mức độ: ").append(AiReviewDTO.severityLabel(review.getSeverity()));
                if (review.getConfidence() != null) text.append(" • Tin cậy: ").append(review.getConfidence()).append('%');
                text.append("\nĐề xuất: ").append(AiReviewDTO.actionLabel(review.getSuggestedAction()));
                if (review.getSummary() != null) text.append("\n\n").append(review.getSummary());
                if (review.getExplanation() != null && !review.getExplanation().isBlank()) {
                    text.append("\n\nVì sao: ").append(review.getExplanation());
                }
                String coverage = AiReviewDTO.coverageLabel(review.getCoverage());
                if (!coverage.isEmpty()) text.append("\n\n").append(coverage).append('.');
            }
            default -> text.append(review.getErrorMessage() == null ? "Phân tích không thành công."
                    : review.getErrorMessage()).append(" Có thể yêu cầu phân tích lại.");
        }
        if (!review.getSignals().isEmpty()) {
            text.append("\n\nDấu hiệu do Server đếm:");
            for (String signal : review.getSignals()) text.append("\n• ").append(signal);
        }
        text.append("\n\nYêu cầu bởi ").append(review.getRequestedByName() == null ? "--" : review.getRequestedByName())
                .append(" lúc ").append(time(review.getCreatedAt()));
        if (review.getModel() != null) text.append(" • ").append(review.getModel());
        if (review.getDecision() != null) {
            Boolean agreed = review.agreed();
            text.append("\nQuyết định: ").append(AiReviewDTO.decisionLabel(review.getDecision()))
                    .append(review.getDecidedByName() == null ? "" : " (" + review.getDecidedByName() + ")")
                    .append(agreed == null ? "" : agreed ? " — trùng đề xuất" : " — khác đề xuất");
        }
        return text.toString();
    }

    /** Có cho phép yêu cầu phân tích không: cần quyền xử lý, báo cáo còn mở và không có phân tích đang chạy. */
    static boolean canAnalyze(ReportDTO report, boolean handle, boolean pending) {
        return report != null && handle && report.isOpen() && !pending;
    }

    private static String time(long millis) {
        return millis <= 0 ? "--" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date(millis));
    }
}
