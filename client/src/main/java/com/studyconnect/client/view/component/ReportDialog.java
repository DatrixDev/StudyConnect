package com.studyconnect.client.view.component;

import com.studyconnect.client.service.ModerationClientService;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.StatusCode;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * Hộp thoại "Báo cáo vi phạm" dùng chung cho bài viết, bình luận, tài liệu và tài khoản.
 * Người bị báo cáo không biết ai báo cáo; Server kiểm tra quyền, chống trùng và giới hạn tần suất.
 */
public final class ReportDialog {
    public static final int MAX_DETAIL = 1000;
    private static volatile ModerationClientService service;

    private ReportDialog() {
    }

    /** Gắn dịch vụ của phiên đăng nhập hiện tại (null khi đăng xuất). */
    public static void install(ModerationClientService moderationService) {
        service = moderationService;
    }

    public static boolean isAvailable() {
        ModerationClientService current = service;
        return current != null && current.isAvailable();
    }

    /** Lý do không hợp lệ → thông báo lỗi; hợp lệ → null. */
    public static String validate(String reason, String detail) {
        if (reason == null || !ReportDTO.reasons().contains(reason)) return "Hãy chọn lý do báo cáo";
        if ("OTHER".equals(reason) && (detail == null || detail.isBlank())) {
            return "Hãy mô tả vấn đề khi chọn lý do \"Khác\"";
        }
        if (detail != null && detail.length() > MAX_DETAIL) return "Mô tả tối đa " + MAX_DETAIL + " ký tự";
        return null;
    }

    /**
     * Mở hộp thoại báo cáo. {@code onReported} chạy trên EDT khi gửi thành công hoặc khi đã báo cáo trước đó.
     */
    public static void open(Component parent, String targetType, long targetId, String description,
                            Runnable onReported) {
        ModerationClientService current = service;
        if (current == null || !current.isAvailable()) {
            JOptionPane.showMessageDialog(parent, "Server hiện tại chưa hỗ trợ báo cáo vi phạm.", "Báo cáo vi phạm",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<String> codes = ReportDTO.reasons();
        JComboBox<String> reasons = new JComboBox<>();
        for (String code : codes) reasons.addItem(ReportDTO.reasonLabel(code));
        reasons.setFont(MainTheme.font(Font.PLAIN, 13));
        JTextArea detail = new JTextArea(4, 32);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setFont(MainTheme.font(Font.PLAIN, 13));

        JLabel target = new JLabel("<html>Bạn đang báo cáo " + ReportDTO.targetLabel(targetType).toLowerCase()
                + ": <b>" + escape(description) + "</b></html>");
        target.setFont(MainTheme.font(Font.PLAIN, 13));
        target.setForeground(MainTheme.TEXT);
        JLabel privacy = new JLabel("Người bị báo cáo không biết ai đã gửi báo cáo. Kiểm duyệt viên sẽ xem xét.");
        privacy.setFont(MainTheme.font(Font.PLAIN, 12));
        privacy.setForeground(MainTheme.MUTED);

        JPanel top = new JPanel(new BorderLayout(0, 8));
        top.add(target, BorderLayout.NORTH);
        top.add(reasons, BorderLayout.CENTER);
        JPanel detailPanel = new JPanel(new BorderLayout(0, 4));
        detailPanel.add(new JLabel("Mô tả thêm (bắt buộc khi chọn \"Khác\", tối đa " + MAX_DETAIL + " ký tự):"),
                BorderLayout.NORTH);
        detailPanel.add(new JScrollPane(detail), BorderLayout.CENTER);
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(4, 0, 0, 0));
        panel.add(top, BorderLayout.NORTH);
        panel.add(detailPanel, BorderLayout.CENTER);
        panel.add(privacy, BorderLayout.SOUTH);

        while (true) {
            int choice = JOptionPane.showConfirmDialog(parent, panel, "Báo cáo vi phạm", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            String reason = codes.get(Math.max(0, reasons.getSelectedIndex()));
            String text = detail.getText().trim();
            String error = validate(reason, text);
            if (error == null) {
                send(parent, current, targetType, targetId, reason, text.isEmpty() ? null : text, onReported);
                return;
            }
            JOptionPane.showMessageDialog(parent, error, "Báo cáo vi phạm", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static void send(Component parent, ModerationClientService current, String targetType, long targetId,
                             String reason, String detail, Runnable onReported) {
        new SwingWorker<Response<String>, Void>() {
            @Override
            protected Response<String> doInBackground() throws Exception {
                return current.report(targetType, targetId, reason, detail);
            }

            @Override
            protected void done() {
                try {
                    Response<String> response = get();
                    boolean ok = response != null && response.isSuccess();
                    boolean already = response != null && response.getStatusCode() == StatusCode.CONFLICT
                            && response.getMessage() != null && response.getMessage().contains("đã báo cáo");
                    String message = response == null ? "Server không phản hồi" : response.getMessage();
                    if (ok || already) {
                        if (onReported != null) onReported.run();
                        JOptionPane.showMessageDialog(parent, ok ? "Đã gửi báo cáo. Kiểm duyệt viên sẽ xem xét."
                                : message, "Báo cáo vi phạm", JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        JOptionPane.showMessageDialog(parent, message, "Không thể gửi báo cáo",
                                JOptionPane.WARNING_MESSAGE);
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    JOptionPane.showMessageDialog(parent, "Không thể gửi báo cáo: " + cause.getMessage(),
                            "Báo cáo vi phạm", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static String escape(String text) {
        if (text == null) return "";
        String shortened = text.length() > 80 ? text.substring(0, 77) + "..." : text;
        return shortened.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
