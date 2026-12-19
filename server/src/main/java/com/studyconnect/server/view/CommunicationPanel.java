package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminMessageDTO;
import com.studyconnect.server.model.dao.GroupChatDAO;

import javax.swing.*;
import java.awt.*;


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
    private final DataTablePanel<GroupChatDAO.AdminGroupRow> groups = new DataTablePanel<>(
            new String[]{"ID", "Tên nhóm", "Chủ nhóm", "Thành viên", "Đã rời/bị xóa", "Tin nhắn", "Tin cuối lúc",
                    "Trạng thái", "Tạo lúc"},
            group -> new Object[]{group.id(), group.name(), group.ownerName(), group.activeMembers(),
                    group.formerMembers(), group.messageCount(), ServerTheme.formatTime(group.lastMessageAt()),
                    "ACTIVE".equals(group.status()) ? "Hoạt động" : "Đã giải tán", ServerTheme.formatTime(group.createdAt())},
            group -> group.name() + " " + group.ownerName(),
            "Tìm tên nhóm hoặc chủ nhóm (không hiển thị nội dung)...");
    private final GroupCallMonitorPanel groupCalls = new GroupCallMonitorPanel();

    public CommunicationPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        for (String status : new String[]{"SENT", "DELIVERED", "READ"}) {
            messages.addFilter("Mọi trạng thái", statusText(status), message -> status.equals(message.status()));
        }
        messages.setEmptyText("Chưa có tin nhắn nào.");
        groups.addFilter("Mọi trạng thái", "Hoạt động", group -> "ACTIVE".equals(group.status()));
        groups.addFilter("Mọi trạng thái", "Đã giải tán", group -> !"ACTIVE".equals(group.status()));
        groups.setEmptyText("Chưa có nhóm chat (hoặc chưa áp dụng migration V6).");
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Tin nhắn", messages);
        tabs.addTab("Nhóm chat", groups);
        tabs.addTab("Gọi thoại", audioCalls);
        tabs.addTab("Gọi video", videoCalls);
        tabs.addTab("Gọi nhóm", groupCalls);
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
    public DataTablePanel<GroupChatDAO.AdminGroupRow> groups() { return groups; }
    public GroupCallMonitorPanel groupCalls() { return groupCalls; }
}
