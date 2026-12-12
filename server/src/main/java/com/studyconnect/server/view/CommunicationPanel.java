package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminMessageDTO;

import javax.swing.*;
import java.awt.*;

/** Menu "Quản lý giao tiếp": metadata tin nhắn (không hiển thị nội dung), gọi thoại, gọi video. */
public class CommunicationPanel extends JPanel {
    private final DataTablePanel<AdminMessageDTO> messages = new DataTablePanel<>(
            new String[]{"ID", "Người gửi", "Người nhận", "Độ dài", "Cách gửi", "Trạng thái", "Gửi lúc",
                    "Đã nhận lúc", "Đã đọc lúc"},
            message -> new Object[]{message.id(), message.senderName(), message.receiverName(),
                    message.contentLength(), message.deliveryMode(), statusText(message.status()),
                    ServerTheme.formatTime(message.createdAt()), ServerTheme.formatTime(message.deliveredAt()),
                    ServerTheme.formatTime(message.readAt())},
            message -> message.senderName() + " " + message.receiverName() + " " + message.clientMessageId(),
            "Tìm người gửi, người nhận, mã tin nhắn...");
    private final CallMonitorPanel audioCalls = new CallMonitorPanel();
    private final CallMonitorPanel videoCalls = new CallMonitorPanel();

    public CommunicationPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        for (String status : new String[]{"SENT", "DELIVERED", "READ"}) {
            messages.addFilter("Mọi trạng thái", statusText(status), message -> status.equals(message.status()));
        }
        messages.setEmptyText("Chưa có tin nhắn nào.");
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Tin nhắn", messages);
        tabs.addTab("Gọi thoại", audioCalls);
        tabs.addTab("Gọi video", videoCalls);
        add(tabs, BorderLayout.CENTER);
    }

    private static String statusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "SENT" -> "Đã gửi";
            case "DELIVERED" -> "Đã nhận";
            case "READ" -> "Đã đọc";
            default -> status;
        };
    }

    public DataTablePanel<AdminMessageDTO> messages() { return messages; }
    public CallMonitorPanel audioCalls() { return audioCalls; }
    public CallMonitorPanel videoCalls() { return videoCalls; }
}
