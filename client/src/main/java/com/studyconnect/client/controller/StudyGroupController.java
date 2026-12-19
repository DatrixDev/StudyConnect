package com.studyconnect.client.controller;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.MessageService;
import com.studyconnect.client.service.StudyGroupClientService;
import com.studyconnect.client.service.UserService;
import com.studyconnect.client.view.message.CreateGroupDialog;
import com.studyconnect.client.view.study.StudyGroupEditDialog;
import com.studyconnect.client.view.study.StudyGroupInboxDialog;
import com.studyconnect.client.view.study.StudyGroupsPanel;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupEventDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.*;
import java.awt.*;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.LongConsumer;


public class StudyGroupController implements StudyGroupsPanel.Actions, AutoCloseable {
    private final Window owner;
    private final StudyGroupsPanel view;
    private final StudyGroupClientService service;
    private final MessageService messageService;
    private final UserService userService;
    private final TCPClient tcpClient;
    private final long currentUserId;
    private final LongConsumer openChatGroup;
    private final Map<String, String> pendingPostRequests = new HashMap<>();
    private final Timer listRefreshTimer;
    private final Consumer<ServerEvent<String>> studyListener = event -> SwingUtilities.invokeLater(() -> onStudyEvent(event));
    private final Consumer<ServerEvent<String>> groupListener = event -> SwingUtilities.invokeLater(() -> onGroupEvent(event));

    private volatile boolean closed;
    private boolean pageShown;
    private int searchGeneration;
    private long detailGeneration;
    private StudyGroupInboxDialog inboxDialog;

    public StudyGroupController(Window owner, StudyGroupsPanel view, StudyGroupClientService service,
                                MessageService messageService, TCPClient tcpClient, long currentUserId,
                                LongConsumer openChatGroup) {
        this.owner = owner;
        this.view = view;
        this.service = service;
        this.messageService = messageService;
        this.userService = new UserService(tcpClient);
        this.tcpClient = tcpClient;
        this.currentUserId = currentUserId;
        this.openChatGroup = openChatGroup;
        this.listRefreshTimer = new Timer(500, event -> view.refreshSearch());
        this.listRefreshTimer.setRepeats(false);
        view.setActions(this);
        tcpClient.addServerEventListener(ServerEventType.STUDY_GROUP_UPDATED, studyListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_UPDATED, groupListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_REMOVED, groupListener);
    }


    public void onPageShown() {
        if (closed) return;
        boolean available = service.isAvailable();
        view.setAvailable(available);
        if (!available) return;
        pageShown = true;
        view.refreshSearch();
        refreshInbox();
        StudyGroupDTO selected = view.getSelectedGroup();
        if (selected != null) select(selected);
    }



    @Override
    public void search(String query, boolean mineOnly, String groupType, int offset) {
        if (!service.isAvailable()) {
            view.setAvailable(false);
            return;
        }
        int generation = ++searchGeneration;
        if (offset == 0) view.setGroupsLoading();
        background(() -> service.search(query, mineOnly, groupType, offset, StudyGroupsPanel.PAGE_SIZE), response -> {
            if (generation != searchGeneration) return;
            if (!ok(response)) {
                view.setGroupsError(message(response));
                return;
            }
            view.setGroups(response.getData(), offset);
        }, error -> {
            if (generation == searchGeneration) view.setGroupsError("Không thể tải nhóm học tập: " + error);
        });
    }

    @Override
    public void select(StudyGroupDTO group) {
        long generation = ++detailGeneration;
        view.setDetailLoading();
        background(() -> service.get(group.getId()), response -> {
            if (generation != detailGeneration) return;
            if (!ok(response)) {
                view.setDetailError(message(response));
                if (response != null && response.getStatusCode() == StatusCode.NOT_FOUND) scheduleListRefresh();
                return;
            }
            StudyGroupDTO fresh = response.getData();
            view.showGroup(fresh);
            if (fresh.isMember()) view.reloadCurrentTab();
        }, error -> {
            if (generation == detailGeneration) view.setDetailError("Không thể tải nhóm: " + error);
        });
    }

    private void reloadSelected() {
        StudyGroupDTO selected = view.getSelectedGroup();
        if (selected != null) select(selected);
    }

    private void scheduleListRefresh() {
        if (pageShown && !closed) listRefreshTimer.restart();
    }



    @Override
    public void create() {
        background(messageService::getGroupConversations, response -> {
            List<ConversationDTO> owned = ok(response) ? response.getData().stream()
                    .filter(chat -> GroupMemberDTO.OWNER.equals(chat.getMyRole())).toList() : List.of();
            StudyGroupEditDialog dialog = StudyGroupEditDialog.forCreate(owner, owned, maxNameLength());
            dialog.setConfirmListener(command -> {
                dialog.setBusy(true);
                background(() -> service.create(command), result -> {
                    if (!ok(result)) {
                        dialog.setBusy(false);
                        dialog.showError(message(result));
                        return;
                    }
                    dialog.dispose();
                    view.refreshSearch();
                    view.showGroup(result.getData());
                    view.reloadCurrentTab();
                }, error -> {
                    dialog.setBusy(false);
                    dialog.showError("Không thể tạo nhóm: " + error + ". Bấm lại để thử, nhóm sẽ không bị tạo trùng.");
                });
            });
            dialog.setVisible(true);
        }, error -> view.showError("Không thể tải danh sách nhóm chat: " + error));
    }

    @Override
    public void edit(StudyGroupDTO group) {
        StudyGroupEditDialog dialog = StudyGroupEditDialog.forEdit(owner, group, maxNameLength());
        dialog.setConfirmListener(command -> {
            dialog.setBusy(true);
            background(() -> service.update(command), result -> {
                if (!ok(result)) {
                    dialog.setBusy(false);
                    dialog.showError(message(result));
                    return;
                }
                dialog.dispose();
                view.showGroup(result.getData());
                scheduleListRefresh();
            }, error -> {
                dialog.setBusy(false);
                dialog.showError("Không thể lưu: " + error);
            });
        });
        dialog.setVisible(true);
    }

    private int maxNameLength() {
        int value = tcpClient.getServerInfo().getMaxGroupNameLength();
        return value > 0 ? value : 100;
    }



    @Override
    public void join(StudyGroupDTO group) {
        String message = null;
        if (StudyGroupDTO.JOIN_APPROVAL.equals(group.getJoinPolicy())) {
            message = JOptionPane.showInputDialog(owner, "Lời nhắn gửi quản lý nhóm (không bắt buộc):",
                    "Gửi yêu cầu tham gia", JOptionPane.QUESTION_MESSAGE);
            if (message == null) return;
        }
        String note = message;
        runGroupAction(() -> service.join(group.getId(), note), joined -> {
            view.showGroup(joined);
            if (joined.isMember()) view.reloadCurrentTab();
            else view.showInfo("Đã gửi yêu cầu. Bạn sẽ thấy nhóm trong \"Nhóm của tôi\" khi được duyệt.");
            scheduleListRefresh();
        });
    }

    @Override
    public void cancelRequest(StudyGroupDTO group) {
        runGroupAction(() -> service.cancelRequest(group.getId()), view::showGroup);
        refreshInbox();
    }

    @Override
    public void respondInvite(StudyGroupDTO group, boolean accept) {
        if (group.getMyPendingRequestId() <= 0) {
            reloadSelected();
            return;
        }
        view.setBusy(true);
        background(() -> service.decide(group.getMyPendingRequestId(), accept), response -> {
            view.setBusy(false);
            if (!ok(response)) {
                view.showError(message(response));
                reloadSelected();
                return;
            }
            refreshInbox();
            scheduleListRefresh();
            if (accept) reloadSelected();
            else view.clearDetail();
        }, error -> {
            view.setBusy(false);
            view.showError("Không thể gửi phản hồi: " + error);
        });
    }

    @Override
    public void openConversation(StudyGroupDTO group) {
        if (openChatGroup != null) openChatGroup.accept(group.getChatGroupId());
    }

    @Override
    public void invite(StudyGroupDTO group) {
        view.setBusy(true);
        background(() -> service.members(group.getId()), response -> {
            view.setBusy(false);
            if (!ok(response)) {
                view.showError(message(response));
                return;
            }
            Set<Long> memberIds = new HashSet<>();
            for (GroupMemberDTO member : response.getData()) memberIds.add(member.getUserId());
            int remaining = service.maxGroupMembers() - memberIds.size();
            if (remaining <= 0) {
                view.showError("Nhóm đã đủ " + service.maxGroupMembers() + " thành viên.");
                return;
            }
            CreateGroupDialog dialog = CreateGroupDialog.forInvite(owner, group.getName(), memberIds,
                    Math.min(20, remaining));
            dialog.setSearchListener(query -> background(() -> userService.searchUsers(query), users -> {
                if (ok(users)) dialog.setSearchResults(users.getData());
                else dialog.setSearchStatus(message(users));
            }, error -> dialog.setSearchStatus("Không tìm được: " + error)));
            dialog.setConfirmListener((ignored, ids) -> {
                dialog.setBusy(true);
                background(() -> service.invite(group.getId(), ids), result -> {
                    if (!ok(result)) {
                        dialog.setBusy(false);
                        dialog.showError(message(result));
                        return;
                    }
                    dialog.dispose();
                    view.showInfo("Đã gửi lời mời. Người đã xin tham gia trước đó được duyệt ngay.");
                    reloadSelected();
                }, error -> {
                    dialog.setBusy(false);
                    dialog.showError("Không thể gửi lời mời: " + error);
                });
            });
            dialog.open();
        }, error -> {
            view.setBusy(false);
            view.showError("Không thể tải thành viên: " + error);
        });
    }

    @Override
    public void leave(StudyGroupDTO group) {
        String text = group.isOwner()
                ? "Rời nhóm \"" + group.getName() + "\"? Quyền chủ nhóm sẽ chuyển cho quản trị viên lâu nhất "
                + "(hoặc thành viên lâu nhất). Bạn cũng rời hội thoại nhóm trong Tin nhắn."
                : "Rời nhóm \"" + group.getName() + "\"? Bạn sẽ mất quyền xem thảo luận, tài liệu và hội thoại nhóm.";
        if (!view.confirm(text)) return;
        runChange(() -> service.leave(group.getChatGroupId()), () -> {
            view.clearDetail();
            scheduleListRefresh();
        });
    }

    @Override
    public void openInbox() {
        if (inboxDialog == null || !inboxDialog.isDisplayable()) {
            inboxDialog = new StudyGroupInboxDialog(owner);
            inboxDialog.setRespondListener((item, accept) -> background(() -> service.decide(item.getId(), accept),
                    response -> {
                        if (!ok(response)) view.showError(message(response));
                        refreshInbox();
                        scheduleListRefresh();
                    }, error -> view.showError("Không thể gửi phản hồi: " + error)));
            inboxDialog.setCancelListener(item -> background(() -> service.cancelRequest(item.getStudyGroupId()),
                    response -> {
                        if (!ok(response)) view.showError(message(response));
                        refreshInbox();
                    }, error -> view.showError("Không thể hủy yêu cầu: " + error)));
            inboxDialog.setOpenListener(item -> {
                StudyGroupDTO stub = new StudyGroupDTO();
                stub.setId(item.getStudyGroupId());
                select(stub);
            });
        }
        refreshInbox();
        inboxDialog.setVisible(true);
    }

    private void refreshInbox() {
        if (closed || !service.isAvailable()) return;
        background(service::myRequests, response -> {
            if (!ok(response)) {
                if (inboxDialog != null && inboxDialog.isDisplayable()) inboxDialog.setError(message(response));
                return;
            }
            long invites = response.getData().stream().filter(StudyGroupRequestDTO::isInvite).count();
            view.setInboxCount((int) invites);
            if (inboxDialog != null && inboxDialog.isDisplayable()) inboxDialog.setItems(response.getData());
        }, error -> {
            if (inboxDialog != null && inboxDialog.isDisplayable()) inboxDialog.setError(error);
        });
    }



    @Override
    public void loadPosts(StudyGroupDTO group, Long beforePostId) {
        boolean append = beforePostId != null && beforePostId > 0;
        view.setPostsLoading(append);
        background(() -> service.posts(group.getId(), beforePostId, StudyGroupsPanel.POST_PAGE_SIZE), response -> {
            if (!ok(response)) {
                handleAccessLoss(response);
                view.setPostsError(message(response));
                return;
            }
            view.setPosts(group, response.getData(), append);
        }, error -> view.setPostsError(error));
    }

    @Override
    public void createPost(StudyGroupDTO group, long parentPostId, String content) {
        String key = group.getId() + ":" + parentPostId + ":" + content;

        String requestId = pendingPostRequests.computeIfAbsent(key, ignored -> UUID.randomUUID().toString());
        view.setBusy(true);
        background(() -> service.createPost(group.getId(), parentPostId, requestId, content), response -> {
            view.setBusy(false);
            if (!ok(response)) {
                if (response != null && response.getStatusCode() != null
                        && response.getStatusCode() != StatusCode.SERVER_ERROR) {
                    pendingPostRequests.remove(key);
                }
                handleAccessLoss(response);
                view.showError(message(response));
                return;
            }
            pendingPostRequests.remove(key);
            view.postCreated(parentPostId > 0);
            loadPosts(group, null);
        }, error -> {
            view.setBusy(false);
            view.showError("Chưa đăng được bài: " + error + ". Bấm đăng lại, bài sẽ không bị trùng.");
        });
    }

    @Override
    public void deletePost(StudyGroupDTO group, StudyGroupPostDTO post) {
        background(() -> service.deletePost(post.getId()), response -> {
            if (!ok(response)) view.showError(message(response));
            loadPosts(group, null);
        }, error -> view.showError("Không thể xóa bài: " + error));
    }



    @Override
    public void loadMembers(StudyGroupDTO group) {
        view.setMembersLoading();
        background(() -> service.members(group.getId()), response -> {
            if (!ok(response)) {
                handleAccessLoss(response);
                view.setMembersError(message(response));
                return;
            }
            view.setMembers(group, response.getData());
        }, view::setMembersError);
    }

    @Override
    public void setRole(StudyGroupDTO group, GroupMemberDTO member, String role) {
        runChange(() -> service.setRole(group.getChatGroupId(), member.getUserId(), role), this::reloadSelected);
    }

    @Override
    public void removeMember(StudyGroupDTO group, GroupMemberDTO member) {
        runChange(() -> service.removeMember(group.getChatGroupId(), member.getUserId()), this::reloadSelected);
    }

    @Override
    public void transferOwnership(StudyGroupDTO group, GroupMemberDTO member) {
        runChange(() -> service.transferOwnership(group.getChatGroupId(), member.getUserId()), this::reloadSelected);
    }

    @Override
    public void loadRequests(StudyGroupDTO group) {
        view.setRequestsLoading();
        background(() -> service.requests(group.getId()), response -> {
            if (!ok(response)) {
                handleAccessLoss(response);
                view.setRequestsError(message(response));
                return;
            }
            view.setRequests(group, response.getData());
        }, view::setRequestsError);
    }

    @Override
    public void decide(StudyGroupDTO group, StudyGroupRequestDTO request, boolean approve) {
        background(() -> service.decide(request.getId(), approve), response -> {
            if (!ok(response)) view.showError(message(response));
            reloadSelected();
        }, error -> view.showError("Không thể xử lý yêu cầu: " + error));
    }



    private void onStudyEvent(ServerEvent<String> event) {
        if (closed) return;
        StudyGroupEventDTO data = JsonUtils.fromJson(event.getData(), StudyGroupEventDTO.class);
        if (data == null) return;
        if (StudyGroupEventDTO.REQUESTS_CHANGED.equals(data.getChange())
                || StudyGroupEventDTO.MEMBERS_CHANGED.equals(data.getChange())) {
            refreshInbox();
        }
        if (!pageShown) return;
        StudyGroupDTO selected = view.getSelectedGroup();
        if (selected != null && selected.getId() == data.getStudyGroupId()) {
            if (StudyGroupEventDTO.POSTS_CHANGED.equals(data.getChange())) {
                if (data.getActorId() != currentUserId) loadPosts(selected, null);
            } else {
                reloadSelected();
            }
        }
        if (!StudyGroupEventDTO.POSTS_CHANGED.equals(data.getChange())) scheduleListRefresh();
    }

    private void onGroupEvent(ServerEvent<String> event) {
        if (closed || !pageShown) return;
        GroupChangeEventDTO change = JsonUtils.fromJson(event.getData(), GroupChangeEventDTO.class);
        if (change == null) return;
        StudyGroupDTO selected = view.getSelectedGroup();
        if (selected != null && selected.getChatGroupId() == change.getGroupId()) reloadSelected();
    }

    private void handleAccessLoss(Response<?> response) {
        if (response == null || response.getStatusCode() == null) return;
        if (response.getStatusCode() == StatusCode.FORBIDDEN || response.getStatusCode() == StatusCode.NOT_FOUND) {
            reloadSelected();
            scheduleListRefresh();
        }
    }



    private void runGroupAction(Callable<Response<StudyGroupDTO>> action, Consumer<StudyGroupDTO> onSuccess) {
        view.setBusy(true);
        background(action, response -> {
            view.setBusy(false);
            if (!ok(response)) {
                view.showError(message(response));
                reloadSelected();
                return;
            }
            onSuccess.accept(response.getData());
        }, error -> {
            view.setBusy(false);
            view.showError(error);
        });
    }

    private void runChange(Callable<Response<GroupChangeEventDTO>> action, Runnable onSuccess) {
        view.setBusy(true);
        background(action, response -> {
            view.setBusy(false);
            if (!ok(response)) {
                view.showError(message(response));
                reloadSelected();
                return;
            }
            onSuccess.run();
        }, error -> {
            view.setBusy(false);
            view.showError(error);
        });
    }

    private static boolean ok(Response<?> response) {
        return response != null && response.isSuccess();
    }

    private static String message(Response<?> response) {
        if (response == null) return "Server không trả về phản hồi";
        String text = response.getMessage();
        return text == null || text.isBlank() ? "Đã xảy ra lỗi" : text;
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
                    Throwable cause = exception;
                    while (cause.getCause() != null) cause = cause.getCause();
                    String text = cause.getMessage();
                    onError.accept(text == null || text.isBlank() ? cause.getClass().getSimpleName() : text);
                    return;
                }
                onSuccess.accept(result);
            }
        }.execute();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        tcpClient.removeServerEventListener(ServerEventType.STUDY_GROUP_UPDATED, studyListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_UPDATED, groupListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_REMOVED, groupListener);
        SwingUtilities.invokeLater(() -> {
            listRefreshTimer.stop();
            if (inboxDialog != null) inboxDialog.dispose();
        });
    }
}
