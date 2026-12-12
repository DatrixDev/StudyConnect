package com.studyconnect.server.view;

import com.studyconnect.common.dto.CallDTO;

import javax.swing.*;
import java.awt.*;

/** Phiên gọi đang diễn ra (từ bộ nhớ Server) và lịch sử cuộc gọi (từ database) của một loại cuộc gọi. */
public class CallMonitorPanel extends JPanel {
    private final JLabel relayStatus = new JLabel("Relay chưa chạy.");
    private final DataTablePanel<CallDTO> active = new DataTablePanel<>(
            new String[]{"Mã cuộc gọi", "Người gọi", "Người nhận", "Trạng thái", "Bắt đầu", "Trả lời", "Thời lượng"},
            call -> new Object[]{call.getCallId(), name(call.getCallerName(), call.getCallerId()),
                    name(call.getCalleeName(), call.getCalleeId()), statusText(call.getStatus()),
                    ServerTheme.formatTime(call.getCreatedAt()), ServerTheme.formatTime(call.getAnsweredAt()),
                    call.getAnsweredAt() <= 0 ? "--"
                            : ServerTheme.formatDuration(System.currentTimeMillis() - call.getAnsweredAt())},
            call -> name(call.getCallerName(), call.getCallerId()) + " " + name(call.getCalleeName(), call.getCalleeId()),
            "Tìm người gọi hoặc người nhận...");
    private final DataTablePanel<CallDTO> history = new DataTablePanel<>(
            new String[]{"Mã cuộc gọi", "Người gọi", "Người nhận", "Kết quả", "Lý do kết thúc", "Bắt đầu",
                    "Kết thúc", "Thời lượng"},
            call -> new Object[]{call.getCallId(), name(call.getCallerName(), call.getCallerId()),
                    name(call.getCalleeName(), call.getCalleeId()), statusText(call.getStatus()),
                    reasonText(call.getEndReason()), ServerTheme.formatTime(call.getCreatedAt()),
                    ServerTheme.formatTime(call.getEndedAt()),
                    call.getAnsweredAt() <= 0 || call.getEndedAt() <= 0 ? "--"
                            : ServerTheme.formatDuration(call.getEndedAt() - call.getAnsweredAt())},
            call -> name(call.getCallerName(), call.getCallerId()) + " " + name(call.getCalleeName(), call.getCalleeId())
                    + " " + call.getEndReason(),
            "Tìm trong lịch sử...");

    public CallMonitorPanel() {
        setLayout(new BorderLayout(0, 8));
        setBackground(ServerTheme.BACKGROUND);
        relayStatus.setFont(ServerTheme.font(Font.PLAIN, 13));
        relayStatus.setForeground(ServerTheme.TEXT);
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(title("Đang diễn ra"), BorderLayout.NORTH);
        top.add(active, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        bottom.setOpaque(false);
        bottom.add(title("Lịch sử (300 cuộc gọi gần nhất)"), BorderLayout.NORTH);
        bottom.add(history, BorderLayout.CENTER);
        for (String status : new String[]{"ENDED", "MISSED", "REJECTED"}) {
            history.addFilter("Mọi kết quả", statusText(status), call -> status.equals(call.getStatus()));
        }
        active.setEmptyText("Không có cuộc gọi nào đang diễn ra.");
        history.setEmptyText("Chưa có lịch sử cuộc gọi (hoặc chưa chạy migration V5).");
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
        split.setResizeWeight(0.4);
        split.setBorder(null);
        split.setOpaque(false);
        JPanel status = ServerTheme.card(new BorderLayout());
        status.add(relayStatus, BorderLayout.CENTER);
        add(status, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    private JLabel title(String text) {
        JLabel label = new JLabel(text);
        label.setFont(ServerTheme.font(Font.BOLD, 14));
        label.setForeground(ServerTheme.NAVY);
        return label;
    }

    public void setRelayStatus(String text) {
        relayStatus.setText(text);
    }

    public DataTablePanel<CallDTO> active() { return active; }
    public DataTablePanel<CallDTO> history() { return history; }

    private static String name(String name, long id) {
        return name == null || name.isBlank() ? "User #" + id : name;
    }

    public static String statusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "RINGING" -> "Đang đổ chuông";
            case "ACCEPTED" -> "Đang gọi";
            case "ENDED" -> "Đã kết thúc";
            case "MISSED" -> "Nhỡ";
            case "REJECTED" -> "Bị từ chối";
            default -> status;
        };
    }

    private static String reasonText(String reason) {
        if (reason == null) return "--";
        return switch (reason) {
            case "HANGUP" -> "Gác máy";
            case "CANCELLED" -> "Người gọi hủy";
            case "NO_ANSWER" -> "Không trả lời";
            case "REJECTED" -> "Từ chối";
            case "DISCONNECTED" -> "Mất kết nối";
            case "MEDIA_TIMEOUT" -> "Mất tín hiệu media";
            case "ADMIN" -> "Quản trị viên kết thúc";
            case "SERVER_RESTART" -> "Server khởi động lại";
            default -> reason;
        };
    }
}
