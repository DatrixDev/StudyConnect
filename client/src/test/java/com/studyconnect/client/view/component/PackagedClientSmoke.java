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

/** Also runs in a separate JVM with the packaged JAR as its only application classpath. */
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
