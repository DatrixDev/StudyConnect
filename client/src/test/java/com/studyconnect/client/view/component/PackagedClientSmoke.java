package com.studyconnect.client.view.component;

import com.studyconnect.client.view.message.MessageBubble;
import com.studyconnect.client.view.message.MessagesPanel;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.common.dto.UserDTO;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;


public final class PackagedClientSmoke {
    public static void main(String[] args) throws Exception {
        verify();
        System.out.println("Client icons and online-user/attachment/message components: OK");
    }

    static void verify() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage image = new BufferedImage(600, 200, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            try {
                for (MainTheme.IconType type : MainTheme.IconType.values()) {
                    if (MainTheme.class.getResource(type.getResourcePath()) == null) {
                        throw new AssertionError("Missing packaged resource: " + type.getResourcePath());
                    }
                    MainTheme.svgIcon(type, 24, MainTheme.NAVY).paintIcon(null, graphics, 0, 0);
                }
                UserDTO user = new UserDTO(1, "smoke", "Component smoke", null, null, false);
                paint(new OnlineUserItem(user, true, () -> { }), graphics);
                paint(new AttachmentCard("component.txt", "24 bytes", "DOCUMENT"), graphics);
                for (MessageStatus status : MessageStatus.values()) {
                    MessageDTO message = new MessageDTO(1, 1, 2, "Component smoke", 1, false);
                    message.setStatus(status);
                    paint(new MessageBubble(message, true), graphics);
                    paint(new MessageBubble(message, false), graphics);
                }
                verifyMessageComposer(graphics);
                verifyGroupConversation(graphics);
            } finally {
                graphics.dispose();
            }
        });
    }

    private static void verifyMessageComposer(Graphics2D graphics) {
        MessagesPanel panel = new MessagesPanel(1);
        ConversationDTO peer = new ConversationDTO();
        peer.setOtherUserId(2);
        peer.setOtherUserName("Component smoke peer");
        panel.openConversation(peer);
        MessageDTO history = new MessageDTO(1, 2, 1, "History", 1, true);
        panel.setMessages(java.util.List.of(history));
        java.util.List<String> submitted = new java.util.ArrayList<>();
        panel.setSendListener(text -> {
            submitted.add(text);
            MessageDTO pending = new MessageDTO(0, 1, 2, text, 1, false);
            pending.setClientMessageId("smoke-" + submitted.size());
            pending.setStatus(MessageStatus.SENDING);
            if (!panel.addMessage(pending, true)) throw new AssertionError("Pending message was not added");
            for (MessageStatus status : MessageStatus.values()) {
                pending.setStatus(status);
                panel.updateMessageStatus(pending);
                paint(panel, graphics);
            }
        });
        JTextArea composer = descendants(panel).stream()
                .filter(JTextArea.class::isInstance).map(JTextArea.class::cast)
                .filter(area -> area.getActionMap().get("send-message") != null)
                .findFirst().orElseThrow();
        JButton send = descendants(panel).stream()
                .filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(button -> "Gửi tin nhắn".equals(button.getAccessibleContext().getAccessibleName()))
                .findFirst().orElseThrow();
        composer.setText("Send by button");
        send.doClick(0);
        composer.setText("Send by Enter");
        composer.getActionMap().get("send-message").actionPerformed(
                new java.awt.event.ActionEvent(composer, 0, "send-message"));
        if (!submitted.equals(java.util.List.of("Send by button", "Send by Enter"))) {
            throw new AssertionError("Button/Enter submission did not reach the send listener");
        }
    }


    private static void verifyGroupConversation(Graphics2D graphics) {
        MessagesPanel panel = new MessagesPanel(1);
        ConversationDTO direct = new ConversationDTO();
        direct.setOtherUserId(2);
        direct.setOtherUserName("Bình");
        panel.setConversations(java.util.List.of(direct));
        ConversationDTO group = new ConversationDTO();
        group.setType(ConversationDTO.TYPE_GROUP);
        group.setGroupId(7);
        group.setGroupName("Nhóm ôn thi");
        group.setMemberCount(3);
        group.setMyRole(com.studyconnect.common.dto.GroupMemberDTO.OWNER);
        panel.setGroupConversations(java.util.List.of(group));
        if (!"U:2".equals(direct.conversationKey()) || !"G:7".equals(group.conversationKey())) {
            throw new AssertionError("Conversation keys must separate direct and group chats");
        }
        panel.openConversation(group);
        if (panel.getSelectedGroupId() != 7 || panel.getSelectedUserId() != 0) {
            throw new AssertionError("Opening a group must not select a direct peer (no 1-1 call target)");
        }
        MessageDTO system = groupMessage(10, 1, "An đã tạo nhóm", MessageDTO.TYPE_SYSTEM);
        MessageDTO fromBinh = groupMessage(11, 2, "Chào nhóm", MessageDTO.TYPE_TEXT);
        fromBinh.setSenderName("Bình");
        MessageDTO mine = groupMessage(12, 1, "Chào mọi người", MessageDTO.TYPE_TEXT);
        panel.setMessages(java.util.List.of(system, fromBinh, mine), true);
        panel.setGroupMembers(7, java.util.List.of(member(1, "OWNER", 0), member(2, "MEMBER", 0),
                member(3, "MEMBER", 0)));
        panel.applyGroupReceipt(new com.studyconnect.common.dto.GroupReceiptDTO(7, 2, 12, 12, 1));
        if (mine.getReadCount() != 1 || mine.getRecipientCount() != 2 || mine.getStatus() != MessageStatus.SENT) {
            throw new AssertionError("Group read receipts are not computed per member");
        }
        panel.applyGroupReceipt(new com.studyconnect.common.dto.GroupReceiptDTO(7, 3, 12, 12, 2));
        if (mine.getStatus() != MessageStatus.READ) throw new AssertionError("All members read -> READ");
        paint(panel, graphics);
        paint(MessageBubble.forGroup(fromBinh, false, null), graphics);
        paint(MessageBubble.forGroup(mine, true, "Đã xem: Bình, Chi"), graphics);
        if (!panel.removeConversation("G:7") || panel.getSelectedKey() != null) {
            throw new AssertionError("Removing the open group must close it");
        }
        if (!GraphicsEnvironment.isHeadless()) {
            com.studyconnect.client.view.message.CreateGroupDialog create =
                    com.studyconnect.client.view.message.CreateGroupDialog.forCreate(null, 1, 50, 100);
            create.setSearchResults(java.util.List.of(new UserDTO(2, "binh", "Bình", null, null, true)));
            create.dispose();
            com.studyconnect.client.view.message.GroupInfoDialog info =
                    new com.studyconnect.client.view.message.GroupInfoDialog(null, 1);
            info.setDetail(new com.studyconnect.common.dto.GroupDetailDTO(group, java.util.List.of(
                    member(1, "OWNER", 0), member(2, "MEMBER", 0)), 50, "Chính sách lịch sử"));
            info.dispose();
        }
        verifyGroupCallFrame();
    }


    private static void verifyGroupCallFrame() {
        com.studyconnect.common.dto.GroupCallParticipantDTO left =
                new com.studyconnect.common.dto.GroupCallParticipantDTO(4, "Dũng", "LEFT");
        left.setLeaveReason("MEDIA_TIMEOUT");
        if (!"mất kết nối media".equals(com.studyconnect.client.view.call.GroupCallFrame.stateText(left))) {
            throw new AssertionError("Group call participant state text");
        }
        if (GraphicsEnvironment.isHeadless()) return;
        com.studyconnect.common.dto.GroupCallDTO call = new com.studyconnect.common.dto.GroupCallDTO();
        call.setCallId("call-1");
        call.setGroupId(7);
        call.setGroupName("Nhóm ôn thi");
        call.setType("VIDEO");
        call.setStatus(com.studyconnect.common.dto.GroupCallDTO.ACTIVE);
        call.setMaxParticipants(6);
        java.util.List<com.studyconnect.common.dto.GroupCallParticipantDTO> participants = new java.util.ArrayList<>();
        participants.add(new com.studyconnect.common.dto.GroupCallParticipantDTO(1, "An", "JOINED"));
        participants.add(new com.studyconnect.common.dto.GroupCallParticipantDTO(2, "Bình", "JOINED"));
        participants.add(new com.studyconnect.common.dto.GroupCallParticipantDTO(3, "Chi", "JOINED"));
        participants.add(left);
        call.setParticipants(participants);
        com.studyconnect.client.view.call.GroupCallFrame frame =
                new com.studyconnect.client.view.call.GroupCallFrame(call, 1, "An", true, () -> { });
        try {
            if (frame.tileCount() != 3 || frame.hasTileFor(4)) throw new AssertionError("Group call tiles");
            frame.showRemoteFrame(2, new BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB));
            frame.setSpeakers(java.util.Set.of(2L), false);
            participants.set(2, new com.studyconnect.common.dto.GroupCallParticipantDTO(3, "Chi", "LEFT"));
            frame.updateCall(call);
            if (frame.tileCount() != 2 || frame.hasTileFor(3)) throw new AssertionError("Left participant tile");
            frame.setSize(900, 600);
            frame.getContentPane().doLayout();
            BufferedImage image = new BufferedImage(900, 600, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            frame.getContentPane().printAll(graphics);
            graphics.dispose();
        } finally {
            frame.dispose();
        }
    }

    private static MessageDTO groupMessage(long id, long senderId, String content, String type) {
        MessageDTO message = new MessageDTO(id, senderId, 0, content, 1_700_000_000_000L + id, false);
        message.setClientMessageId("group-" + id);
        message.setGroupId(7);
        message.setMessageType(type);
        message.setStatus(MessageStatus.SENT);
        return message;
    }

    private static com.studyconnect.common.dto.GroupMemberDTO member(long id, String role, long visibleFrom) {
        com.studyconnect.common.dto.GroupMemberDTO member = new com.studyconnect.common.dto.GroupMemberDTO();
        member.setUserId(id);
        member.setUsername("user" + id);
        member.setFullName("Thành viên " + id);
        member.setRole(role);
        member.setVisibleFromMessageId(visibleFrom);
        return member;
    }

    private static java.util.List<Component> descendants(Container root) {
        java.util.List<Component> result = new java.util.ArrayList<>();
        for (Component component : root.getComponents()) {
            result.add(component);
            if (component instanceof Container child) result.addAll(descendants(child));
        }
        return result;
    }

    private static void paint(JComponent component, Graphics2D graphics) {
        component.setSize(600, 200);
        component.doLayout();
        component.printAll(graphics);
    }
}
