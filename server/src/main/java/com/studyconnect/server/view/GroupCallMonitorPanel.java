package com.studyconnect.server.view;

import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;

import javax.swing.*;
import java.awt.*;
import java.util.stream.Collectors;


public class GroupCallMonitorPanel extends JPanel {
    private final JLabel relayStatus = new JLabel("Relay chưa chạy.");
    private final DataTablePanel<GroupCallDTO> active = new DataTablePanel<>(
            new String[]{"Mã cuộc gọi", "Nhóm", "Loại", "Người bắt đầu", "Đang tham gia", "Người tham gia",
                    "Bắt đầu", "Thời lượng"},
            call -> new Object[]{shortId(call.getCallId()), call.getGroupName(), typeText(call.getType()),
                    call.getStartedByName(), joined(call) + "/" + call.getMaxParticipants(), participantNames(call),
                    ServerTheme.formatTime(call.getStartedAt()),
                    call.getStartedAt() <= 0 ? "--"
                            : ServerTheme.formatDuration(System.currentTimeMillis() - call.getStartedAt())},
            call -> call.getGroupName() + " " + call.getStartedByName() + " " + participantNames(call),
            "Tìm nhóm hoặc người tham gia...");
    private final DataTablePanel<GroupCallDTO> history = new DataTablePanel<>(
            new String[]{"Mã cuộc gọi", "Nhóm", "Loại", "Người bắt đầu", "Trạng thái", "Đông nhất/Tối đa",
                    "Bắt đầu", "Kết thúc", "Lý do kết thúc", "Thời lượng"},
            call -> new Object[]{shortId(call.getCallId()), call.getGroupName(), typeText(call.getType()),
                    call.getStartedByName(), GroupCallDTO.ACTIVE.equals(call.getStatus()) ? "Đang diễn ra" : "Đã kết thúc",
                    call.getPeakParticipants() + "/" + call.getMaxParticipants(),
                    ServerTheme.formatTime(call.getStartedAt()), ServerTheme.formatTime(call.getEndedAt()),
                    reasonText(call.getEndReason()),
                    call.getEndedAt() <= 0 || call.getStartedAt() <= 0 ? "--"
                            : ServerTheme.formatDuration(call.getEndedAt() - call.getStartedAt())},
            call -> call.getGroupName() + " " + call.getStartedByName() + " " + call.getEndReason(),
            "Tìm trong lịch sử cuộc gọi nhóm...");

    public GroupCallMonitorPanel() {
        setLayout(new BorderLayout(0, 8));
        setBackground(ServerTheme.BACKGROUND);
        relayStatus.setFont(ServerTheme.font(Font.PLAIN, 13));
        relayStatus.setForeground(ServerTheme.TEXT);
        active.addFilter("Mọi loại", "Thoại", call -> "AUDIO".equals(call.getType()));
        active.addFilter("Mọi loại", "Video", call -> "VIDEO".equals(call.getType()));
        history.addFilter("Mọi loại", "Thoại", call -> "AUDIO".equals(call.getType()));
        history.addFilter("Mọi loại", "Video", call -> "VIDEO".equals(call.getType()));
        active.setEmptyText("Không có cuộc gọi nhóm nào đang diễn ra.");
        history.setEmptyText("Chưa có lịch sử cuộc gọi nhóm (hoặc chưa áp dụng migration V7).");
        active.setColumnWidths(90, 180, 60, 130, 90, 320, 150, 90);
        JPanel top = section("Đang diễn ra", active);
        JPanel bottom = section("Lịch sử (300 cuộc gọi nhóm gần nhất)", history);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
        split.setResizeWeight(0.4);
        split.setBorder(null);
        split.setOpaque(false);
        JPanel status = ServerTheme.card(new BorderLayout());
        status.add(relayStatus, BorderLayout.CENTER);
        add(status, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    private static JPanel section(String title, JComponent content) {
        JLabel label = new JLabel(title);
        label.setFont(ServerTheme.font(Font.BOLD, 14));
        label.setForeground(ServerTheme.NAVY);
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setOpaque(false);
        panel.add(label, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        return panel;
    }

    public void setRelayStatus(String text) {
        relayStatus.setText(text);
    }

    public DataTablePanel<GroupCallDTO> active() { return active; }
    public DataTablePanel<GroupCallDTO> history() { return history; }


    public static String detailText(GroupCallDTO call) {
        StringBuilder text = new StringBuilder();
        text.append("Mã cuộc gọi: ").append(call.getCallId())
                .append("\nNhóm: ").append(call.getGroupName()).append(" (#").append(call.getGroupId()).append(')')
                .append("\nLoại: ").append(typeText(call.getType()))
                .append("\nNgười bắt đầu: ").append(call.getStartedByName())
                .append("\nTối đa: ").append(call.getMaxParticipants()).append(" người  •  Đông nhất: ")
                .append(call.getPeakParticipants())
                .append("\nBắt đầu: ").append(ServerTheme.formatTime(call.getStartedAt()))
                .append("\nKết thúc: ").append(ServerTheme.formatTime(call.getEndedAt()))
                .append("  •  Lý do: ").append(reasonText(call.getEndReason()))
                .append("\n\nNgười tham gia:");
        for (GroupCallParticipantDTO participant : call.getParticipants()) {
            text.append("\n- ").append(participant.getDisplayName()).append(" (#").append(participant.getUserId())
                    .append("): ").append(stateText(participant.getState()))
                    .append(participant.getJoinedAt() > 0 ? ", vào " + ServerTheme.formatTime(participant.getJoinedAt()) : "")
                    .append(participant.getLeftAt() > 0 ? ", ra " + ServerTheme.formatTime(participant.getLeftAt()) : "")
                    .append(participant.getLeaveReason() == null ? "" : " — " + reasonText(participant.getLeaveReason()));
        }
        return text.toString();
    }

    private static int joined(GroupCallDTO call) {
        return (int) call.getParticipants().stream().filter(GroupCallParticipantDTO::isJoined).count();
    }

    private static String participantNames(GroupCallDTO call) {
        return call.getParticipants().stream().filter(GroupCallParticipantDTO::isJoined)
                .map(GroupCallParticipantDTO::getDisplayName).collect(Collectors.joining(", "));
    }

    private static String shortId(String callId) {
        return callId == null ? "--" : callId.length() > 8 ? callId.substring(0, 8) : callId;
    }

    private static String typeText(String type) {
        return "VIDEO".equals(type) ? "Video" : "Thoại";
    }

    private static String stateText(String state) {
        if (state == null) return "--";
        return switch (state) {
            case GroupCallParticipantDTO.INVITED -> "Được mời";
            case GroupCallParticipantDTO.JOINED -> "Đang tham gia";
            case GroupCallParticipantDTO.DECLINED -> "Từ chối";
            case GroupCallParticipantDTO.MISSED -> "Nhỡ";
            case GroupCallParticipantDTO.LEFT -> "Đã rời";
            case GroupCallParticipantDTO.REMOVED -> "Bị đưa ra (mất quyền)";
            default -> state;
        };
    }

    static String reasonText(String reason) {
        if (reason == null || reason.isBlank()) return "--";
        return switch (reason) {
            case "ENDED_BY_USER" -> "Người bắt đầu kết thúc cho cả nhóm";
            case "HANGUP" -> "Rời cuộc gọi";
            case "EMPTY" -> "Không còn ai trong cuộc gọi";
            case "ALONE" -> "Chỉ còn một người";
            case "NO_ANSWER" -> "Không ai tham gia";
            case "ADMIN" -> "Quản trị viên kết thúc";
            case "SERVER_RESTART" -> "Server khởi động lại";
            case "DISCONNECTED" -> "Mất kết nối TCP";
            case "MEDIA_TIMEOUT" -> "Mất tín hiệu media";
            case "MEMBERSHIP" -> "Mất quyền (rời/bị xóa khỏi nhóm hoặc khóa tài khoản)";
            case "GROUP_DISBANDED" -> "Nhóm bị giải tán";
            default -> reason;
        };
    }
}
