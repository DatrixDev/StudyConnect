package com.studyconnect.client.controller;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.AvatarService;
import com.studyconnect.client.service.CommentService;
import com.studyconnect.client.service.NotificationService;
import com.studyconnect.client.service.PostService;
import com.studyconnect.client.service.UserService;
import com.studyconnect.client.view.component.CommentDialog;
import com.studyconnect.client.view.component.NotificationPanel;
import com.studyconnect.client.view.component.PostEditorDialog;
import com.studyconnect.client.view.main.MainFrame;
import com.studyconnect.client.view.profile.ChangePasswordDialog;
import com.studyconnect.client.view.profile.EditProfileDialog;
import com.studyconnect.client.view.profile.ProfilePanel;
import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.imageio.ImageIO;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;

public class MainController {
    private final MainFrame mainFrame;
    private final PostService postService;
    private final CommentService commentService;
    private final UserService userService;
    private final NotificationService notificationService;
    private final TCPClient tcpClient;
    private final Object serviceLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong feedRequestSequence = new AtomicLong();
    private final Consumer<ServerEvent<String>> commentCreatedListener =
            this::handleCommentCreatedEvent;
    private final Consumer<ServerEvent<String>> commentRemovedListener =
            this::handleCommentRemovedEvent;
    private final Consumer<ServerEvent<String>> postCreatedListener =
            this::handlePostCreatedEvent;
    private final Consumer<ServerEvent<String>> postUpdatedListener =
            this::handlePostUpdatedEvent;
    private final Consumer<ServerEvent<String>> postRemovedListener =
            this::handlePostRemovedEvent;
    private final Consumer<ServerEvent<String>> postLikeUpdatedListener =
            this::handlePostLikeUpdatedEvent;
    private final Consumer<ServerEvent<String>> onlineUsersListener =
            this::handleOnlineUsersEvent;
    private final Consumer<ServerEvent<String>> notificationCreatedListener =
            this::handleNotificationCreatedEvent;
    private final Consumer<ServerEvent<String>> followUpdatedListener =
            this::handleFollowUpdatedEvent;
    private volatile CommentDialog activeCommentDialog;
    private volatile long activeCommentPostId = -1L;
    /** Bài viết mở từ thông báo (có thể không nằm trong bảng tin). */
    private volatile PostDTO openedPost;
    private volatile Runnable logoutHandler;
    private final FileTransferClient fileTransferClient;
    private final AvatarService avatarService;

    public MainController(
            MainFrame mainFrame,
            PostService postService,
            CommentService commentService,
            TCPClient tcpClient,
            FileTransferClient fileTransferClient
    ) {
        this.mainFrame = Objects.requireNonNull(
                mainFrame,
                "mainFrame"
        );
        this.postService = Objects.requireNonNull(
                postService,
                "postService"
        );
        this.commentService = Objects.requireNonNull(
                commentService,
                "commentService"
        );
        this.tcpClient = Objects.requireNonNull(tcpClient, "tcpClient");
        this.fileTransferClient = Objects.requireNonNull(fileTransferClient, "fileTransferClient");
        this.userService = new UserService(tcpClient);
        this.notificationService = new NotificationService(tcpClient);

        AvatarService previousAvatars = AvatarService.shared();
        this.avatarService = new AvatarService(fileTransferClient, AvatarService.DEFAULT_MAX_ENTRIES);
        AvatarService.install(avatarService);
        if (previousAvatars != null) {
            previousAvatars.shutdown();
        }

        tcpClient.addServerEventListener(ServerEventType.COMMENT_CREATED, commentCreatedListener);
        tcpClient.addServerEventListener(ServerEventType.COMMENT_REMOVED, commentRemovedListener);
        tcpClient.addServerEventListener(ServerEventType.POST_CREATED, postCreatedListener);
        tcpClient.addServerEventListener(ServerEventType.POST_UPDATED, postUpdatedListener);
        tcpClient.addServerEventListener(ServerEventType.POST_REMOVED, postRemovedListener);
        tcpClient.addServerEventListener(ServerEventType.POST_LIKE_UPDATED, postLikeUpdatedListener);
        tcpClient.addServerEventListener(ServerEventType.ONLINE_USERS_UPDATED, onlineUsersListener);
        tcpClient.addServerEventListener(ServerEventType.NOTIFICATION_CREATED, notificationCreatedListener);
        tcpClient.addServerEventListener(ServerEventType.FOLLOW_UPDATED, followUpdatedListener);

        mainFrame.setLikeListener(this::setPostLiked);
        mainFrame.setEditPostListener(this::editPost);
        mainFrame.setDeletePostListener(this::deletePost);
        mainFrame.setProfileOpenListener(this::loadProfile);
        mainFrame.setUserSearchListener(this::searchUsers);
        mainFrame.setNotificationsOpenListener(this::loadNotifications);
        mainFrame.setLogoutListener(this::requestLogout);
        configureNotificationPanel(mainFrame.getNotificationPanel());
        configureProfilePanel(mainFrame.getProfilePanel());

        mainFrame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                close();
            }

            @Override
            public void windowClosed(WindowEvent event) {
                close();
            }
        });

        loadCurrentUserProfile();
        loadOnlineUsers();
        loadNotifications();
    }

    // ===== Đăng xuất và kết nối lại =====

    /** Hành động khi người dùng xác nhận "Đăng xuất" trên MainFrame. */
    public void setLogoutHandler(Runnable handler) {
        this.logoutHandler = handler;
    }

    /**
     * Gọi sau khi kết nối lại và khôi phục phiên: tải lại bảng tin (theo chủ đề
     * đang chọn), người dùng online, thông báo, hồ sơ và bình luận đang mở.
     * Có thể gọi từ bất kỳ luồng nào; mọi yêu cầu mạng chạy nền.
     */
    public void reloadAfterReconnect() {
        runOnEdt(() -> {
            if (closed.get() || !mainFrame.isDisplayable()) {
                return;
            }
            String subject = mainFrame.getSelectedSubject();
            loadPostsBySubject(subject, mainFrame::displayPosts);
            loadOnlineUsers();
            loadNotifications();
            loadCurrentUserProfile();

            ProfilePanel profilePanel = mainFrame.getProfilePanel();
            if (mainFrame.isProfilePageVisible() && profilePanel.getProfileUserId() > 0) {
                loadProfile(profilePanel.getProfileUserId());
            }

            CommentDialog dialog = activeCommentDialog;
            long postId = activeCommentPostId;
            if (dialog != null && dialog.isDisplayable() && postId > 0) {
                reloadActiveComments(dialog, postId);
            }
        });
    }

    private void requestLogout() {
        Runnable handler = logoutHandler;
        if (handler == null) {
            showError("Chức năng đăng xuất chưa sẵn sàng.");
            return;
        }
        handler.run();
    }

    // ===== Bài viết =====

    public void createPostWithAttachments(
            CreatePostDTO post,
            List<File> files,
            Consumer<PostDTO> onSuccess,
            Consumer<String> onError,
            Runnable onFinished
    ) {
        new SwingWorker<Response<PostDTO>, Void>() {
            @Override
            protected Response<PostDTO> doInBackground()
                    throws Exception {

                List<Long> attachmentIds =
                        new ArrayList<>();

                if (files != null) {
                    for (File file : files) {
                        PostAttachmentDTO uploaded =
                                fileTransferClient.upload(
                                        file,
                                        CurrentUser.getToken(),
                                        (sent, total) -> mainFrame.setAttachmentUploadProgress(
                                                file,
                                                FileTransferClient.percent(sent, total)
                                        )
                                );
                        mainFrame.setAttachmentUploadProgress(file, 100);

                        attachmentIds.add(
                                uploaded.getId()
                        );
                    }
                }

                post.setAttachmentIds(attachmentIds);

                synchronized (serviceLock) {
                    return postService.createPost(post);
                }
            }

            @Override
            protected void done() {
                try {
                    Response<PostDTO> response = get();

                    if (response == null
                            || !response.isSuccess()
                            || response.getData() == null) {

                        onError.accept(
                                response == null
                                        ? "Server không phản hồi."
                                        : response.getMessage()
                        );
                        return;
                    }

                    onSuccess.accept(response.getData());

                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    onError.accept("Đăng bài đã bị gián đoạn.");
                } catch (Exception exception) {
                    onError.accept(requestExceptionMessage(exception, "đăng bài viết"));
                } finally {
                    onFinished.run();
                }
            }
        }.execute();
    }

    private void editPost(PostDTO post) {
        if (post == null || post.getId() <= 0) {
            return;
        }
        PostEditorDialog dialog = new PostEditorDialog(mainFrame, post);
        dialog.setSaveListener(command -> {
            dialog.setSaving(true);
            executeEntityRequest(
                    () -> postService.updatePost(command),
                    updated -> {
                        mainFrame.addOrUpdatePost(updated);
                        dialog.dispose();
                    },
                    "cập nhật bài viết",
                    message -> {
                        dialog.setSaving(false);
                        dialog.showError(message);
                    }
            );
        });
        dialog.setVisible(true);
    }

    private void deletePost(PostDTO post) {
        if (post == null || post.getId() <= 0) {
            return;
        }
        String title = post.getTitle() == null || post.getTitle().isBlank()
                ? "bài viết này"
                : "“" + post.getTitle().trim() + "”";
        int choice = JOptionPane.showConfirmDialog(
                mainFrame,
                "Xóa " + title + "? Bài viết và bình luận sẽ không còn hiển thị.",
                "Xóa bài viết",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }
        long postId = post.getId();
        mainFrame.setPostDeleting(postId, true);
        executeEntityRequest(
                () -> postService.deletePost(postId),
                deletedId -> {
                    mainFrame.removePost(postId);
                    closeCommentsOfRemovedPost(postId, "Bài viết đã bị xóa.");
                },
                "xóa bài viết",
                message -> {
                    mainFrame.setPostDeleting(postId, false);
                    showError(message);
                }
        );
    }

    public void setActiveCommentDialog(long postId, CommentDialog dialog) {
        if (postId <= 0 || dialog == null) {
            return;
        }
        activeCommentPostId = postId;
        activeCommentDialog = dialog;

        PostDTO post = mainFrame.findPost(postId);
        PostDTO fromNotification = openedPost;
        if (post == null && fromNotification != null && fromNotification.getId() == postId) {
            post = fromNotification;
        }
        if (post != null) {
            dialog.setPostAuthorId(post.getAuthorId());
        }
        dialog.setDeleteHandler(comment -> deleteComment(dialog, postId, comment));
    }

    public void clearActiveCommentDialog(CommentDialog dialog) {
        if (dialog != null && activeCommentDialog == dialog) {
            activeCommentDialog = null;
            activeCommentPostId = -1L;
        }
    }

    private void deleteComment(CommentDialog dialog, long postId, CommentDTO comment) {
        if (comment == null || comment.getId() <= 0) {
            return;
        }
        executeEntityRequest(
                () -> commentService.deleteComment(comment.getId()),
                removed -> {
                    long commentId = removed.getCommentId() == null
                            ? comment.getId()
                            : removed.getCommentId();
                    if (dialog.isDisplayable()) {
                        dialog.removeComment(commentId);
                        dialog.showStatus("Đã xóa bình luận.");
                    }
                    mainFrame.updatePostCommentCount(
                            removed.getPostId() > 0 ? removed.getPostId() : postId,
                            Math.max(0, removed.getCommentCount())
                    );
                },
                "xóa bình luận",
                message -> {
                    if (dialog.isDisplayable()) {
                        // Vẽ lại để bật lại nút "Xóa".
                        dialog.setPostAuthorId(currentPostAuthorId(postId));
                        dialog.showError(message);
                    }
                }
        );
    }

    private long currentPostAuthorId(long postId) {
        PostDTO post = mainFrame.findPost(postId);
        if (post == null) {
            PostDTO fromNotification = openedPost;
            post = fromNotification != null && fromNotification.getId() == postId ? fromNotification : null;
        }
        return post == null ? 0L : post.getAuthorId();
    }

    private void reloadActiveComments(CommentDialog dialog, long postId) {
        dialog.showStatus("Đang tải lại bình luận...");
        loadComments(
                postId,
                comments -> {
                    if (!dialog.isDisplayable()) {
                        return;
                    }
                    dialog.displayComments(comments);
                    mainFrame.updatePostCommentCount(postId, comments.size());
                    dialog.showStatus(comments.isEmpty()
                            ? "Chưa có bình luận."
                            : comments.size() + " bình luận");
                },
                message -> {
                    if (dialog.isDisplayable()) {
                        dialog.showError(message);
                    }
                }
        );
    }

    private void closeCommentsOfRemovedPost(long postId, String message) {
        CommentDialog dialog = activeCommentDialog;
        if (dialog != null && dialog.isDisplayable() && activeCommentPostId == postId) {
            dialog.showPostRemoved(message);
        }
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }

        tcpClient.removeServerEventListener(ServerEventType.COMMENT_CREATED, commentCreatedListener);
        tcpClient.removeServerEventListener(ServerEventType.COMMENT_REMOVED, commentRemovedListener);
        tcpClient.removeServerEventListener(ServerEventType.POST_CREATED, postCreatedListener);
        tcpClient.removeServerEventListener(ServerEventType.POST_UPDATED, postUpdatedListener);
        tcpClient.removeServerEventListener(ServerEventType.POST_REMOVED, postRemovedListener);
        tcpClient.removeServerEventListener(ServerEventType.POST_LIKE_UPDATED, postLikeUpdatedListener);
        tcpClient.removeServerEventListener(ServerEventType.ONLINE_USERS_UPDATED, onlineUsersListener);
        tcpClient.removeServerEventListener(ServerEventType.NOTIFICATION_CREATED, notificationCreatedListener);
        tcpClient.removeServerEventListener(ServerEventType.FOLLOW_UPDATED, followUpdatedListener);

        if (AvatarService.shared() == avatarService) {
            AvatarService.install(null);
        }
        avatarService.shutdown();

        activeCommentDialog = null;
        activeCommentPostId = -1L;
        openedPost = null;
    }

    // ===== Sự kiện từ Server =====

    private <T> T parseEvent(ServerEvent<String> event, Class<T> type, String description) {
        if (closed.get() || event == null || event.getData() == null || event.getData().isBlank()) {
            return null;
        }
        try {
            return JsonUtils.fromJson(event.getData(), type);
        } catch (RuntimeException exception) {
            System.err.println("Không thể đọc sự kiện " + description + ": " + exception.getMessage());
            return null;
        }
    }

    private void runIfOpen(Runnable action) {
        SwingUtilities.invokeLater(() -> {
            if (!closed.get() && mainFrame.isDisplayable()) {
                action.run();
            }
        });
    }

    private void handleCommentCreatedEvent(ServerEvent<String> event) {
        CommentCreatedEventDTO eventData = parseEvent(event, CommentCreatedEventDTO.class, "bình luận");
        if (eventData == null || eventData.getPostId() <= 0) {
            return;
        }
        runIfOpen(() -> applyCommentCreatedEvent(eventData));
    }

    private void applyCommentCreatedEvent(CommentCreatedEventDTO eventData) {
        mainFrame.updatePostCommentCount(
                eventData.getPostId(),
                Math.max(0, eventData.getCommentCount())
        );

        CommentDialog dialog = activeCommentDialog;
        if (dialog != null
                && dialog.isDisplayable()
                && activeCommentPostId == eventData.getPostId()
                && eventData.getComment() != null) {
            dialog.addOrUpdateComment(eventData.getComment());
        }
    }

    private void handleCommentRemovedEvent(ServerEvent<String> event) {
        ContentRemovedEventDTO eventData = parseEvent(event, ContentRemovedEventDTO.class, "xóa bình luận");
        if (eventData == null || eventData.getPostId() <= 0) {
            return;
        }
        runIfOpen(() -> {
            mainFrame.updatePostCommentCount(
                    eventData.getPostId(),
                    Math.max(0, eventData.getCommentCount())
            );
            CommentDialog dialog = activeCommentDialog;
            if (dialog != null
                    && dialog.isDisplayable()
                    && activeCommentPostId == eventData.getPostId()
                    && eventData.getCommentId() != null) {
                dialog.removeComment(eventData.getCommentId());
            }
        });
    }

    private void handlePostCreatedEvent(ServerEvent<String> event) {
        PostCreatedEventDTO eventData = parseEvent(event, PostCreatedEventDTO.class, "bài viết");
        if (eventData == null || eventData.getPost() == null || eventData.getPost().getId() <= 0) {
            return;
        }
        runIfOpen(() -> mainFrame.addOrUpdatePost(eventData.getPost()));
    }

    /**
     * POST_UPDATED: bài viết được sửa hoặc được hiện lại. Bài đang hiển thị chỉ cập nhật
     * tiêu đề/nội dung/chủ đề; bài mới xuất hiện được tải lại để có trạng thái "đã thích".
     */
    private void handlePostUpdatedEvent(ServerEvent<String> event) {
        PostDTO post = parseEvent(event, PostDTO.class, "cập nhật bài viết");
        if (post == null || post.getId() <= 0) {
            return;
        }
        runIfOpen(() -> {
            if (mainFrame.findPost(post.getId()) != null) {
                mainFrame.addOrUpdatePost(post);
                return;
            }
            executeEntityRequest(
                    () -> postService.getPostDetail(post.getId()),
                    mainFrame::addOrUpdatePost,
                    "tải bài viết vừa cập nhật",
                    message -> System.err.println(message)
            );
        });
    }

    private void handlePostRemovedEvent(ServerEvent<String> event) {
        ContentRemovedEventDTO eventData = parseEvent(event, ContentRemovedEventDTO.class, "gỡ bài viết");
        if (eventData == null || eventData.getPostId() <= 0) {
            return;
        }
        runIfOpen(() -> {
            mainFrame.removePost(eventData.getPostId());
            closeCommentsOfRemovedPost(
                    eventData.getPostId(),
                    "HIDDEN".equalsIgnoreCase(eventData.getReason())
                            ? "Bài viết đã bị quản trị viên ẩn. Không thể bình luận thêm."
                            : "Bài viết đã bị xóa. Không thể bình luận thêm."
            );
        });
    }

    private void handlePostLikeUpdatedEvent(ServerEvent<String> event) {
        PostLikeDTO eventData = parseEvent(event, PostLikeDTO.class, "thích bài viết");
        if (eventData == null || eventData.getPostId() <= 0) {
            return;
        }
        runIfOpen(() -> {
            Boolean likedByCurrentUser = null;
            if (CurrentUser.getUserId() == eventData.getUserId()) {
                likedByCurrentUser = eventData.isLiked();
            }
            mainFrame.updatePostLikeState(
                    eventData.getPostId(),
                    eventData.getLikeCount(),
                    likedByCurrentUser
            );
        });
    }

    private void handleOnlineUsersEvent(ServerEvent<String> event) {
        OnlineUsersEventDTO eventData = parseEvent(event, OnlineUsersEventDTO.class, "người dùng online");
        if (eventData == null) {
            return;
        }
        runIfOpen(() -> mainFrame.displayOnlineUsers(eventData.getUsers()));
    }

    private void handleNotificationCreatedEvent(ServerEvent<String> event) {
        NotificationDTO notification = parseEvent(event, NotificationDTO.class, "thông báo");
        if (notification == null || notification.getId() <= 0) {
            return;
        }
        runIfOpen(() -> mainFrame.getNotificationPanel().addNotification(notification));
    }

    private void handleFollowUpdatedEvent(ServerEvent<String> event) {
        FollowDTO follow = parseEvent(event, FollowDTO.class, "theo dõi");
        if (follow == null) {
            return;
        }
        runIfOpen(() -> mainFrame.getProfilePanel().applyFollow(follow));
    }

    // ===== Thích, bảng tin, bình luận =====

    public void setPostLiked(long postId, boolean liked) {
        if (!validatePostId(postId)) {
            mainFrame.setPostLikeLoading(postId, false);
            return;
        }

        executeEntityRequest(
                () -> liked
                        ? postService.likePost(postId)
                        : postService.unlikePost(postId),
                result -> mainFrame.updatePostLikeState(
                        result.getPostId(),
                        result.getLikeCount(),
                        result.isLiked()
                ),
                liked ? "thích bài viết" : "bỏ thích bài viết",
                message -> {
                    mainFrame.setPostLikeLoading(postId, false);
                    showError(message);
                }
        );
    }

    public void loadAllPosts(
            Consumer<List<PostDTO>> onSuccess
    ) {
        loadPostsBySubject(null, onSuccess);
    }

    /** Chỉ kết quả của lần tải gần nhất được hiển thị (tránh chủ đề cũ ghi đè chủ đề mới). */
    public void loadPostsBySubject(
            String subject,
            Consumer<List<PostDTO>> onSuccess
    ) {
        if (!validateCallback(onSuccess)) {
            return;
        }

        String normalizedSubject = subject == null || subject.isBlank()
                ? null
                : subject.trim();
        long requestId = feedRequestSequence.incrementAndGet();

        executeListRequest(
                () -> postService.getPosts(normalizedSubject),
                posts -> {
                    if (requestId == feedRequestSequence.get()) {
                        onSuccess.accept(posts);
                    }
                },
                normalizedSubject == null
                        ? "tải danh sách bài viết"
                        : "tải bài viết theo chủ đề",
                message -> {
                    if (requestId == feedRequestSequence.get()) {
                        mainFrame.showFeedError(message);
                    }
                }
        );
    }

    public void createPost(
            CreatePostDTO createPostDTO,
            Consumer<PostDTO> onSuccess
    ) {
        if (createPostDTO == null) {
            showError("Thông tin bài viết không được null.");
            return;
        }
        if (!validateCallback(onSuccess)) {
            return;
        }

        executeEntityRequest(
                () -> postService.createPost(createPostDTO),
                onSuccess,
                "tạo bài viết"
        );
    }

    public void loadPostDetail(
            long postId,
            Consumer<PostDTO> onSuccess
    ) {
        if (!validatePostId(postId)
                || !validateCallback(onSuccess)) {
            return;
        }

        executeEntityRequest(
                () -> postService.getPostDetail(postId),
                onSuccess,
                "tải chi tiết bài viết"
        );
    }

    public void loadComments(
            long postId,
            Consumer<List<CommentDTO>> onSuccess
    ) {
        loadComments(postId, onSuccess, this::showError);
    }

    public void loadComments(
            long postId,
            Consumer<List<CommentDTO>> onSuccess,
            Consumer<String> onError
    ) {
        Consumer<String> errorHandler = safeErrorHandler(onError);
        if (!validatePostId(postId, errorHandler)
                || !validateCallback(onSuccess, errorHandler)) {
            return;
        }

        executeListRequest(
                () -> commentService.getComments(postId),
                onSuccess,
                "tải bình luận",
                errorHandler
        );
    }

    public void createComment(
            CreateCommentDTO createCommentDTO,
            Consumer<CommentDTO> onSuccess
    ) {
        createComment(createCommentDTO, onSuccess, this::showError);
    }

    public void createComment(
            CreateCommentDTO createCommentDTO,
            Consumer<CommentDTO> onSuccess,
            Consumer<String> onError
    ) {
        Consumer<String> errorHandler = safeErrorHandler(onError);
        if (!validateCreateComment(createCommentDTO, errorHandler)
                || !validateCallback(onSuccess, errorHandler)) {
            return;
        }

        executeEntityRequest(
                () -> commentService.createComment(createCommentDTO),
                onSuccess,
                "tạo bình luận",
                errorHandler
        );
    }

    // ===== Người dùng online và tìm kiếm =====

    private void loadOnlineUsers() {
        executeListRequest(
                userService::getOnlineUsers,
                mainFrame::displayOnlineUsers,
                "tải danh sách người dùng online",
                mainFrame::showOnlineUsersError
        );
    }

    private void searchUsers(String query) {
        if (query == null || query.isBlank()) {
            return;
        }
        executeListRequest(
                () -> userService.searchUsers(query),
                users -> mainFrame.showUserSearchResults(query, users),
                "tìm kiếm người dùng",
                message -> mainFrame.showUserSearchError(query, message)
        );
    }

    // ===== Thông báo =====

    private void configureNotificationPanel(NotificationPanel panel) {
        panel.setOpenListener(this::openNotification);
        panel.setMarkAllReadListener(() -> markNotificationsRead(Collections.emptyList()));
    }

    private void loadNotifications() {
        NotificationPanel panel = mainFrame.getNotificationPanel();
        executeEntityRequest(
                notificationService::getNotifications,
                panel::setNotifications,
                "tải thông báo",
                message -> {
                    if (!panel.isLoaded()) {
                        panel.showError(message);
                    } else {
                        System.err.println(message);
                    }
                }
        );
    }

    private void markNotificationsRead(List<Long> ids) {
        NotificationPanel panel = mainFrame.getNotificationPanel();
        executeEntityRequest(
                () -> notificationService.markRead(ids),
                panel::setNotifications,
                "đánh dấu thông báo đã đọc",
                panel::showError
        );
    }

    /** Nhấn vào một thông báo: đánh dấu đã đọc rồi mở nội dung liên quan. */
    private void openNotification(NotificationDTO notification) {
        if (notification == null) {
            return;
        }
        mainFrame.hideNotifications();
        if (!notification.isRead()) {
            markNotificationsRead(List.of(notification.getId()));
        }

        long referenceId = parseId(notification.getReferenceId());
        String referenceType = notification.getReferenceType();
        if ("USER".equalsIgnoreCase(referenceType) && referenceId > 0) {
            mainFrame.openProfile(referenceId);
        } else if ("POST".equalsIgnoreCase(referenceType) && referenceId > 0) {
            executeEntityRequest(
                    () -> postService.getPostDetail(referenceId),
                    post -> {
                        openedPost = post;
                        mainFrame.openPostComments(post);
                    },
                    "mở bài viết",
                    message -> showError("Không thể mở bài viết (có thể đã bị xóa hoặc ẩn). " + message)
            );
        } else if (notification.getActorId() != null && notification.getActorId() > 0
                && !"CALL".equalsIgnoreCase(referenceType)) {
            mainFrame.openProfile(notification.getActorId());
        }
    }

    private static long parseId(String value) {
        if (value == null) {
            return -1L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException exception) {
            return -1L;
        }
    }

    // ===== Hồ sơ =====

    private void configureProfilePanel(ProfilePanel panel) {
        panel.setProfileRequestListener(this::loadProfile);
        panel.setFollowListener(this::setFollowing);
        panel.setFollowListRequestListener(this::loadFollowList);
        panel.setEditProfileAction(this::openEditProfile);
        panel.setChangePasswordAction(this::openChangePassword);
        panel.setChangeAvatarAction(this::chooseAvatar);
    }

    /** Hồ sơ của chính mình: lấy vai trò (quản trị viên) và thông tin mới nhất. */
    private void loadCurrentUserProfile() {
        executeEntityRequest(
                () -> userService.getProfile(0L),
                this::applyCurrentUserProfile,
                "tải hồ sơ của bạn",
                message -> System.err.println(message)
        );
    }

    private void applyCurrentUserProfile(UserProfileDTO profile) {
        if (profile == null || profile.getUser() == null
                || profile.getUser().getId() != CurrentUser.getUserId()) {
            return;
        }
        boolean wasAdmin = CurrentUser.isAdmin();
        CurrentUser.setRole(profile.getRole());
        updateCurrentUser(profile.getUser());
        if (wasAdmin != CurrentUser.isAdmin()) {
            mainFrame.refreshPostPermissions();
        }
    }

    /** Lưu thông tin người dùng hiện tại (giữ trạng thái online) và làm mới giao diện. */
    private void updateCurrentUser(UserDTO updated) {
        if (updated == null || updated.getId() != CurrentUser.getUserId()) {
            return;
        }
        UserDTO previous = CurrentUser.getUser();
        updated.setOnline(previous == null || previous.isOnline());
        CurrentUser.setUser(updated);
        mainFrame.refreshCurrentUser();
    }

    private void loadProfile(long userId) {
        long targetId = userId > 0 ? userId : CurrentUser.getUserId();
        if (targetId <= 0) {
            return;
        }
        ProfilePanel panel = mainFrame.getProfilePanel();
        panel.showLoading(targetId);

        executeEntityRequest(
                () -> userService.getProfile(targetId),
                profile -> {
                    panel.showProfile(profile);
                    if (targetId == CurrentUser.getUserId()) {
                        applyCurrentUserProfile(profile);
                    }
                },
                "tải hồ sơ",
                message -> panel.showProfileError(targetId, message)
        );
        executeListRequest(
                () -> postService.getUserPosts(targetId),
                posts -> panel.setPosts(targetId, posts),
                "tải bài viết của người dùng",
                message -> panel.showPostsError(targetId, message)
        );
    }

    private void setFollowing(Long userId, Boolean follow) {
        if (userId == null || userId <= 0 || follow == null) {
            return;
        }
        ProfilePanel panel = mainFrame.getProfilePanel();
        panel.setFollowLoading(true);
        executeEntityRequest(
                () -> follow ? userService.follow(userId) : userService.unfollow(userId),
                result -> {
                    panel.applyFollow(result);
                    panel.setFollowLoading(false);
                },
                follow ? "theo dõi người dùng" : "bỏ theo dõi người dùng",
                message -> {
                    panel.setFollowLoading(false);
                    showError(message);
                }
        );
    }

    private void loadFollowList(Long userId, Boolean followers) {
        if (userId == null || userId <= 0 || followers == null) {
            return;
        }
        ProfilePanel panel = mainFrame.getProfilePanel();
        executeListRequest(
                () -> followers ? userService.getFollowers(userId) : userService.getFollowing(userId),
                users -> panel.showFollowUsers(userId, followers, users),
                followers ? "tải danh sách người theo dõi" : "tải danh sách đang theo dõi",
                message -> panel.showFollowUsersError(userId, followers, message)
        );
    }

    private void openEditProfile() {
        UserDTO user = CurrentUser.getUser();
        if (user == null) {
            showError("Không tìm thấy thông tin người dùng đang đăng nhập.");
            return;
        }
        EditProfileDialog dialog = new EditProfileDialog(mainFrame, user);
        dialog.setSaveListener(command -> {
            dialog.setSaving(true);
            executeEntityRequest(
                    () -> userService.updateProfile(command),
                    updated -> {
                        updateCurrentUser(updated);
                        dialog.dispose();
                        mainFrame.showSuccess("Đã cập nhật hồ sơ.");
                    },
                    "cập nhật hồ sơ",
                    message -> {
                        dialog.setSaving(false);
                        dialog.showError(message);
                    }
            );
        });
        dialog.setVisible(true);
    }

    private void openChangePassword() {
        ChangePasswordDialog dialog = new ChangePasswordDialog(mainFrame);
        dialog.setSaveListener(command -> {
            dialog.setSaving(true);
            executeEntityRequest(
                    () -> userService.changePassword(command),
                    ignored -> {
                        dialog.dispose();
                        mainFrame.showSuccess("Đã đổi mật khẩu. Các phiên đăng nhập khác đã bị đăng xuất.");
                    },
                    "đổi mật khẩu",
                    message -> {
                        dialog.setSaving(false);
                        dialog.showError(message);
                    }
            );
        });
        dialog.setVisible(true);
    }

    private void chooseAvatar() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn ảnh đại diện");
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Ảnh (*.png, *.jpg, *.jpeg, *.gif) – tối đa 5 MB",
                FileTransferClient.AVATAR_EXTENSIONS.toArray(new String[0])
        ));
        if (chooser.showOpenDialog(mainFrame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        uploadAvatar(chooser.getSelectedFile());
    }

    private void uploadAvatar(File file) {
        ProfilePanel panel = mainFrame.getProfilePanel();
        panel.setAvatarUploading(true);

        new SwingWorker<UserDTO, Integer>() {
            private BufferedImage preview;

            @Override
            protected UserDTO doInBackground() throws Exception {
                FileTransferClient.validateAvatarFile(file);
                preview = ImageIO.read(file);
                if (preview == null) {
                    throw new IllegalArgumentException("Tệp được chọn không phải ảnh hợp lệ.");
                }
                return fileTransferClient.uploadAvatar(
                        file,
                        CurrentUser.getToken(),
                        (sent, total) -> publish(FileTransferClient.percent(sent, total))
                );
            }

            @Override
            protected void process(List<Integer> chunks) {
                if (!chunks.isEmpty()) {
                    panel.setAvatarUploadProgress(chunks.get(chunks.size() - 1));
                }
            }

            @Override
            protected void done() {
                panel.setAvatarUploading(false);
                try {
                    UserDTO updated = get();
                    avatarService.put(updated.getId(), updated.getAvatarUrl(), preview);
                    updateCurrentUser(updated);
                    mainFrame.showSuccess("Đã cập nhật ảnh đại diện.");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("Tải ảnh đại diện đã bị gián đoạn.");
                } catch (ExecutionException exception) {
                    showError(requestExceptionMessage(exception, "tải lên ảnh đại diện"));
                }
            }
        }.execute();
    }

    // ===== Hạ tầng gửi yêu cầu =====

    private <T> void executeListRequest(
            Callable<Response<List<T>>> request,
            Consumer<List<T>> onSuccess,
            String actionDescription,
            Consumer<String> onError
    ) {
        executeRequest(
                request,
                data -> data == null
                        ? Collections.emptyList()
                        : new ArrayList<>(data),
                onSuccess,
                actionDescription,
                onError
        );
    }

    private <T> void executeEntityRequest(
            Callable<Response<T>> request,
            Consumer<T> onSuccess,
            String actionDescription
    ) {
        executeEntityRequest(
                request,
                onSuccess,
                actionDescription,
                this::showError
        );
    }

    private <T> void executeEntityRequest(
            Callable<Response<T>> request,
            Consumer<T> onSuccess,
            String actionDescription,
            Consumer<String> onError
    ) {
        executeRequest(
                request,
                Function.identity(),
                onSuccess,
                actionDescription,
                onError
        );
    }

    private <T> void executeRequest(
            Callable<Response<T>> request,
            Function<T, T> dataNormalizer,
            Consumer<T> onSuccess,
            String actionDescription,
            Consumer<String> onError
    ) {
        SwingWorker<Response<T>, Void> worker =
                new SwingWorker<>() {
                    @Override
                    protected Response<T> doInBackground()
                            throws Exception {
                        synchronized (serviceLock) {
                            return request.call();
                        }
                    }

                    @Override
                    protected void done() {
                        handleCompletedRequest(
                                this,
                                dataNormalizer,
                                onSuccess,
                                actionDescription,
                                onError
                        );
                    }
                };

        worker.execute();
    }

    private <T> void handleCompletedRequest(
            SwingWorker<Response<T>, Void> worker,
            Function<T, T> dataNormalizer,
            Consumer<T> onSuccess,
            String actionDescription,
            Consumer<String> onError
    ) {
        try {
            Response<T> response = worker.get();

            if (response == null) {
                onError.accept(
                        "Server không trả về phản hồi khi "
                                + actionDescription
                                + "."
                );
                return;
            }

            if (!response.isSuccess()) {
                onError.accept(
                        responseMessage(response, actionDescription)
                );
                return;
            }

            T data = dataNormalizer.apply(response.getData());
            if (data == null) {
                onError.accept(
                        "Server không trả về dữ liệu khi "
                                + actionDescription
                                + "."
                );
                return;
            }

            onSuccess.accept(data);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            onError.accept(
                    "Yêu cầu đã bị gián đoạn khi "
                            + actionDescription
                            + "."
            );
        } catch (ExecutionException exception) {
            onError.accept(
                    requestExceptionMessage(
                            exception,
                            actionDescription
                    )
            );
        } catch (RuntimeException exception) {
            onError.accept(
                    requestExceptionMessage(
                            exception,
                            actionDescription
                    )
            );
        }
    }

    private boolean validatePostId(long postId) {
        return validatePostId(postId, this::showError);
    }

    private boolean validatePostId(
            long postId,
            Consumer<String> onError
    ) {
        if (postId > 0) {
            return true;
        }

        onError.accept("Mã bài viết phải lớn hơn 0.");
        return false;
    }

    private boolean validateCreateComment(
            CreateCommentDTO createCommentDTO,
            Consumer<String> onError
    ) {
        if (createCommentDTO == null) {
            onError.accept("Thông tin bình luận không được null.");
            return false;
        }
        if (!validatePostId(createCommentDTO.getPostId(), onError)) {
            return false;
        }
        if (createCommentDTO.getContent() == null
                || createCommentDTO.getContent().isBlank()) {
            onError.accept(
                    "Nội dung bình luận không được để trống."
            );
            return false;
        }

        return true;
    }

    private boolean validateCallback(Consumer<?> callback) {
        return validateCallback(callback, this::showError);
    }

    private boolean validateCallback(
            Consumer<?> callback,
            Consumer<String> onError
    ) {
        if (callback != null) {
            return true;
        }

        onError.accept("Callback nhận kết quả không được null.");
        return false;
    }

    private Consumer<String> safeErrorHandler(
            Consumer<String> onError
    ) {
        return onError == null ? this::showError : onError;
    }

    private String responseMessage(
            Response<?> response,
            String actionDescription
    ) {
        String message = response.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }
        return "Không thể " + actionDescription + ".";
    }

    private String requestExceptionMessage(
            Throwable throwable,
            String actionDescription
    ) {
        String detail = detailMessage(throwable);

        // Lỗi truyền tệp đã có thông điệp đầy đủ ("Không thể tải lên ...").
        if (detail.startsWith("Không thể")) {
            return detail;
        }
        return "Không thể "
                + actionDescription
                + ": "
                + detail;
    }

    /**
     * Thông điệp đầu tiên có nội dung, tính từ lỗi thật sự (bỏ lớp ExecutionException).
     * Không lấy lỗi gốc sâu nhất vì FileTransferClient bọc lỗi socket bằng thông điệp dễ hiểu.
     */
    private String detailMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current instanceof ExecutionException && current.getCause() != null) {
            current = current.getCause();
        }
        Throwable first = current;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && !message.isBlank()) {
                return message;
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return first.getClass().getSimpleName();
    }

    private void runOnEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    private void showError(String message) {
        runOnEdt(() -> JOptionPane.showMessageDialog(
                mainFrame,
                message,
                "Lỗi",
                JOptionPane.ERROR_MESSAGE
        ));
    }
}
