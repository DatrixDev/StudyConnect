package com.studyconnect.client.view.message;

import com.studyconnect.client.view.component.AvatarView;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.common.dto.UserDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.DefaultEditorKit;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;


public class MessagesPanel extends JPanel {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final long currentUserId;
    private final MainTheme.SearchField searchField =
            new MainTheme.SearchField("Tìm kiếm cuộc trò chuyện...");
    private final JPanel conversationList = verticalPanel();
    private final JPanel messageList = verticalPanel();
    private final JScrollPane messageScroll = MainTheme.scrollPane(messageList);
    private final JPanel chatContent = new JPanel(new BorderLayout());
    private final CardLayout chatLayout = new CardLayout();
    private final JPanel chatDeck = new JPanel(chatLayout);
    private final JLabel emptyState = new JLabel(
            "Chọn một cuộc trò chuyện để bắt đầu", SwingConstants.CENTER);
    private final JLabel chatName = new JLabel();
    private final JLabel chatStatus = new JLabel();
    private final JPanel avatarHost = new JPanel(new BorderLayout());
    private final JTextArea composer = new JTextArea(2, 20);
    private final JButton sendButton = createSendButton();
    private final JButton loadOlderButton = MainTheme.textButton("Tải tin nhắn cũ hơn", false);

    private final Map<String, ConversationDTO> conversations = new LinkedHashMap<>();
    private final Map<String, MessageDTO> messages = new LinkedHashMap<>();

    private final Map<Long, GroupMemberDTO> groupMembers = new LinkedHashMap<>();
    private long groupMembersFor;
    private Consumer<ConversationDTO> selectionListener;
    private Consumer<String> sendListener;
    private IntConsumer unreadCountListener;
    private Runnable loadOlderListener;
    private Runnable createGroupListener;
    private Runnable groupInfoListener;
    private String selectedKey;
    private boolean hasOlderMessages;
    private boolean loadingOlder;
    private boolean directConversationsLoaded;

    private JButton audioButton;
    private JButton videoButton;
    private JButton groupInfoButton;

    private final JButton joinCallButton = new JButton("Tham gia cuộc gọi");
    private Consumer<ConversationDTO> joinGroupCallListener;
    private boolean groupCallsAvailable;
    private int groupCallLimit = 6;
    private final JButton callHistoryButton = new JButton("Lịch sử cuộc gọi");
    private final JButton createGroupButton = new JButton("Tạo nhóm");
    private Consumer<MessageDTO> retryListener;

    private JButton emojiButton;

    public MessagesPanel(long currentUserId) {
        if (currentUserId <= 0) throw new IllegalArgumentException("User ID không hợp lệ");
        this.currentUserId = currentUserId;
        setLayout(new BorderLayout());
        setOpaque(false);
        setBorder(new EmptyBorder(8, 20, 16, 20));
        add(createConversationColumn(), BorderLayout.WEST);
        add(createChatColumn(), BorderLayout.CENTER);
        bindComposerKeys();
    }

    public void setConversationSelectionListener(Consumer<ConversationDTO> listener) {
        this.selectionListener = listener;
    }

    public void setSendListener(Consumer<String> listener) {
        this.sendListener = listener;
    }

    public void setUnreadCountListener(IntConsumer listener) {
        this.unreadCountListener = listener;
        notifyUnreadChanged();
    }

    public void setLoadOlderListener(Runnable listener) {
        this.loadOlderListener = listener;
    }

    public void setCreateGroupListener(Runnable listener) {
        this.createGroupListener = listener;
    }

    public void setGroupInfoListener(Runnable listener) {
        this.groupInfoListener = listener;
    }



    public void setGroupCallsAvailable(boolean available, int limit) {
        groupCallsAvailable = available;
        if (limit > 0) groupCallLimit = limit;
        ConversationDTO selected = getSelectedConversation();
        if (selected != null) updateHeader(selected);
    }

    public void setJoinGroupCallListener(Consumer<ConversationDTO> listener) {
        joinGroupCallListener = listener;
    }


    public void updateGroupCall(com.studyconnect.common.dto.GroupCallDTO call) {
        if (call == null) return;
        ConversationDTO conversation = conversations.get(ConversationDTO.groupKey(call.getGroupId()));
        if (conversation == null) return;
        if (call.isActive()) {
            conversation.setActiveCallId(call.getCallId());
            conversation.setActiveCallType(call.getType());
            conversation.setActiveCallParticipants(call.joinedCount());
        } else if (call.getCallId().equals(conversation.getActiveCallId())) {
            conversation.setActiveCallId(null);
            conversation.setActiveCallType(null);
            conversation.setActiveCallParticipants(0);
        }
        if (conversation.conversationKey().equals(selectedKey)) updateHeader(conversation);
    }

    public void setGroupsAvailable(boolean available, String reason) {
        createGroupButton.setVisible(true);
        createGroupButton.setEnabled(available);
        createGroupButton.setToolTipText(available
                ? "Tạo nhóm chat với nhiều người"
                : (reason == null || reason.isBlank() ? "Server chưa hỗ trợ chat nhóm" : reason));
    }


    public void setConversations(List<ConversationDTO> values) {
        conversations.entrySet().removeIf(entry -> !entry.getValue().isGroup());
        if (values != null) {
            values.stream()
                    .filter(item -> item != null && !item.isGroup() && item.getOtherUserId() > 0)
                    .forEach(item -> conversations.put(item.conversationKey(), item));
        }
        directConversationsLoaded = true;
        afterConversationsChanged();
    }


    public void setGroupConversations(List<ConversationDTO> values) {
        conversations.entrySet().removeIf(entry -> entry.getValue().isGroup());
        if (values != null) {
            values.stream()
                    .filter(item -> item != null && item.isGroup() && item.getGroupId() > 0)
                    .forEach(item -> {
                        item.setType(ConversationDTO.TYPE_GROUP);
                        conversations.put(item.conversationKey(), item);
                    });
        }
        afterConversationsChanged();
    }


    public void upsertConversation(ConversationDTO conversation) {
        if (conversation == null) return;
        if (conversation.isGroup()) conversation.setType(ConversationDTO.TYPE_GROUP);
        conversations.put(conversation.conversationKey(), conversation);
        afterConversationsChanged();
    }


    public boolean removeConversation(String key) {
        if (key == null) return false;
        conversations.remove(key);
        boolean wasSelected = key.equals(selectedKey);
        if (wasSelected) {
            selectedKey = null;
            messages.clear();
            groupMembers.clear();
            groupMembersFor = 0;
            messageList.removeAll();
            chatLayout.show(chatDeck, "empty");
        }
        afterConversationsChanged();
        return wasSelected;
    }

    public ConversationDTO getConversation(String key) {
        return key == null ? null : conversations.get(key);
    }

    private void afterConversationsChanged() {
        renderConversations();
        ConversationDTO selected = getSelectedConversation();
        if (selected != null) updateHeader(selected);
        notifyUnreadChanged();
    }

    public void setConversationLoading(boolean loading) {
        if (loading && conversations.isEmpty()) {
            conversationList.removeAll();
            conversationList.add(statusLabel("Đang tải hội thoại..."));
            refresh(conversationList);
        }
    }

    public void openConversation(ConversationDTO conversation) {
        if (conversation == null) return;
        String key = conversation.conversationKey();
        ConversationDTO known = conversations.get(key);
        if (known == null) {
            conversations.put(key, conversation);
            known = conversation;
        }
        boolean switching = !key.equals(selectedKey);
        selectedKey = key;
        known.setUnreadCount(0);
        if (switching || !known.isGroup() || groupMembersFor != known.getGroupId()) {
            groupMembers.clear();
            groupMembersFor = 0;
        }
        updateHeader(known);
        chatLayout.show(chatDeck, "chat");
        messages.clear();
        hasOlderMessages = false;
        loadingOlder = false;
        messageList.removeAll();
        messageList.add(statusLabel("Đang tải tin nhắn..."));
        refresh(messageList);
        renderConversations();
        notifyUnreadChanged();
    }

    public void setMessages(List<MessageDTO> values) {
        setMessages(values, false);
    }

    public void setMessages(List<MessageDTO> values, boolean hasOlder) {
        messages.clear();
        hasOlderMessages = hasOlder;
        loadingOlder = false;
        if (values != null) {
            values.stream()
                    .filter(this::hasMessageIdentity)
                    .forEach(item -> messages.put(messageKey(item), item));
        }
        recomputeGroupStatuses();
        renderMessages(true, -1);
    }


    public void prependMessages(List<MessageDTO> older, boolean hasOlder) {
        loadingOlder = false;
        hasOlderMessages = hasOlder;
        int oldHeight = messageList.getPreferredSize().height;
        int oldValue = messageScroll.getVerticalScrollBar().getValue();
        if (older != null) {
            for (MessageDTO message : older) {
                if (hasMessageIdentity(message)) messages.putIfAbsent(messageKey(message), message);
            }
        }
        recomputeGroupStatuses();
        renderMessages(false, -1);
        SwingUtilities.invokeLater(() -> {
            int delta = messageList.getPreferredSize().height - oldHeight;
            messageScroll.getVerticalScrollBar().setValue(Math.max(0, oldValue + delta));
        });
    }

    public void setLoadingOlder(boolean loading) {
        loadingOlder = loading;
        loadOlderButton.setEnabled(!loading);
        loadOlderButton.setText(loading ? "Đang tải..." : "Tải tin nhắn cũ hơn");
    }


    public long getOldestMessageId() {
        return messages.values().stream().mapToLong(MessageDTO::getId).filter(id -> id > 0).min().orElse(0L);
    }

    public long getNewestMessageId() {
        return messages.values().stream().mapToLong(MessageDTO::getId).max().orElse(0L);
    }

    public boolean addMessage(MessageDTO message, boolean forceScroll) {
        if (!hasMessageIdentity(message)) {
            return false;
        }
        String key = messageKey(message);
        boolean added = !messages.containsKey(key);
        boolean nearBottom = isNearBottom();
        int oldValue = messageScroll.getVerticalScrollBar().getValue();
        messages.put(key, message);
        recomputeGroupStatus(message);
        renderMessages(forceScroll || nearBottom, oldValue);
        return added;
    }

    public void markMessagesRead(List<Long> messageIds, long readAt) {
        markMessagesRead(messageIds, List.of(), readAt);
    }

    public void markMessagesRead(
            List<Long> messageIds,
            List<String> clientMessageIds,
            long readAt
    ) {
        if ((messageIds == null || messageIds.isEmpty())
                && (clientMessageIds == null || clientMessageIds.isEmpty())) return;
        boolean changed = false;
        for (MessageDTO message : messages.values()) {
            if (message.isGroupMessage()) continue;
            boolean matchesServerId = messageIds != null && messageIds.contains(message.getId());
            boolean matchesClientId = clientMessageIds != null
                    && clientMessageIds.contains(message.getClientMessageId());
            if ((matchesServerId || matchesClientId)
                    && message.getSenderId() == currentUserId) {
                message.setStatus(MessageStatus.READ);
                message.setReadAt(readAt);
                changed = true;
            }
        }
        if (changed) renderMessages(false, messageScroll.getVerticalScrollBar().getValue());
    }

    public void updateMessageStatus(MessageDTO message) {
        if (!hasMessageIdentity(message)) return;
        MessageDTO current = messages.get(messageKey(message));
        if (current == null && message.getId() > 0) {
            current = messages.values().stream()
                    .filter(item -> item.getId() == message.getId()
                            && item.getGroupId() == message.getGroupId())
                    .findFirst().orElse(null);
        }
        if (current != null || belongsToSelectedConversation(message)) {
            addMessage(message, false);
        }
        updateConversationForMessage(message, false);
    }


    public boolean updateConversationForMessage(MessageDTO message, boolean incrementUnread) {
        if (message == null) return true;
        String key;
        if (message.isGroupMessage()) {
            key = ConversationDTO.groupKey(message.getGroupId());
            ConversationDTO conversation = conversations.get(key);
            if (conversation == null) return false;
            applyLastMessage(conversation, message, incrementUnread && !message.isSystemMessage()
                    && message.getSenderId() != currentUserId, key);
            return true;
        }
        long otherId = message.getSenderId() == currentUserId
                ? message.getReceiverId() : message.getSenderId();
        key = ConversationDTO.directKey(otherId);
        ConversationDTO conversation = conversations.get(key);
        if (conversation == null) {
            conversation = new ConversationDTO();
            conversation.setOtherUserId(otherId);
            conversation.setOtherUserName(message.getSenderName());
            conversation.setOtherUserAvatarUrl(message.getSenderAvatarUrl());
            conversations.put(key, conversation);
        }
        applyLastMessage(conversation, message, incrementUnread, key);
        return true;
    }

    private void applyLastMessage(ConversationDTO conversation, MessageDTO message, boolean incrementUnread,
                                  String key) {
        MessageDTO last = conversation.getLastMessage();
        if (last == null || last.getSentAt() <= message.getSentAt() || sameMessage(last, message)) {
            conversation.setLastMessage(message);
        }
        if (incrementUnread && !key.equals(selectedKey)) {
            conversation.setUnreadCount(conversation.getUnreadCount() + 1);
        }
        renderConversations();
        notifyUnreadChanged();
    }

    private boolean sameMessage(MessageDTO first, MessageDTO second) {
        if (first.getClientMessageId() != null && first.getClientMessageId().equals(second.getClientMessageId())) {
            return true;
        }
        return first.getId() > 0 && first.getId() == second.getId();
    }

    public void updateOnlineUsers(Set<Long> onlineUserIds) {
        Set<Long> safeIds = onlineUserIds == null ? Set.of() : onlineUserIds;
        conversations.values().stream().filter(conversation -> !conversation.isGroup()).forEach(
                conversation -> conversation.setOnline(safeIds.contains(conversation.getOtherUserId())));
        groupMembers.values().forEach(member -> member.setOnline(safeIds.contains(member.getUserId())));
        afterConversationsChanged();
    }

    public void mergeOnlineUsers(List<UserDTO> onlineUsers) {
        Set<Long> onlineIds = new HashSet<>();
        if (onlineUsers != null) {
            for (UserDTO user : onlineUsers) {
                if (user == null || user.getId() <= 0 || user.getId() == currentUserId) continue;
                onlineIds.add(user.getId());
                String key = ConversationDTO.directKey(user.getId());
                ConversationDTO conversation = conversations.get(key);
                if (conversation == null) {
                    conversation = new ConversationDTO();
                    conversation.setOtherUserId(user.getId());
                    conversations.put(key, conversation);
                }
                conversation.setOtherUsername(user.getUsername());
                conversation.setOtherUserName(user.getFullName());
                conversation.setOtherUserAvatarUrl(user.getAvatarUrl());
                conversation.setOnline(true);
            }
        }
        conversations.values().stream().filter(item -> !item.isGroup())
                .forEach(item -> item.setOnline(onlineIds.contains(item.getOtherUserId())));
        groupMembers.values().forEach(member -> member.setOnline(onlineIds.contains(member.getUserId())));
        afterConversationsChanged();
    }


    public long getSelectedUserId() {
        ConversationDTO selected = getSelectedConversation();
        return selected == null || selected.isGroup() ? 0L : selected.getOtherUserId();
    }


    public long getSelectedGroupId() {
        ConversationDTO selected = getSelectedConversation();
        return selected == null || !selected.isGroup() ? 0L : selected.getGroupId();
    }

    public String getSelectedKey() {
        return selectedKey;
    }

    public ConversationDTO getSelectedConversation() {
        return selectedKey == null ? null : conversations.get(selectedKey);
    }

    public List<ConversationDTO> getDirectConversations() {
        return conversations.values().stream().filter(item -> !item.isGroup()).toList();
    }

    public boolean isDirectConversationsLoaded() {
        return directConversationsLoaded;
    }



    public void setGroupMembers(long groupId, List<GroupMemberDTO> members) {
        if (groupId <= 0 || groupId != getSelectedGroupId()) return;
        groupMembers.clear();
        groupMembersFor = groupId;
        if (members != null) {
            for (GroupMemberDTO member : members) {
                if (member != null && member.getUserId() > 0) groupMembers.put(member.getUserId(), member);
            }
        }
        ConversationDTO selected = getSelectedConversation();
        if (selected != null) {
            selected.setMemberCount(groupMembers.size());
            updateHeader(selected);
        }
        recomputeGroupStatuses();
        renderMessages(false, messageScroll.getVerticalScrollBar().getValue());
    }

    public List<GroupMemberDTO> getGroupMembers() {
        return new ArrayList<>(groupMembers.values());
    }


    public void applyGroupReceipt(GroupReceiptDTO receipt) {
        if (receipt == null || receipt.getGroupId() != groupMembersFor || receipt.getGroupId() <= 0) return;
        GroupMemberDTO member = groupMembers.get(receipt.getUserId());
        if (member == null) return;
        member.setLastDeliveredMessageId(Math.max(member.getLastDeliveredMessageId(),
                receipt.getLastDeliveredMessageId()));
        member.setLastReadMessageId(Math.max(member.getLastReadMessageId(), receipt.getLastReadMessageId()));
        if (recomputeGroupStatuses()) renderMessages(false, messageScroll.getVerticalScrollBar().getValue());
    }

    private boolean recomputeGroupStatuses() {
        boolean changed = false;
        for (MessageDTO message : messages.values()) {
            changed |= recomputeGroupStatus(message);
        }
        return changed;
    }

    private boolean recomputeGroupStatus(MessageDTO message) {
        if (message == null || !message.isGroupMessage() || message.isSystemMessage()
                || message.getSenderId() != currentUserId || message.getId() <= 0
                || groupMembersFor != message.getGroupId() || groupMembers.isEmpty()) {
            return false;
        }
        int recipients = 0;
        int delivered = 0;
        int read = 0;
        for (GroupMemberDTO member : groupMembers.values()) {
            if (member.getUserId() == currentUserId || member.getVisibleFromMessageId() >= message.getId()) continue;
            recipients++;
            boolean hasRead = member.getLastReadMessageId() >= message.getId();
            if (hasRead) read++;
            if (hasRead || member.getLastDeliveredMessageId() >= message.getId()) delivered++;
        }
        MessageStatus status = recipients > 0 && read >= recipients ? MessageStatus.READ
                : recipients > 0 && delivered >= recipients ? MessageStatus.DELIVERED : MessageStatus.SENT;
        boolean changed = message.getRecipientCount() != recipients || message.getReadCount() != read
                || message.getDeliveredCount() != delivered || message.getStatus() != status;
        message.setRecipientCount(recipients);
        message.setReadCount(read);
        message.setDeliveredCount(delivered);
        message.setStatus(status);
        return changed;
    }

    private String readersTooltip(MessageDTO message) {
        if (groupMembersFor != message.getGroupId() || groupMembers.isEmpty()) return null;
        List<String> readers = new ArrayList<>();
        for (GroupMemberDTO member : groupMembers.values()) {
            if (member.getUserId() != currentUserId && member.getLastReadMessageId() >= message.getId()) {
                readers.add(member.displayName());
            }
        }
        if (readers.isEmpty()) return "Chưa có ai xem";
        return "Đã xem: " + String.join(", ", readers);
    }



    public void setSending(boolean sending) {
        sendButton.setEnabled(!sending);
        sendButton.setToolTipText(sending ? "Đang gửi tin nhắn..." : "Gửi tin nhắn");
    }

    public void clearComposerIfUnchanged(String sentText) {
        if (composer.getText().trim().equals(sentText)) composer.setText("");
        composer.requestFocusInWindow();
    }

    public void showError(String message) {
        javax.swing.JOptionPane.showMessageDialog(
                this,
                message == null || message.isBlank() ? "Đã xảy ra lỗi." : message,
                "Tin nhắn",
                javax.swing.JOptionPane.ERROR_MESSAGE
        );
    }

    public void showInfo(String message) {
        javax.swing.JOptionPane.showMessageDialog(this, message, "Tin nhắn",
                javax.swing.JOptionPane.INFORMATION_MESSAGE);
    }

    private JComponent createConversationColumn() {
        MainTheme.RoundedPanel column = new MainTheme.RoundedPanel(18);
        column.setLayout(new BorderLayout(0, 12));
        column.setPreferredSize(new Dimension(340, 0));
        column.setBorder(new EmptyBorder(16, 14, 14, 14));
        JPanel heading = new JPanel(new BorderLayout(0, 12));
        heading.setOpaque(false);
        JLabel title = new JLabel("Tin nhắn");
        title.setFont(MainTheme.font(Font.BOLD, 23));
        title.setForeground(MainTheme.NAVY);
        callHistoryButton.setFont(MainTheme.font(Font.PLAIN, 12));
        callHistoryButton.setToolTipText("Xem các cuộc gọi thoại/video gần đây");
        callHistoryButton.setFocusable(false);
        callHistoryButton.setVisible(false);
        createGroupButton.setFont(MainTheme.font(Font.PLAIN, 12));
        createGroupButton.setIcon(MainTheme.svgIcon(MainTheme.IconType.GROUP, 14, MainTheme.NAVY));
        createGroupButton.setFocusable(false);
        createGroupButton.setVisible(false);
        createGroupButton.getAccessibleContext().setAccessibleName("Tạo nhóm chat");
        createGroupButton.addActionListener(event -> {
            if (createGroupListener != null) createGroupListener.run();
        });
        JPanel titleActions = new JPanel(new GridLayout(1, 2, 8, 0));
        titleActions.setOpaque(false);
        titleActions.add(createGroupButton);
        titleActions.add(callHistoryButton);
        JPanel titleRow = new JPanel(new BorderLayout(0, 10));
        titleRow.setOpaque(false);
        titleRow.add(title, BorderLayout.NORTH);
        titleRow.add(titleActions, BorderLayout.CENTER);
        heading.add(titleRow, BorderLayout.NORTH);
        heading.add(searchField, BorderLayout.CENTER);
        column.add(heading, BorderLayout.NORTH);
        JScrollPane scroll = MainTheme.scrollPane(conversationList);
        scroll.getViewport().setBackground(Color.WHITE);
        column.add(scroll, BorderLayout.CENTER);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { renderConversations(); }
            public void removeUpdate(DocumentEvent event) { renderConversations(); }
            public void changedUpdate(DocumentEvent event) { renderConversations(); }
        });
        return column;
    }

    private JComponent createChatColumn() {
        MainTheme.RoundedPanel column = new MainTheme.RoundedPanel(18);
        column.setLayout(new BorderLayout());
        column.setBorder(new EmptyBorder(0, 0, 0, 0));
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(new EmptyBorder(0, 14, 0, 0));
        emptyState.setFont(MainTheme.font(Font.PLAIN, 16));
        emptyState.setForeground(MainTheme.MUTED);
        chatDeck.setOpaque(false);
        chatDeck.add(emptyState, "empty");

        chatContent.setOpaque(false);
        chatContent.add(createChatHeader(), BorderLayout.NORTH);
        messageList.setBorder(new EmptyBorder(14, 10, 14, 10));
        messageScroll.getViewport().setBackground(Color.WHITE);
        chatContent.add(messageScroll, BorderLayout.CENTER);
        chatContent.add(createComposer(), BorderLayout.SOUTH);

        loadOlderButton.setFont(MainTheme.font(Font.PLAIN, 12));
        loadOlderButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        loadOlderButton.addActionListener(event -> {
            if (!loadingOlder && loadOlderListener != null) {
                setLoadingOlder(true);
                loadOlderListener.run();
            }
        });

        chatDeck.add(chatContent, "chat");
        chatLayout.show(chatDeck, "empty");
        wrapper.add(chatDeck, BorderLayout.CENTER);
        column.add(wrapper, BorderLayout.CENTER);
        return column;
    }

    private JComponent createChatHeader() {
        JPanel header = new JPanel(new BorderLayout(10, 0));
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, MainTheme.BORDER),
                new EmptyBorder(12, 18, 12, 18)));
        avatarHost.setOpaque(false);
        avatarHost.setPreferredSize(new Dimension(54, 54));
        header.add(avatarHost, BorderLayout.WEST);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        chatName.setFont(MainTheme.font(Font.BOLD, 16));
        chatName.setForeground(MainTheme.NAVY);
        chatStatus.setFont(MainTheme.font(Font.PLAIN, 12));
        chatStatus.setForeground(MainTheme.MUTED);
        text.add(Box.createVerticalStrut(5));
        text.add(chatName);
        text.add(Box.createVerticalStrut(3));
        text.add(chatStatus);
        header.add(text, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT,5,0));
        actions.setOpaque(false);

        audioButton = createIconButton(MainTheme.IconType.PHONE, "Gọi thoại");
        videoButton = createIconButton(MainTheme.IconType.VIDEO, "Gọi video");
        groupInfoButton = createIconButton(MainTheme.IconType.GROUP, "Thành viên & cài đặt nhóm");
        groupInfoButton.getAccessibleContext().setAccessibleName("Thông tin nhóm");
        groupInfoButton.setVisible(false);
        groupInfoButton.addActionListener(event -> {
            if (groupInfoListener != null) groupInfoListener.run();
        });
        joinCallButton.setFont(MainTheme.font(Font.BOLD, 12));
        joinCallButton.setForeground(Color.WHITE);
        joinCallButton.setBackground(MainTheme.SUCCESS);
        joinCallButton.setFocusPainted(false);
        joinCallButton.setVisible(false);
        joinCallButton.addActionListener(event -> {
            ConversationDTO selected = getSelectedConversation();
            if (selected != null && selected.isGroup() && joinGroupCallListener != null) {
                joinGroupCallListener.accept(selected);
            }
        });
        actions.add(joinCallButton);
        actions.add(audioButton);
        actions.add(videoButton);
        actions.add(groupInfoButton);

        header.add(actions, BorderLayout.EAST);
        return header;
    }

    private JComponent createComposer() {
        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setBackground(Color.WHITE);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, MainTheme.BORDER),
                new EmptyBorder(8, 14, 8, 14)));
        composer.setLineWrap(true);
        composer.setWrapStyleWord(true);
        // Match message rendering and allow fallback to the system's emoji fonts.
        composer.setFont(new Font(Font.DIALOG, Font.PLAIN, 14));
        composer.setBorder(new EmptyBorder(6, 10, 6, 10));
        composer.setToolTipText("Nhập tin nhắn (Enter để gửi, Shift+Enter để xuống dòng)");
        JScrollPane composerScroll = new JScrollPane(composer);
        composerScroll.setPreferredSize(new Dimension(100, 46));
        composerScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        composerScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        composerScroll.getViewport().setBackground(Color.WHITE);
        composerScroll.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                new EmptyBorder(1, 1, 1, 1)));
        JPanel editor = new JPanel(new BorderLayout(0, 5));
        editor.setOpaque(false);
        editor.add(composerScroll, BorderLayout.CENTER);

        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        tools.setOpaque(false);

        emojiButton = createIconButton(MainTheme.IconType.SMILE, "Chèn biểu tượng cảm xúc");
        JPopupMenu emojiMenu = new JPopupMenu();
        JPanel emojiGrid = new JPanel(new GridLayout(3, 6, 2, 2));
        for (String emoji : new String[]{"😀", "😂", "😊", "😍", "😢", "😮", "😡", "👍",
                "👎", "👏", "🙏", "🎉", "❤", "🔥", "✅", "❓", "📚", "💡"}) {
            JButton item = new JButton(emoji);
            item.setFont(new Font(Font.DIALOG, Font.PLAIN, 18));
            item.setFocusable(false);
            item.addActionListener(event -> {
                composer.replaceSelection(emoji);
                emojiMenu.setVisible(false);
                composer.requestFocusInWindow();
            });
            emojiGrid.add(item);
        }
        emojiMenu.add(emojiGrid);
        emojiButton.addActionListener(event -> emojiMenu.show(emojiButton, 0, -emojiMenu.getPreferredSize().height));
        tools.add(emojiButton);

        editor.add(tools, BorderLayout.SOUTH);
        footer.add(editor, BorderLayout.CENTER);
        sendButton.setPreferredSize(new Dimension(46, 46));
        sendButton.addActionListener(event -> submit());
        footer.add(sendButton, BorderLayout.EAST);
        return footer;
    }

    private JButton createSendButton() {
        JButton button = new JButton(
                MainTheme.svgIcon(MainTheme.IconType.SEND, 20, Color.WHITE)
        ) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON
                );
                Color fill;
                if (!isEnabled()) {
                    fill = new Color(163, 201, 194);
                } else if (getModel().isRollover()) {
                    fill = MainTheme.TEAL_DARK;
                } else {
                    fill = MainTheme.TEAL;
                }
                g.setColor(fill);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        button.setToolTipText("Gửi tin nhắn");
        button.setBorder(new EmptyBorder(10, 10, 10, 10));
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setFocusPainted(false);
        button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        button.getAccessibleContext().setAccessibleName("Gửi tin nhắn");
        return button;
    }

    private void bindComposerKeys() {
        composer.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "send-message");
        composer.getActionMap().put("send-message", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { submit(); }
        });
        composer.getInputMap().put(
                KeyStroke.getKeyStroke("shift ENTER"), DefaultEditorKit.insertBreakAction);
    }

    private void submit() {
        String text = composer.getText().trim();
        if (!text.isEmpty() && selectedKey != null && sendListener != null) {
            sendListener.accept(text);
        }
    }

    private void renderConversations() {
        String query = searchField.getText() == null
                ? "" : searchField.getText().trim().toLowerCase();
        conversationList.removeAll();
        List<ConversationDTO> values = new ArrayList<>(conversations.values());
        values.sort(conversationComparator());
        for (ConversationDTO conversation : values) {
            String haystack = (displayName(conversation) + " "
                    + safe(conversation.getOtherUsername())).toLowerCase();
            if (!query.isEmpty() && !haystack.contains(query)) continue;
            ConversationListItem item = new ConversationListItem(
                    conversation, () -> selectConversation(conversation));
            item.setSelected(conversation.conversationKey().equals(selectedKey));
            conversationList.add(item);
        }
        if (conversationList.getComponentCount() == 0) {
            conversationList.add(statusLabel(
                    query.isEmpty() ? "Chưa có cuộc trò chuyện" : "Không tìm thấy kết quả"));
        }
        refresh(conversationList);
    }

    private void selectConversation(ConversationDTO conversation) {
        if (selectionListener != null) selectionListener.accept(conversation);
    }

    private void renderMessages(boolean scrollBottom, int oldValue) {
        messageList.removeAll();
        if (hasOlderMessages) {
            loadOlderButton.setEnabled(!loadingOlder);
            loadOlderButton.setText(loadingOlder ? "Đang tải..." : "Tải tin nhắn cũ hơn");
            JPanel olderRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 4));
            olderRow.setOpaque(false);
            olderRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
            olderRow.add(loadOlderButton);
            messageList.add(olderRow);
        }
        List<MessageDTO> values = new ArrayList<>(messages.values());
        values.sort(messageComparator());
        LocalDate previous = null;
        for (MessageDTO message : values) {
            LocalDate date = Instant.ofEpochMilli(message.getSentAt())
                    .atZone(ZoneId.systemDefault()).toLocalDate();
            if (!date.equals(previous)) {
                JLabel separator = new JLabel(formatDate(date), SwingConstants.CENTER);
                separator.setFont(MainTheme.font(Font.PLAIN, 11));
                separator.setForeground(MainTheme.MUTED);
                separator.setBorder(new EmptyBorder(9, 0, 9, 0));
                separator.setAlignmentX(Component.CENTER_ALIGNMENT);
                separator.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
                messageList.add(separator);
                previous = date;
            }
            if (message.isSystemMessage()) {
                messageList.add(systemMessageLabel(message));
                continue;
            }
            boolean mine = message.getSenderId() == currentUserId;
            MessageBubble bubble = message.isGroupMessage()
                    ? MessageBubble.forGroup(message, mine, mine ? readersTooltip(message) : null)
                    : new MessageBubble(message, mine);
            if (mine && message.getStatus() == MessageStatus.FAILED && retryListener != null) {
                bubble.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                bubble.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override
                    public void mouseClicked(java.awt.event.MouseEvent event) {
                        retryListener.accept(message);
                    }
                });
            }
            messageList.add(bubble);
        }
        if (values.isEmpty()) messageList.add(statusLabel("Chưa có tin nhắn. Hãy bắt đầu trò chuyện!"));
        refresh(messageList);
        SwingUtilities.invokeLater(() -> {
            if (scrollBottom) {
                messageScroll.getVerticalScrollBar().setValue(
                        messageScroll.getVerticalScrollBar().getMaximum());
            } else if (oldValue >= 0) {
                messageScroll.getVerticalScrollBar().setValue(oldValue);
            }
        });
    }

    private JComponent systemMessageLabel(MessageDTO message) {
        JLabel label = new JLabel("<html><div style='text-align:center'>"
                + escapeHtml(message.getContent()) + "</div></html>", SwingConstants.CENTER);
        label.setFont(MainTheme.font(Font.ITALIC, 12));
        label.setForeground(MainTheme.MUTED);
        label.setBorder(new EmptyBorder(4, 30, 4, 30));
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        label.setMaximumSize(new Dimension(Integer.MAX_VALUE, label.getPreferredSize().height + 10));
        return label;
    }

    private void updateHeader(ConversationDTO conversation) {
        chatName.setText(displayName(conversation));
        avatarHost.removeAll();
        AvatarView avatar = new AvatarView(displayName(conversation), 46);
        if (conversation.isGroup()) {
            int count = groupMembersFor == conversation.getGroupId() && !groupMembers.isEmpty()
                    ? groupMembers.size() : conversation.getMemberCount();
            long online = groupMembers.values().stream()
                    .filter(member -> member.getUserId() != currentUserId && member.isOnline()).count();
            String role = GroupMemberDTO.OWNER.equals(conversation.getMyRole()) ? " · Bạn là chủ nhóm"
                    : GroupMemberDTO.ADMIN.equals(conversation.getMyRole()) ? " · Bạn là quản trị viên" : "";
            chatStatus.setText(count + " thành viên" + (online > 0 ? " · " + online + " đang trực tuyến" : "") + role);
            chatStatus.setForeground(MainTheme.MUTED);
            avatar.setOnline(false);
            audioButton.setVisible(groupCallsAvailable);
            videoButton.setVisible(groupCallsAvailable);
            audioButton.setToolTipText("Gọi thoại nhóm (tối đa " + groupCallLimit + " người cùng lúc)");
            videoButton.setToolTipText("Gọi video nhóm (tối đa " + groupCallLimit + " người cùng lúc)");
            boolean ongoing = groupCallsAvailable && conversation.getActiveCallId() != null;
            joinCallButton.setVisible(ongoing);
            if (ongoing) {
                joinCallButton.setText("Tham gia " + ("VIDEO".equalsIgnoreCase(conversation.getActiveCallType())
                        ? "gọi video" : "gọi thoại") + " (" + conversation.getActiveCallParticipants()
                        + "/" + groupCallLimit + ")");
            }
            groupInfoButton.setVisible(true);
        } else {
            chatStatus.setText(conversation.isOnline() ? "Đang trực tuyến" : "Ngoại tuyến");
            chatStatus.setForeground(conversation.isOnline() ? MainTheme.SUCCESS : MainTheme.MUTED);
            avatar.setOnline(conversation.isOnline());
            String url = conversation.getOtherUserAvatarUrl();
            if (url == null || url.isBlank()) avatar.setAvatarResource("/images/default-avatar.png");
            else if (url.startsWith("/")) avatar.setAvatarResource(url);
            else avatar.setAvatarUrl(url);
            audioButton.setVisible(true);
            videoButton.setVisible(true);
            audioButton.setToolTipText("Gọi thoại");
            videoButton.setToolTipText("Gọi video");
            joinCallButton.setVisible(false);
            groupInfoButton.setVisible(false);
        }
        avatarHost.add(avatar, BorderLayout.CENTER);
        refresh(avatarHost);
    }


    
    private JButton createIconButton(MainTheme.IconType icon, String tooltip) {
        JButton button = createButton("", tooltip);
        button.setIcon(MainTheme.svgIcon(icon, 20, MainTheme.NAVY));
        return button;
    }

    public JButton createButton(String icon,String tooltip) {
        JButton button = new JButton(icon);
        button.setFont(MainTheme.font(Font.PLAIN,20));
        button.setForeground(MainTheme.NAVY);
        button.setPreferredSize(new Dimension(40,40));

        button.setBorder(BorderFactory.createEmptyBorder(5,5,5,5));
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setToolTipText(tooltip);
        return button;
    }
    private boolean isNearBottom() {
        var bar = messageScroll.getVerticalScrollBar();
        return bar.getMaximum() - (bar.getValue() + bar.getVisibleAmount()) <= 90;
    }

    private Comparator<ConversationDTO> conversationComparator() {
        return Comparator.comparingLong((ConversationDTO item) -> item.getLastMessage() == null
                ? item.getCreatedAt() : item.getLastMessage().getSentAt()).reversed();
    }

    private Comparator<MessageDTO> messageComparator() {

        return Comparator.comparingLong(MessageDTO::getSentAt)
                .thenComparingLong(MessageDTO::getId);
    }

    private boolean belongsToSelectedConversation(MessageDTO message) {
        if (selectedKey == null || message == null) return false;
        if (message.isGroupMessage()) return selectedKey.equals(ConversationDTO.groupKey(message.getGroupId()));
        long otherId = message.getSenderId() == currentUserId
                ? message.getReceiverId() : message.getSenderId();
        return selectedKey.equals(ConversationDTO.directKey(otherId));
    }

    private boolean hasMessageIdentity(MessageDTO message) {
        return message != null && (message.getId() > 0
                || (message.getClientMessageId() != null
                && !message.getClientMessageId().isBlank()));
    }

    private String messageKey(MessageDTO message) {
        if (message.getClientMessageId() != null
                && !message.getClientMessageId().isBlank()) {
            return "client:" + message.getClientMessageId();
        }
        return "server:" + message.getId();
    }

    private void notifyUnreadChanged() {
        if (unreadCountListener != null) {
            int count = conversations.values().stream()
                    .mapToInt(item -> Math.max(0, item.getUnreadCount())).sum();
            unreadCountListener.accept(count);
        }
    }

    private String formatDate(LocalDate date) {
        if (date.equals(LocalDate.now())) return "Hôm nay";
        if (date.equals(LocalDate.now().minusDays(1))) return "Hôm qua";
        return DATE.format(date);
    }

    private String displayName(ConversationDTO conversation) {
        if (conversation.isGroup()) {
            String name = conversation.getGroupName();
            return name == null || name.isBlank() ? "Nhóm" : name;
        }
        String name = conversation.getOtherUserName();
        if (name == null || name.isBlank()) name = conversation.getOtherUsername();
        return name == null || name.isBlank() ? "Người dùng" : name;
    }

    private static JPanel verticalPanel() {
        JPanel panel = new JPanel();
        panel.setBackground(Color.WHITE);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    private JLabel statusLabel(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(MainTheme.font(Font.PLAIN, 13));
        label.setForeground(MainTheme.MUTED);
        label.setBorder(new EmptyBorder(24, 8, 24, 8));
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        label.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        return label;
    }

    private void refresh(JComponent component) {
        component.revalidate();
        component.repaint();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public void setAudioCallListener(Runnable listener) {
        audioButton.addActionListener(e->listener.run());

    }

    public void setVideoCallListener(Runnable listener) {
        videoButton.addActionListener(e->listener.run());
    }
    public void setCallHistoryListener(Runnable listener) {
        callHistoryButton.addActionListener(e -> listener.run());
        callHistoryButton.setVisible(true);
    }

    
    public void setRetryListener(Consumer<MessageDTO> listener) {
        this.retryListener = listener;
    }

    public void setCallButtonsEnabled(boolean enabled) {
        audioButton.setEnabled(enabled);
        videoButton.setEnabled(enabled);
    }
}
