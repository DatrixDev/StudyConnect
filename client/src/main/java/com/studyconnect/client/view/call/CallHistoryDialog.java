package com.studyconnect.client.view.call;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;


public class CallHistoryDialog extends JDialog {
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final String CARD_TABLE = "table";
    private static final String CARD_STATE = "state";

    private final long currentUserId;
    private final DefaultTableModel model;
    private final CardLayout centerCards = new CardLayout();
    private final JPanel center = new JPanel(centerCards);
    /** Đang tải / chưa có cuộc gọi / lỗi khi chưa có dòng nào. */
    private final StateView stateView = new StateView();
    /** Số cuộc gọi dưới bảng khi đã có dữ liệu. */
    private final JLabel stateLabel;

    public CallHistoryDialog(Window owner, long currentUserId) {
        super(owner, "Lịch sử cuộc gọi", ModalityType.MODELESS);
        this.currentUserId = currentUserId;

        setSize(760, 480);
        setMinimumSize(new Dimension(600, 360));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(MainTheme.BACKGROUND);
        root.setBorder(new EmptyBorder(20, 22, 18, 22));

        JLabel title = new JLabel("Lịch sử cuộc gọi");
        title.setFont(MainTheme.font(Font.BOLD, 20));
        title.setForeground(MainTheme.NAVY);

        model = new DefaultTableModel(
                new Object[]{"Loại", "Người liên hệ", "Trạng thái", "Bắt đầu", "Thời lượng"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable table = new JTable(model);
        table.setFont(MainTheme.font(Font.PLAIN, 14));
        table.setForeground(MainTheme.TEXT);
        table.setRowHeight(34);
        table.setShowVerticalLines(false);
        table.setFillsViewportHeight(true);
        table.setFocusable(false);
        table.getTableHeader().setFont(MainTheme.font(Font.BOLD, 13));
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(130);
        table.getColumnModel().getColumn(1).setPreferredWidth(190);
        table.getColumnModel().getColumn(2).setPreferredWidth(140);
        table.getColumnModel().getColumn(3).setPreferredWidth(140);
        table.getColumnModel().getColumn(4).setPreferredWidth(90);

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(MainTheme.BORDER));

        center.setOpaque(false);
        center.add(scroll, CARD_TABLE);
        center.add(stateView, CARD_STATE);
        stateView.showLoading("Đang tải lịch sử cuộc gọi...");
        centerCards.show(center, CARD_STATE);

        stateLabel = new JLabel(" ");
        stateLabel.setFont(MainTheme.font(Font.PLAIN, 13));
        stateLabel.setForeground(MainTheme.MUTED);

        root.add(title, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        root.add(stateLabel, BorderLayout.SOUTH);
        setContentPane(root);
    }

    public void showCalls(List<CallDTO> calls) {
        if (calls == null) calls = List.of();
        model.setRowCount(0);
        for (CallDTO call : calls) {
            model.addRow(new Object[]{
                    typeText(call, currentUserId),
                    otherName(call, currentUserId),
                    statusText(call, currentUserId),
                    call.getCreatedAt() > 0 ? TIME_FORMAT.format(Instant.ofEpochMilli(call.getCreatedAt())) : "—",
                    durationText(call)
            });
        }
        stateLabel.setForeground(MainTheme.MUTED);
        if (calls.isEmpty()) {
            stateView.showEmpty("Chưa có cuộc gọi nào", null);
            centerCards.show(center, CARD_STATE);
            stateLabel.setText(" ");
        } else {
            centerCards.show(center, CARD_TABLE);
            stateLabel.setText(calls.size() + " cuộc gọi gần nhất");
        }
    }

    public void showError(String message) {
        String text = message == null || message.isBlank() ? "Không tải được lịch sử cuộc gọi" : message;
        if (model.getRowCount() > 0) {
            stateLabel.setForeground(MainTheme.DANGER);
            stateLabel.setText(text);
            return;
        }
        // Hộp thoại không có thao tác tải lại: đóng và mở lại sẽ tải lại.
        stateView.showError(text, null);
        centerCards.show(center, CARD_STATE);
        stateLabel.setText(" ");
    }

    static String typeText(CallDTO call, long currentUserId) {
        String type = "VIDEO".equalsIgnoreCase(call.getType()) ? "Video" : "Thoại";
        return type + (call.getCallerId() == currentUserId ? " · Gọi đi" : " · Gọi đến");
    }

    static String otherName(CallDTO call, long currentUserId) {
        boolean outgoing = call.getCallerId() == currentUserId;
        String name = outgoing ? call.getCalleeName() : call.getCallerName();
        long otherId = outgoing ? call.getCalleeId() : call.getCallerId();
        return name == null || name.isBlank() ? "Người dùng #" + otherId : name;
    }

    static String statusText(CallDTO call, long currentUserId) {
        boolean outgoing = call.getCallerId() == currentUserId;
        String status = call.getStatus() == null ? "" : call.getStatus();
        return switch (status) {
            case "RINGING" -> "Đang đổ chuông";
            case "ACCEPTED" -> "Đang diễn ra";
            case "REJECTED" -> outgoing ? "Bị từ chối" : "Đã từ chối";
            case "MISSED" -> outgoing ? "Không trả lời" : "Cuộc gọi nhỡ";
            case "ENDED" -> {
                if (call.getAnsweredAt() > 0) yield "Đã kết thúc";
                if ("CANCELLED".equals(call.getEndReason())) yield outgoing ? "Đã hủy" : "Cuộc gọi nhỡ";
                yield "Không kết nối được";
            }
            default -> status;
        };
    }

    static String durationText(CallDTO call) {
        if (call.getAnsweredAt() <= 0) return "—";
        long end = call.getEndedAt() > 0 ? call.getEndedAt() : System.currentTimeMillis();
        long seconds = Math.max(0, (end - call.getAnsweredAt()) / 1000);
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        return hours > 0
                ? String.format("%d:%02d:%02d", hours, minutes, secs)
                : String.format("%02d:%02d", minutes, secs);
    }
}
