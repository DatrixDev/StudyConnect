package com.studyconnect.client.controller;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.MessageService;
import com.studyconnect.client.service.UserService;
import com.studyconnect.client.view.main.MainFrame;
import com.studyconnect.client.view.message.CreateGroupDialog;
import com.studyconnect.client.view.message.GroupInfoDialog;
import com.studyconnect.client.view.message.MessagesPanel;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.CreateGroupDTO;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupDetailDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageDeliveryMode;
import com.studyconnect.common.dto.MessageReadEventDTO;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.common.dto.OnlineUsersEventDTO;
import com.studyconnect.common.dto.SendGroupMessageDTO;
import com.studyconnect.common.dto.SendMessageDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;


public class MessageController implements AutoCloseable {
    private static final int HISTORY_PAGE_SIZE = 50;
    private static final String GROUPS_UNSUPPORTED =
            "Server đang chạy chưa hỗ trợ chat nhóm. Cần cập nhật Server và Client lên cùng phiên bản.";

    private final MainFrame parent;
    private final MessagesPanel view;
    private final MessageService messageService;
    private final UserService userService;
    private final TCPClient tcpClient;
    private final long currentUserId;
    private final Consumer<ServerEvent<String>> receivedListener = this::onMessageReceived;
    private final Consumer<ServerEvent<String>> readListener = this::onMessageRead;
    private final Consumer<ServerEvent<String>> statusListener = this::onMessageStatusUpdated;
    private final Consumer<ServerEvent<String>> onlineListener = this::onOnlineUsersChanged;
    private final Consumer<ServerEvent<String>> groupMessageListener = this::onGroupMessageReceived;
    private final Consumer<ServerEvent<String>> groupReceiptListener = this::onGroupReceipt;
    private final Consumer<ServerEvent<String>> groupUpdatedListener = this::onGroupUpdated;
    private final Consumer<ServerEvent<String>> groupRemovedListener = this::onGroupRemoved;
    private volatile boolean closed;

    private final Map<String, SendMessageDTO> failedCommands = new HashMap<>();
    private final Map<String, SendGroupMessageDTO> failedGroupCommands = new HashMap<>();
    private GroupInfoDialog groupInfoDialog;

    private CallController callController;
    private GroupCallController groupCallController;

    public MessageController(
            MainFrame parent,
            MessagesPanel view,
            MessageService messageService,
            TCPClient tcpClient,
            long currentUserId
    ) {
        if (parent == null || view == null || messageService == null || tcpClient == null) {
            throw new IllegalArgumentException("Thành phần chat không được null");
        }
        if (currentUserId <= 0) throw new IllegalArgumentException("User ID không hợp lệ");
        this.parent = parent;
        this.view = view;
        this.messageService = messageService;
        this.userService = new UserService(tcpClient);
        this.tcpClient = tcpClient;
        this.currentUserId = currentUserId;

        view.setConversationSelectionListener(this::openConversation);
        view.setSendListener(this::sendMessage);
        view.setRetryListener(this::retryMessage);
        view.setLoadOlderListener(this::loadOlderMessages);
        view.setCreateGroupListener(this::openCreateGroupDialog);
        view.setGroupInfoListener(this::openGroupInfo);
        tcpClient.addServerEventListener(ServerEventType.MESSAGE_RECEIVED, receivedListener);
        tcpClient.addServerEventListener(ServerEventType.MESSAGE_READ, readListener);
        tcpClient.addServerEventListener(ServerEventType.MESSAGE_STATUS_UPDATED, statusListener);
        tcpClient.addServerEventListener(ServerEventType.ONLINE_USERS_UPDATED, onlineListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_MESSAGE_RECEIVED, groupMessageListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_RECEIPT_UPDATED, groupReceiptListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_UPDATED, groupUpdatedListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_REMOVED, groupRemovedListener);
        parent.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) { close(); }
            @Override public void windowClosing(WindowEvent event) { close(); }
        });
    }

    public void setCallController(CallController callController) {
        this.callController  = callController;

        view.setAudioCallListener(() -> {
            if (startGroupCallIfGroup("AUDIO")) return;
            long receiverId = view.getSelectedUserId();

            if(receiverId > 0) {
                callController.startAudioCall(receiverId);
            }
        });

        view.setVideoCallListener(() -> {
            if (startGroupCallIfGroup("VIDEO")) return;
            long receiverId = view.getSelectedUserId();
            if(receiverId> 0) {
                callController.startVideoCall(receiverId);            }
        });
    }


    public void setGroupCallController(GroupCallController controller) {
        this.groupCallController = controller;
        controller.setCallStateListener(view::updateGroupCall);
        view.setJoinGroupCallListener(conversation -> {
            if (conversation.getActiveCallId() != null) {
                controller.joinCall(conversation.getActiveCallId(), isGroupManager(conversation));
            }
        });
        view.setGroupCallsAvailable(controller.isAvailable(), controller.maxParticipants());
    }

    private boolean startGroupCallIfGroup(String type) {
        ConversationDTO selected = view.getSelectedConversation();
        if (selected == null || !selected.isGroup()) return false;
        if (groupCallController != null) {
            groupCallController.startCall(selected.getGroupId(), type, isGroupManager(selected));
        }
        return true;
    }

    private static boolean isGroupManager(ConversationDTO conversation) {
        return GroupMemberDTO.OWNER.equals(conversation.getMyRole()) || GroupMemberDTO.ADMIN.equals(conversation.getMyRole());
    }



    public void loadConversations() {
        if (closed) return;
        view.setConversationLoading(true);
        view.setGroupsAvailable(messageService.supportsGroups(), GROUPS_UNSUPPORTED);
        if (groupCallController != null) {
            view.setGroupCallsAvailable(groupCallController.isAvailable(), groupCallController.maxParticipants());
        }
        background(messageService::getConversations, response -> {
            if (response == null || !response.isSuccess()) {
                view.showError(message(response));
                return;
            }
            view.setConversations(response.getData());
        }, error -> view.showError("Không thể tải hội thoại: " + error));
        loadGroupConversations(false);
    }

    private void loadConversationsSilently() {
        background(messageService::getConversations, response -> {
            if (response != null && response.isSuccess()) view.setConversations(response.getData());
        }, error -> { });
    }

    private void loadGroupConversations(boolean silent) {
        if (closed || !messageService.supportsGroups()) return;
        background(messageService::getGroupConversations, response -> {
            if (response == null || !response.isSuccess()) {
                if (!silent) view.showError("Không thể tải danh sách nhóm: " + message(response));
                return;
            }
            view.setGroupConversations(response.getData());
        }, error -> {
            if (!silent) view.showError("Không thể tải danh sách nhóm: " + error);
        });
    }

    public void openConversation(ConversationDTO conversation) {
        if (closed || conversation == null) return;
        if (conversation.isGroup()) {
            openGroupConversation(conversation);
            return;
        }
        if (conversation.getOtherUserId() <= 0) return;
        long peerId = conversation.getOtherUserId();
        view.openConversation(conversation);
        background(() -> messageService.getMessages(peerId, null, HISTORY_PAGE_SIZE), response -> {
            if (view.getSelectedUserId() != peerId) return;
            if (response == null || !response.isSuccess()) {
                view.showError(message(response));
                return;
            }
            view.setMessages(response.getData(), response.getData().size() >= HISTORY_PAGE_SIZE);
            addFailedDirect(peerId);
            markRead(peerId);
        }, error -> view.showError("Không thể tải tin nhắn: " + error));
    }


    public void openGroupById(long groupId) {
        if (closed || groupId <= 0) return;
        ConversationDTO known = view.getConversation(ConversationDTO.groupKey(groupId));
        if (known != null) {
            openConversation(known);
            return;
        }
        background(messageService::getGroupConversations, response -> {
            if (response == null || !response.isSuccess()) {
                view.showError("Không thể mở hội thoại nhóm: " + message(response));
                return;
            }
            view.setGroupConversations(response.getData());
            for (ConversationDTO conversation : response.getData()) {
                if (conversation.getGroupId() == groupId) {
                    openConversation(conversation);
                    return;
                }
            }
            view.showError("Bạn không còn trong hội thoại nhóm này.");
        }, error -> view.showError("Không thể mở hội thoại nhóm: " + error));
    }

    private void openGroupConversation(ConversationDTO conversation) {
        long groupId = conversation.getGroupId();
        if (groupId <= 0) return;
        view.openConversation(conversation);
        loadGroupDetail(groupId);
        background(() -> messageService.getGroupMessages(groupId, null, null, HISTORY_PAGE_SIZE), response -> {
            if (view.getSelectedGroupId() != groupId) return;
            if (!handleGroupAccess(groupId, response)) return;
            if (response == null || !response.isSuccess()) {
                view.showError(message(response));
                return;
            }
            view.setMessages(response.getData(), response.getData().size() >= HISTORY_PAGE_SIZE);
            addFailedGroup(groupId);
            markGroupRead(groupId, view.getNewestMessageId());
        }, error -> view.showError("Không thể tải tin nhắn nhóm: " + error));
    }

    private void loadGroupDetail(long groupId) {
        background(() -> messageService.getGroupDetail(groupId), response -> {
            if (!handleGroupAccess(groupId, response)) return;
            if (response == null || !response.isSuccess() || response.getData() == null) return;
            GroupDetailDTO detail = response.getData();
            if (detail.getConversation() != null) {
                ConversationDTO known = view.getConversation(ConversationDTO.groupKey(groupId));
                ConversationDTO fresh = detail.getConversation();
                if (known != null) {
                    known.setGroupName(fresh.getGroupName());
                    known.setMyRole(fresh.getMyRole());
                    known.setOwnerId(fresh.getOwnerId());
                    known.setMemberCount(fresh.getMemberCount());
                }
            }
            view.setGroupMembers(groupId, detail.getMembers());
            if (groupInfoDialog != null && groupInfoDialog.isDisplayable()
                    && groupInfoDialog.getGroupId() == groupId) {
                groupInfoDialog.setDetail(detail);
            }
        }, error -> System.err.println("Không thể tải thông tin nhóm: " + error));
    }


    private void loadOlderMessages() {
        if (closed) return;
        long before = view.getOldestMessageId();
        if (before <= 0) {
            view.prependMessages(List.of(), false);
            return;
        }
        long groupId = view.getSelectedGroupId();
        long peerId = view.getSelectedUserId();
        String key = view.getSelectedKey();
        if (groupId > 0) {
            background(() -> messageService.getGroupMessages(groupId, before, null, HISTORY_PAGE_SIZE), response -> {
                if (key == null || !key.equals(view.getSelectedKey())) return;
                if (!handleGroupAccess(groupId, response)) return;
                if (response == null || !response.isSuccess()) {
                    view.setLoadingOlder(false);
                    view.showError(message(response));
                    return;
                }
                view.prependMessages(response.getData(), response.getData().size() >= HISTORY_PAGE_SIZE);
            }, error -> {
                view.setLoadingOlder(false);
                view.showError("Không thể tải tin nhắn cũ: " + error);
            });
        } else if (peerId > 0) {
            background(() -> messageService.getMessages(peerId, before, HISTORY_PAGE_SIZE), response -> {
                if (key == null || !key.equals(view.getSelectedKey())) return;
                if (response == null || !response.isSuccess()) {
                    view.setLoadingOlder(false);
                    view.showError(message(response));
                    return;
                }
                view.prependMessages(response.getData(), response.getData().size() >= HISTORY_PAGE_SIZE);
            }, error -> {
                view.setLoadingOlder(false);
                view.showError("Không thể tải tin nhắn cũ: " + error);
            });
        }
    }



    public void sendMessage(String content) {
        if (closed) return;
        String normalized = content == null ? "" : content.trim();
        if (normalized.isEmpty()) return;
        long groupId = view.getSelectedGroupId();
        if (groupId > 0) {
            SendGroupMessageDTO command = messageService.createOutgoingGroupMessage(groupId, normalized);
            MessageDTO pending = fromGroupPayload(command, MessageStatus.SENDING);
            view.addMessage(pending, true);
            view.updateConversationForMessage(pending, false);
            deliverGroup(command, pending, normalized);
            return;
        }
        long receiverId = view.getSelectedUserId();
        if (receiverId <= 0) return;

        SendMessageDTO command = messageService.createOutgoingMessage(receiverId, normalized);
        MessageDTO pending = fromOutgoingPayload(command, MessageStatus.SENDING);
        view.addMessage(pending, true);
        view.updateConversationForMessage(pending, false);
        deliver(command, pending, normalized);
    }

    
    private void retryMessage(MessageDTO failed) {
        if (closed || failed == null) return;
        if (failed.isGroupMessage()) {
            SendGroupMessageDTO command = failedGroupCommands.remove(failed.getClientMessageId());
            if (command == null) return;
            MessageDTO pending = fromGroupPayload(command, MessageStatus.SENDING);
            view.updateMessageStatus(pending);
            deliverGroup(command, pending, null);
            return;
        }
        SendMessageDTO command = failedCommands.remove(failed.getClientMessageId());
        if (command == null) return;
        MessageDTO pending = fromOutgoingPayload(command, MessageStatus.SENDING);
        view.updateMessageStatus(pending);
        deliver(command, pending, null);
    }

    private void deliver(SendMessageDTO command, MessageDTO pending, String composerText) {
        view.setSending(true);
        background(() -> messageService.sendMessage(command), response -> {
            view.setSending(false);
            if (response == null || !response.isSuccess() || response.getData() == null) {
                markFailed(command, pending);
                view.showError(message(response));
                return;
            }
            view.updateMessageStatus(response.getData());
            if (composerText != null) view.clearComposerIfUnchanged(composerText);
        }, error -> {
            view.setSending(false);
            markFailed(command, pending);
            view.showError("Không thể gửi tin nhắn: " + error);
        });
    }

    private void deliverGroup(SendGroupMessageDTO command, MessageDTO pending, String composerText) {
        view.setSending(true);
        background(() -> messageService.sendGroupMessage(command), response -> {
            view.setSending(false);
            if (response == null || !response.isSuccess() || response.getData() == null) {
                if (!handleGroupAccess(command.getGroupId(), response)) return;
                markGroupFailed(command, pending);
                view.showError(message(response));
                return;
            }
            view.updateMessageStatus(response.getData());
            if (composerText != null) view.clearComposerIfUnchanged(composerText);
        }, error -> {
            view.setSending(false);
            markGroupFailed(command, pending);
            view.showError("Không thể gửi tin nhắn nhóm: " + error);
        });
    }

    private void markFailed(SendMessageDTO command, MessageDTO pending) {
        failedCommands.put(command.getClientMessageId(), command);
        pending.setStatus(MessageStatus.FAILED);
        view.updateMessageStatus(pending);
    }

    private void markGroupFailed(SendGroupMessageDTO command, MessageDTO pending) {
        failedGroupCommands.put(command.getClientMessageId(), command);
        pending.setStatus(MessageStatus.FAILED);
        view.updateMessageStatus(pending);
    }

    private void addFailedDirect(long peerId) {
        for (SendMessageDTO command : failedCommands.values()) {
            if (command.getReceiverId() == peerId) {
                view.addMessage(fromOutgoingPayload(command, MessageStatus.FAILED), false);
            }
        }
    }

    private void addFailedGroup(long groupId) {
        for (SendGroupMessageDTO command : failedGroupCommands.values()) {
            if (command.getGroupId() == groupId) {
                view.addMessage(fromGroupPayload(command, MessageStatus.FAILED), false);
            }
        }
    }


    public void resyncAfterReconnect() {
        if (closed) return;
        loadConversations();
        ConversationDTO selected = view.getSelectedConversation();
        if (selected == null) return;
        if (selected.isGroup()) {
            long groupId = selected.getGroupId();
            if (!messageService.supportsGroups()) return;
            loadGroupDetail(groupId);
            background(() -> messageService.getGroupMessages(groupId, null, null, HISTORY_PAGE_SIZE), response -> {
                if (view.getSelectedGroupId() != groupId) return;
                if (!handleGroupAccess(groupId, response)) return;
                if (response == null || !response.isSuccess()) return;
                view.setMessages(response.getData(), response.getData().size() >= HISTORY_PAGE_SIZE);
                addFailedGroup(groupId);
                markGroupRead(groupId, view.getNewestMessageId());
            }, error -> view.showError("Không thể đồng bộ tin nhắn nhóm: " + error));
            return;
        }
        long peerId = selected.getOtherUserId();
        if (peerId <= 0) return;
        background(() -> messageService.getMessages(peerId, null, HISTORY_PAGE_SIZE), response -> {
            if (view.getSelectedUserId() != peerId) return;
            if (response == null || !response.isSuccess()) return;
            view.setMessages(response.getData(), response.getData().size() >= HISTORY_PAGE_SIZE);
            addFailedDirect(peerId);
            markRead(peerId);
        }, error -> view.showError("Không thể đồng bộ tin nhắn: " + error));
    }

    private void markRead(long peerId) {
        if (closed || peerId <= 0) return;
        background(() -> messageService.markMessagesRead(peerId), response -> {
            if (response != null && response.isSuccess()) loadConversationsSilently();
        }, error -> System.err.println("Không thể đánh dấu đã đọc: " + error));
    }

    private void markGroupRead(long groupId, long upToMessageId) {
        if (closed || groupId <= 0 || upToMessageId <= 0) return;
        background(() -> messageService.markGroupRead(groupId, upToMessageId), response -> {
            handleGroupAccess(groupId, response);
        }, error -> System.err.println("Không thể đánh dấu đã đọc tin nhóm: " + error));
    }



    private void onMessageReceived(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            MessageDTO message = JsonUtils.fromJson(event.getData(), MessageDTO.class);
            if (message == null || message.getReceiverId() != currentUserId) return;
            SwingUtilities.invokeLater(() -> displayIncoming(message, true));
        } catch (RuntimeException exception) {
            System.err.println("Event MESSAGE_RECEIVED không hợp lệ: " + exception.getMessage());
        }
    }

    private void displayIncoming(MessageDTO message, boolean canonical) {
        if (closed) return;
        boolean active = view.getSelectedUserId() == message.getSenderId();
        view.updateConversationForMessage(message, !active && canonical);
        if (active) {
            view.addMessage(message, false);
            if (canonical) markRead(message.getSenderId());
        }
    }

    private void onMessageStatusUpdated(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            MessageDTO message = JsonUtils.fromJson(event.getData(), MessageDTO.class);
            if (message == null || message.getSenderId() != currentUserId) return;
            SwingUtilities.invokeLater(() -> view.updateMessageStatus(message));
        } catch (RuntimeException exception) {
            System.err.println("Event MESSAGE_STATUS_UPDATED không hợp lệ: " + exception.getMessage());
        }
    }

    private void onMessageRead(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            MessageReadEventDTO receipt = JsonUtils.fromJson(
                    event.getData(), MessageReadEventDTO.class);
            if (receipt == null) return;
            SwingUtilities.invokeLater(() -> view.markMessagesRead(
                    receipt.getMessageIds(), receipt.getClientMessageIds(), receipt.getReadAt()));
        } catch (RuntimeException exception) {
            System.err.println("Event MESSAGE_READ không hợp lệ: " + exception.getMessage());
        }
    }

    private void onOnlineUsersChanged(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            OnlineUsersEventDTO online = JsonUtils.fromJson(
                    event.getData(), OnlineUsersEventDTO.class);
            List<UserDTO> users = online == null || online.getUsers() == null
                    ? List.of() : online.getUsers();
            SwingUtilities.invokeLater(() -> view.mergeOnlineUsers(users));
        } catch (RuntimeException exception) {
            System.err.println("Event ONLINE_USERS_UPDATED không hợp lệ: " + exception.getMessage());
        }
    }



    private void onGroupMessageReceived(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            MessageDTO message = JsonUtils.fromJson(event.getData(), MessageDTO.class);
            if (message == null || message.getGroupId() <= 0) return;
            SwingUtilities.invokeLater(() -> displayGroupMessage(message));
        } catch (RuntimeException exception) {
            System.err.println("Event GROUP_MESSAGE_RECEIVED không hợp lệ: " + exception.getMessage());
        }
    }

    private void displayGroupMessage(MessageDTO message) {
        if (closed) return;
        long groupId = message.getGroupId();
        boolean active = view.getSelectedGroupId() == groupId;
        boolean fromOther = message.getSenderId() != currentUserId;
        if (!view.updateConversationForMessage(message, fromOther && !active)) {

            loadGroupConversations(true);
            return;
        }
        if (active) {
            view.addMessage(message, false);
            if (fromOther) markGroupRead(groupId, message.getId());
        }
    }

    private void onGroupReceipt(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            GroupReceiptDTO receipt = JsonUtils.fromJson(event.getData(), GroupReceiptDTO.class);
            if (receipt == null || receipt.getGroupId() <= 0) return;
            SwingUtilities.invokeLater(() -> {
                if (closed) return;
                if (view.getSelectedGroupId() == receipt.getGroupId()) {
                    view.applyGroupReceipt(receipt);
                } else if (receipt.getUserId() == currentUserId) {

                    loadGroupConversations(true);
                }
            });
        } catch (RuntimeException exception) {
            System.err.println("Event GROUP_RECEIPT_UPDATED không hợp lệ: " + exception.getMessage());
        }
    }

    private void onGroupUpdated(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            GroupChangeEventDTO change = JsonUtils.fromJson(event.getData(), GroupChangeEventDTO.class);
            if (change == null || change.getGroupId() <= 0) return;
            SwingUtilities.invokeLater(() -> applyGroupChange(change));
        } catch (RuntimeException exception) {
            System.err.println("Event GROUP_UPDATED không hợp lệ: " + exception.getMessage());
        }
    }

    private void applyGroupChange(GroupChangeEventDTO change) {
        if (closed) return;
        long groupId = change.getGroupId();
        ConversationDTO known = view.getConversation(ConversationDTO.groupKey(groupId));
        if (known != null) {
            if (change.getGroupName() != null) known.setGroupName(change.getGroupName());
            if (change.getOwnerId() > 0) {
                known.setOwnerId(change.getOwnerId());
                if (change.getOwnerId() == currentUserId) known.setMyRole(GroupMemberDTO.OWNER);
                else if (GroupMemberDTO.OWNER.equals(known.getMyRole())) known.setMyRole(GroupMemberDTO.MEMBER);
            }
            if (change.getMemberCount() > 0) known.setMemberCount(change.getMemberCount());
            MessageDTO system = change.getSystemMessage();
            if (system != null) {
                view.updateConversationForMessage(system, false);
                if (view.getSelectedGroupId() == groupId) view.addMessage(system, false);
            } else {
                view.upsertConversation(known);
            }
        }

        loadGroupConversations(true);
        if (view.getSelectedGroupId() == groupId
                || (groupInfoDialog != null && groupInfoDialog.isDisplayable() && groupInfoDialog.getGroupId() == groupId)) {
            loadGroupDetail(groupId);
        }
    }

    private void onGroupRemoved(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            GroupChangeEventDTO change = JsonUtils.fromJson(event.getData(), GroupChangeEventDTO.class);
            if (change == null || change.getGroupId() <= 0) return;
            SwingUtilities.invokeLater(() -> {
                String reason = GroupChangeEventDTO.MEMBER_REMOVED.equals(change.getChange())
                        ? (change.getActorName() == null ? "Quản trị nhóm" : change.getActorName())
                        + " đã xóa bạn khỏi nhóm “" + safe(change.getGroupName()) + "”."
                        : null;
                removeGroupLocally(change.getGroupId(), reason);
            });
        } catch (RuntimeException exception) {
            System.err.println("Event GROUP_REMOVED không hợp lệ: " + exception.getMessage());
        }
    }


    private boolean handleGroupAccess(long groupId, Response<?> response) {
        if (response == null || response.isSuccess()) return true;
        StatusCode status = response.getStatusCode();
        if (status == StatusCode.FORBIDDEN || status == StatusCode.NOT_FOUND) {
            removeGroupLocally(groupId, message(response));
            return false;
        }
        return true;
    }

    private void removeGroupLocally(long groupId, String reason) {
        if (closed) return;
        failedGroupCommands.values().removeIf(command -> command.getGroupId() == groupId);
        if (groupInfoDialog != null && groupInfoDialog.getGroupId() == groupId) {
            groupInfoDialog.dispose();
            groupInfoDialog = null;
        }
        boolean wasSelected = view.removeConversation(ConversationDTO.groupKey(groupId));
        if (reason != null && !reason.isBlank() && wasSelected) view.showInfo(reason);
    }



    private void openCreateGroupDialog() {
        if (closed) return;
        if (!messageService.supportsGroups()) {
            view.showError(GROUPS_UNSUPPORTED);
            return;
        }
        int maxNameLength = tcpClient.getServerInfo().getMaxGroupNameLength() > 0
                ? tcpClient.getServerInfo().getMaxGroupNameLength() : 100;
        CreateGroupDialog dialog = CreateGroupDialog.forCreate(parent, currentUserId,
                messageService.maxGroupMembers(), maxNameLength);

        String requestId = UUID.randomUUID().toString();
        dialog.setSearchListener(query -> searchUsers(query, dialog));
        dialog.setConfirmListener((name, ids) -> {
            dialog.setBusy(true);
            background(() -> messageService.createGroup(new CreateGroupDTO(requestId, name, ids)), response -> {
                if (response == null || !response.isSuccess() || response.getData() == null) {
                    dialog.setBusy(false);
                    dialog.showError(message(response));
                    return;
                }
                dialog.dispose();
                ConversationDTO conversation = response.getData();
                view.upsertConversation(conversation);
                openConversation(conversation);
            }, error -> {
                dialog.setBusy(false);
                dialog.showError("Không thể tạo nhóm: " + error);
            });
        });
        dialog.open();
    }

    private void searchUsers(String query, CreateGroupDialog dialog) {
        background(() -> userService.searchUsers(query), response -> {
            if (!dialog.isDisplayable()) return;
            if (response == null || !response.isSuccess()) {
                dialog.setSearchStatus("Không thể tìm kiếm: " + message(response));
                return;
            }
            dialog.setSearchResults(response.getData());
        }, error -> {
            if (dialog.isDisplayable()) dialog.setSearchStatus("Không thể tìm kiếm: " + error);
        });
    }

    private void openGroupInfo() {
        ConversationDTO selected = view.getSelectedConversation();
        if (closed || selected == null || !selected.isGroup()) return;
        long groupId = selected.getGroupId();
        if (groupInfoDialog != null && groupInfoDialog.isDisplayable()) groupInfoDialog.dispose();
        GroupInfoDialog dialog = new GroupInfoDialog(parent, currentUserId);
        groupInfoDialog = dialog;
        dialog.setRenameListener(name -> runGroupCommand(dialog, "Đang đổi tên nhóm...",
                () -> messageService.renameGroup(groupId, name), groupId));
        dialog.setRemoveListener(member -> runGroupCommand(dialog, "Đang xóa thành viên...",
                () -> messageService.removeGroupMember(groupId, member.getUserId()), groupId));
        dialog.setTransferListener(member -> runGroupCommand(dialog, "Đang chuyển quyền chủ nhóm...",
                () -> messageService.transferGroupOwnership(groupId, member.getUserId()), groupId));
        dialog.setAddMembersListener(() -> openAddMembers(dialog, groupId));
        dialog.setLeaveListener(successorId -> {
            dialog.setBusy(true, "Đang rời nhóm...");
            background(() -> messageService.leaveGroup(groupId, successorId), response -> {
                if (response == null || !response.isSuccess()) {
                    dialog.setBusy(false, null);
                    dialog.showError(message(response));
                    return;
                }
                removeGroupLocally(groupId, null);
                dialog.dispose();
            }, error -> {
                dialog.setBusy(false, null);
                dialog.showError("Không thể rời nhóm: " + error);
            });
        });
        background(() -> messageService.getGroupDetail(groupId), response -> {
            if (!dialog.isDisplayable()) return;
            if (!handleGroupAccess(groupId, response)) return;
            if (response == null || !response.isSuccess() || response.getData() == null) {
                dialog.showError(message(response));
                return;
            }
            dialog.setDetail(response.getData());
            view.setGroupMembers(groupId, response.getData().getMembers());
        }, error -> dialog.showError("Không thể tải thông tin nhóm: " + error));
        dialog.setVisible(true);
    }

    private void openAddMembers(GroupInfoDialog infoDialog, long groupId) {
        ConversationDTO conversation = view.getConversation(ConversationDTO.groupKey(groupId));
        List<GroupMemberDTO> members = view.getGroupMembers();
        Set<Long> memberIds = members.stream().map(GroupMemberDTO::getUserId).collect(Collectors.toSet());
        memberIds.add(currentUserId);
        int remaining = messageService.maxGroupMembers() - Math.max(members.size(), 1);
        if (remaining <= 0) {
            infoDialog.showError("Nhóm đã đủ " + messageService.maxGroupMembers() + " thành viên.");
            return;
        }
        CreateGroupDialog dialog = CreateGroupDialog.forAddMembers(infoDialog,
                conversation == null ? "" : conversation.getGroupName(), memberIds, remaining);
        dialog.setSearchListener(query -> searchUsers(query, dialog));
        dialog.setConfirmListener((ignored, ids) -> {
            dialog.setBusy(true);
            background(() -> messageService.addGroupMembers(groupId, ids), response -> {
                if (response == null || !response.isSuccess()) {
                    dialog.setBusy(false);
                    dialog.showError(message(response));
                    return;
                }
                dialog.dispose();
                loadGroupDetail(groupId);
            }, error -> {
                dialog.setBusy(false);
                dialog.showError("Không thể thêm thành viên: " + error);
            });
        });
        dialog.open();
    }

    private void runGroupCommand(GroupInfoDialog dialog, String busyText,
                                 Callable<Response<GroupChangeEventDTO>> action, long groupId) {
        dialog.setBusy(true, busyText);
        background(action, response -> {
            dialog.setBusy(false, null);
            if (!handleGroupAccess(groupId, response)) return;
            if (response == null || !response.isSuccess()) {
                dialog.showError(message(response));
                return;
            }
            loadGroupDetail(groupId);
            loadGroupConversations(true);
        }, error -> {
            dialog.setBusy(false, null);
            dialog.showError("Không thể thực hiện: " + error);
        });
    }



    private MessageDTO fromOutgoingPayload(SendMessageDTO payload, MessageStatus status) {
        return new MessageDTO(
                0L,
                payload.getClientMessageId(),
                payload.getSenderId(),
                payload.getSenderName(),
                payload.getSenderAvatarUrl(),
                payload.getReceiverId(),
                payload.getContent(),
                payload.getCreatedAt(),
                status,
                payload.getDeliveryMode() == null
                        ? MessageDeliveryMode.SERVER_RELAY : payload.getDeliveryMode(),
                status == MessageStatus.DELIVERED ? System.currentTimeMillis() : 0L,
                0L
        );
    }

    private MessageDTO fromGroupPayload(SendGroupMessageDTO payload, MessageStatus status) {
        UserDTO me = messageService.getCurrentUser();
        String name = me.getFullName() != null && !me.getFullName().isBlank() ? me.getFullName() : me.getUsername();
        MessageDTO message = new MessageDTO(0L, payload.getClientMessageId(), currentUserId, name,
                me.getAvatarUrl(), 0L, payload.getContent(), payload.getCreatedAt(), status,
                MessageDeliveryMode.SERVER_RELAY, 0L, 0L);
        message.setGroupId(payload.getGroupId());
        message.setMessageType(MessageDTO.TYPE_TEXT);
        return message;
    }


    private <T> void background(Callable<T> task, Consumer<T> onSuccess, Consumer<String> onError) {
        if (closed) return;
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override protected void done() {
                if (closed) return;
                T result;
                try {
                    result = get();
                } catch (Exception exception) {
                    onError.accept(causeMessage(exception));
                    return;
                }
                onSuccess.accept(result);
            }
        }.execute();
    }

    private static String message(Response<?> response) {
        if (response == null) return "Server không trả về phản hồi";
        String text = response.getMessage();
        return text == null || text.isBlank() ? "Đã xảy ra lỗi" : text;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;

        tcpClient.removeServerEventListener(ServerEventType.MESSAGE_RECEIVED, receivedListener);
        tcpClient.removeServerEventListener(ServerEventType.MESSAGE_READ, readListener);
        tcpClient.removeServerEventListener(ServerEventType.MESSAGE_STATUS_UPDATED, statusListener);
        tcpClient.removeServerEventListener(ServerEventType.ONLINE_USERS_UPDATED, onlineListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_MESSAGE_RECEIVED, groupMessageListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_RECEIPT_UPDATED, groupReceiptListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_UPDATED, groupUpdatedListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_REMOVED, groupRemovedListener);
        GroupInfoDialog dialog = groupInfoDialog;
        groupInfoDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
    }


    private String causeMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) current = current.getCause();
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
