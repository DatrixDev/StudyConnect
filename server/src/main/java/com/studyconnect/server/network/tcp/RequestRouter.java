package com.studyconnect.server.network.tcp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.model.dao.CommentDAO;
import com.studyconnect.server.model.dao.NotificationDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.model.dao.PostDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.network.udp.VideoRelayServer;
import com.studyconnect.server.service.*;

import java.io.IOException;
import java.net.InetAddress;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

public class RequestRouter {
    private static final int CALL_HISTORY_LIMIT = 50;

    private final AuthService authService;
    private final PostService postService;
    private final CommentService commentService;
    private final MessageService messageService;
    private final UserService userService;
    private final NotificationService notificationService;
    private final CallService callService;
    private final AudioRelayServer audioRelayServer;
    private final VideoRelayServer videoRelayServer;
    private final RequestStatistics statistics;
    private final boolean recordLastSeen;

    private final SessionManager sessionManager;
    private final ClientConnectionManager connectionManager;
    private final UserDAO userDAO;
    private final CommentDAO commentDAO = new CommentDAO();
    private final CallHistoryDAO callHistoryDAO = new CallHistoryDAO();
    private final Consumer<PostDTO> postCreatedListener;

    private final NexoraRagService nexoraRagService
            = new NexoraRagService();
    private final PostAttachmentDAO postAttachmentDAO
            = new PostAttachmentDAO();

    /**
     * Bộ khởi tạo rút gọn (dùng trong kiểm thử): không có relay video,
     * không ghi lịch sử cuộc gọi và không cập nhật last_seen khi user offline.
     */
    public RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer
    ) {
        this(connectionManager, postCreatedListener, audioRelayServer, null,
                new CallService(connectionManager), new RequestStatistics(), false);
    }

    public RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer,
            VideoRelayServer videoRelayServer,
            CallService callService,
            RequestStatistics statistics
    ) {
        this(connectionManager, postCreatedListener, audioRelayServer, videoRelayServer,
                callService, statistics, true);
    }

    private RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer,
            VideoRelayServer videoRelayServer,
            CallService callService,
            RequestStatistics statistics,
            boolean recordLastSeen
    ) {
        this.authService = new AuthService();
        this.postService = new PostService();
        this.commentService = new CommentService();
        this.messageService = new MessageService();
        this.userService = new UserService();
        this.notificationService = new NotificationService(new NotificationDAO(), this::pushNotification);
        this.userDAO = new UserDAO();
        this.sessionManager = SessionManager.getInstance();
        this.connectionManager = Objects.requireNonNull(
                connectionManager,
                "connectionManager"
        );
        this.audioRelayServer = Objects.requireNonNull(
                audioRelayServer,"audioRelayServer"
        );
        this.videoRelayServer = videoRelayServer;
        this.callService = Objects.requireNonNull(callService, "callService");
        this.statistics = Objects.requireNonNull(statistics, "statistics");
        this.recordLastSeen = recordLastSeen;
        this.postCreatedListener = postCreatedListener;
        this.callService.setAutoEndListener(this::handleCallAutoEnded);
        this.callService.setMediaActivity(this::lastMediaPacketAt);
        this.connectionManager.setPresenceChangedListener(this::pushOnlineUsers);
        this.connectionManager.setUserDisconnectedListener(this::handleUserOffline);
    }

    private void pushOnlineUsers() {
        try {
            List<UserDTO> onlineUsers = hideEmails(userDAO.findByIds(connectionManager.getOnlineUserIds()), -1);
            long timestamp = System.currentTimeMillis();
            OnlineUsersEventDTO eventData = new OnlineUsersEventDTO(onlineUsers, timestamp);
            ServerEvent<String> event = new ServerEvent<>(ServerEventType.ONLINE_USERS_UPDATED, JsonUtils.toJson(eventData));
            event.setTimestamp(timestamp);

            connectionManager.broadcastAuthenticated(event, null);
            System.out.println(
                    "[PRESENCE] Đã push "
                            + onlineUsers.size()
                            + " người dùng online"
            );
        } catch (SQLException e) {
            System.err.println("Không thể lấy danh sách online: " + e.getMessage());
        }
    }

    private void handleUserOffline(long userId) {
        CallDTO call = callService.disconnectUser(userId);
        if (call != null) {
            releaseRelays(call);
            pushCallUpdate(call, true);
            notifyMissedCall(call, userId);
        }
        if (!recordLastSeen) return;
        try {
            userDAO.updateLastSeen(userId);
        } catch (SQLException exception) {
            System.err.println("Không thể cập nhật last_seen của user " + userId + ": " + exception.getMessage());
        }
    }

    public Response<String> route(
            Request<String> request,
            ClientHandler sourceConnection
    ) {
        long startedAt = System.nanoTime();
        Response<String> response = dispatch(request, sourceConnection);
        if (request != null && request.getAction() != null) {
            String token = request.getToken();
            statistics.record(
                    request.getAction(),
                    token == null ? null : sessionManager.getUserId(token),
                    response.getStatusCode(),
                    (System.nanoTime() - startedAt) / 1_000_000
            );
        }
        return response;
    }

    private Response<String> dispatch(
            Request<String> request,
            ClientHandler sourceConnection
    ) {
        if (request == null) {
            return Response.error(
                    null,
                    StatusCode.BAD_REQUEST,
                    "Request không được null"
            );
        }
        if (request.getAction() == null) {
            return Response.error(
                    request.getRequestId(),
                    StatusCode.BAD_REQUEST,
                    "Action không được null"
            );
        }

        try {
            return switch (request.getAction()) {
                case PING -> handlePing(request, sourceConnection);
                case REGISTER -> authenticateResponse(handleRegister(request), sourceConnection);
                case LOGIN -> authenticateResponse(handleLogin(request), sourceConnection);
                case LOGOUT -> handleLogout(
                        request,
                        sourceConnection
                );
                case RESUME_SESSION -> handleResumeSession(request, sourceConnection);
                case GET_PROFILE -> handleGetProfile(request, sourceConnection);
                case UPDATE_PROFILE -> handleUpdateProfile(request, sourceConnection);
                case CHANGE_PASSWORD -> handleChangePassword(request, sourceConnection);
                case SEARCH_USERS -> handleSearchUsers(request, sourceConnection);
                case GET_ONLINE_USERS -> handleGetOnlineUsers(request, sourceConnection);
                case FOLLOW_USER -> handleFollow(request, sourceConnection, true);
                case UNFOLLOW_USER -> handleFollow(request, sourceConnection, false);
                case GET_FOLLOWERS -> handleFollowList(request, sourceConnection, true);
                case GET_FOLLOWING -> handleFollowList(request, sourceConnection, false);
                case CREATE_POST -> handleCreatePost(
                        request,
                        sourceConnection
                );
                case GET_POSTS -> handleGetPosts(
                        request,
                        sourceConnection
                );
                case GET_USER_POSTS -> handleGetUserPosts(request, sourceConnection);
                case GET_POST_DETAIL -> handleGetPostDetail(
                        request,
                        sourceConnection
                );
                case UPDATE_POST -> handleUpdatePost(request, sourceConnection);
                case DELETE_POST -> handleDeletePost(request, sourceConnection);
                case LIKE_POST -> handlePostLike(
                        request,
                        sourceConnection,
                        true
                );
                case UNLIKE_POST -> handlePostLike(
                        request,
                        sourceConnection,
                        false
                );
                case CREATE_COMMENT -> handleCreateComment(
                        request,
                        sourceConnection
                );
                case GET_COMMENTS -> handleGetComments(
                        request,
                        sourceConnection
                );
                case DELETE_COMMENT -> handleDeleteComment(request, sourceConnection);
                case SEND_MESSAGE -> handleSendMessage(request, sourceConnection);
                case GET_MESSAGES, GET_MESSAGE_HISTORY -> handleGetMessages(request, sourceConnection);
                case GET_CONVERSATIONS -> handleGetConversations(request, sourceConnection);
                case MARK_MESSAGES_READ, MARK_MESSAGE_READ -> handleMarkMessagesRead(request, sourceConnection);
                case GET_NOTIFICATIONS -> handleGetNotifications(request, sourceConnection);
                case MARK_NOTIFICATIONS_READ -> handleMarkNotificationsRead(request, sourceConnection);


                case REQUEST_CALL -> handleRequestCall(request, sourceConnection);
                case ACCEPT_CALL -> handleCallDecision(request,sourceConnection,"ACCEPT");
                case REJECT_CALL -> handleCallDecision(request,sourceConnection,"REJECT");
                case END_CALL -> handleCallDecision(request,sourceConnection,"END");
                case GET_CALL_HISTORY -> handleGetCallHistory(request, sourceConnection);


                case AI_RAG_QUERY -> handleAiRagQuery(request,sourceConnection);
                default -> Response.error(
                        request.getRequestId(),
                        StatusCode.BAD_REQUEST,
                        "Server chưa hỗ trợ hành động: "
                                + request.getAction()
                );
            };
        } catch (SecurityException exception) {
            return Response.error(
                    request.getRequestId(),
                    isPermissionDenied(request) ? StatusCode.FORBIDDEN : StatusCode.UNAUTHORIZED,
                    exception.getMessage()
            );
        } catch (NoSuchElementException exception) {
            return Response.error(
                    request.getRequestId(),
                    StatusCode.NOT_FOUND,
                    exception.getMessage()
            );
        } catch (IllegalStateException exception) {
            return Response.error(
                    request.getRequestId(),
                    StatusCode.CONFLICT,
                    exception.getMessage()
            );
        } catch (IllegalArgumentException exception) {
            return Response.error(
                    request.getRequestId(),
                    StatusCode.BAD_REQUEST,
                    exception.getMessage()
            );
        } catch (SQLException exception) {
            System.err.println("[ERROR] Lỗi CSDL khi xử lý " + request.getAction() + ": " + exception.getMessage());
            return Response.error(
                    request.getRequestId(),
                    StatusCode.SERVER_ERROR,
                    "Lỗi truy cập cơ sở dữ liệu"
            );
        } catch (RuntimeException exception) {
            exception.printStackTrace();
            return Response.error(
                    request.getRequestId(),
                    StatusCode.BAD_REQUEST,
                    "Dữ liệu gửi lên không hợp lệ"
            );
        }catch (IOException exception) {
            System.err.println("[NEXORA][SERVER] ERROR requestId="
                    + request.getRequestId() + " " + exception.getMessage());

            return Response.error(
                    request.getRequestId(),
                    StatusCode.SERVER_ERROR,
                    "Không thể kết nối NEXORA AI: " + exception.getMessage());
        }
    }

    /**
     * Phiên vẫn hợp lệ nhưng bị từ chối quyền (không phải chủ bài viết, không thuộc cuộc gọi...)
     * thì trả FORBIDDEN để Client không nhầm là hết phiên. Giữ nguyên mã trả về của AI.
     */
    private boolean isPermissionDenied(Request<String> request) {
        if (request.getAction() == ActionType.AI_RAG_QUERY) return false;
        String token = request.getToken();
        return token != null && sessionManager.getUserId(token) != null;
    }

    /** PING có token dùng làm heartbeat: kiểm tra phiên để Client phát hiện phiên hết hạn. */
    private Response<String> handlePing(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        if (request.getToken() != null && !request.getToken().isBlank()) {
            requireUserId(request, sourceConnection);
        }
        return Response.success(
                request.getRequestId(),
                "Server đang hoạt động",
                "PONG"
        );
    }

    private Response<String> handleRegister(
            Request<String> request
    ) {
        requireData(request);
        RegisterDTO registerDTO = JsonUtils.fromJson(
                request.getData(),
                RegisterDTO.class
        );
        return authService.register(
                request.getRequestId(),
                registerDTO
        );
    }

    private Response<String> handleLogin(
            Request<String> request
    ) {
        requireData(request);
        LoginDTO loginDTO = JsonUtils.fromJson(
                request.getData(),
                LoginDTO.class
        );
        return authService.login(
                request.getRequestId(),
                loginDTO
        );
    }

    private Response<String> handleLogout(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        requireUserId(request, sourceConnection);
        sessionManager.removeSession(request.getToken());
        connectionManager.unauthenticate(sourceConnection);
        connectionManager.disconnectExpiredSessions();
        return Response.success(
                request.getRequestId(),
                "Đăng xuất thành công",
                null
        );
    }

    /** Client kết nối lại sau khi mất mạng: gắn lại token còn hạn vào kết nối mới. */
    private Response<String> handleResumeSession(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        UserDTO user = userDAO.findById(userId)
                .orElseThrow(() -> new SecurityException("Tài khoản không còn tồn tại"));
        user.setOnline(true);
        return Response.success(
                request.getRequestId(),
                "Đã khôi phục phiên đăng nhập",
                JsonUtils.toJson(new AuthResponseDTO(request.getToken(), user))
        );
    }

    private Response<String> handleGetProfile(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long viewerId = requireUserId(request, sourceConnection);
        long userId = optionalId(request, viewerId);
        UserProfileDTO profile = userService.getProfile(userId, viewerId);
        profile.getUser().setOnline(connectionManager.getOnlineUserIds().contains(userId));
        hideEmails(List.of(profile.getUser()), viewerId);
        return Response.success(
                request.getRequestId(),
                "Lấy hồ sơ thành công",
                JsonUtils.toJson(profile)
        );
    }

    private Response<String> handleUpdateProfile(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireData(request);
        UpdateProfileDTO command = JsonUtils.fromJson(request.getData(), UpdateProfileDTO.class);
        UserDTO user = userService.updateProfile(userId, command);
        user.setOnline(true);
        // Danh sách online chứa họ tên: đẩy lại để các Client khác thấy tên mới.
        pushOnlineUsers();
        return Response.success(
                request.getRequestId(),
                "Đã cập nhật hồ sơ",
                JsonUtils.toJson(user)
        );
    }

    private Response<String> handleChangePassword(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireData(request);
        ChangePasswordDTO command = JsonUtils.fromJson(request.getData(), ChangePasswordDTO.class);
        userService.changePassword(userId, request.getToken(), command);
        connectionManager.revokeConnections(userId, request.getToken(),
                "Mật khẩu đã được đổi trên thiết bị khác. Vui lòng đăng nhập lại.");
        System.out.println("[AUTH] User " + userId + " đã đổi mật khẩu, các phiên khác đã bị thu hồi");
        return Response.success(
                request.getRequestId(),
                "Đã đổi mật khẩu",
                null
        );
    }

    private Response<String> handleSearchUsers(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        String query = hasData(request) ? JsonUtils.fromJson(request.getData(), String.class) : "";
        List<UserDTO> users = hideEmails(userService.searchUsers(userId, query), userId);
        Set<Long> online = connectionManager.getOnlineUserIds();
        users.forEach(user -> user.setOnline(online.contains(user.getId())));
        return Response.success(
                request.getRequestId(),
                "Tìm kiếm người dùng thành công",
                JsonUtils.toJson(users)
        );
    }

    private Response<String> handleGetOnlineUsers(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long viewerId = requireUserId(request, sourceConnection);
        List<UserDTO> users = hideEmails(userDAO.findByIds(connectionManager.getOnlineUserIds()), viewerId);
        return Response.success(
                request.getRequestId(),
                "Lấy danh sách online thành công",
                JsonUtils.toJson(users)
        );
    }

    private Response<String> handleFollow(
            Request<String> request,
            ClientHandler sourceConnection,
            boolean follow
    ) throws SQLException {
        long followerId = requireUserId(request, sourceConnection);
        long followingId = requireId(request, "Mã người dùng không hợp lệ");
        FollowDTO result = userService.setFollowing(followerId, followingId, follow);
        if (result.getUpdatedAt() > 0) {
            ServerEvent<String> event = new ServerEvent<>(
                    ServerEventType.FOLLOW_UPDATED,
                    JsonUtils.toJson(result)
            );
            event.setTimestamp(result.getUpdatedAt());
            connectionManager.sendToUser(followingId, event);
            if (follow) {
                notificationService.notifyUser(followingId, followerId, NotificationService.FOLLOW,
                        "USER", String.valueOf(followerId), "đã bắt đầu theo dõi bạn");
            }
        }
        return Response.success(
                request.getRequestId(),
                follow ? "Đã theo dõi" : "Đã bỏ theo dõi",
                JsonUtils.toJson(result)
        );
    }

    private Response<String> handleFollowList(
            Request<String> request,
            ClientHandler sourceConnection,
            boolean followers
    ) throws SQLException {
        long viewerId = requireUserId(request, sourceConnection);
        long userId = optionalId(request, viewerId);
        List<UserDTO> users = hideEmails(followers
                ? userService.getFollowers(userId)
                : userService.getFollowing(userId), viewerId);
        Set<Long> online = connectionManager.getOnlineUserIds();
        users.forEach(user -> user.setOnline(online.contains(user.getId())));
        return Response.success(
                request.getRequestId(),
                followers ? "Lấy danh sách người theo dõi thành công" : "Lấy danh sách đang theo dõi thành công",
                JsonUtils.toJson(users)
        );
    }

    private Response<String> handleCreatePost(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long authorId = requireUserId(
                request,
                sourceConnection
        );
        requireData(request);

        CreatePostDTO createPostDTO = JsonUtils.fromJson(
                request.getData(),
                CreatePostDTO.class
        );

        PostDTO createdPost = postService.createPost(
                authorId,
                createPostDTO
        );

        long timestamp = System.currentTimeMillis();

        PostCreatedEventDTO eventData = new PostCreatedEventDTO(createdPost, timestamp);
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.POST_CREATED, JsonUtils.toJson(eventData));
        event.setTimestamp(timestamp);

        System.out.println(
                "[SERVER] Chuẩn bị push POST_CREATED, postId="
                        + createdPost.getId()
        );

        connectionManager.broadcastAuthenticated(event, sourceConnection);

        if (postCreatedListener != null) {
            postCreatedListener.accept(createdPost);
        }

        return Response.success(
                request.getRequestId(),
                "Đăng bài thành công",
                JsonUtils.toJson(createdPost)
        );
    }

    private Response<String> handleGetPosts(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long viewerId = requireUserId(request, sourceConnection);
        List<PostDTO> posts;

        if (request.getData() == null
                || request.getData().isBlank()
                || "null".equals(request.getData())) {
            posts = postService.getAllPosts(viewerId);
        } else {
            String subject = JsonUtils.fromJson(
                    request.getData(),
                    String.class
            );
            posts = subject == null || subject.isBlank()
                    ? postService.getAllPosts(viewerId)
                    : postService.getPostsBySubject(subject, viewerId);
        }

        return Response.success(
                request.getRequestId(),
                "Lấy danh sách bài viết thành công",
                JsonUtils.toJson(posts)
        );
    }

    private Response<String> handleGetUserPosts(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long viewerId = requireUserId(request, sourceConnection);
        long authorId = optionalId(request, viewerId);
        return Response.success(
                request.getRequestId(),
                "Lấy bài viết của người dùng thành công",
                JsonUtils.toJson(postService.getPostsByAuthor(authorId, viewerId))
        );
    }

    private Response<String> handleGetPostDetail(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long viewerId = requireUserId(request, sourceConnection);
        requireData(request);
        Long postId = JsonUtils.fromJson(
                request.getData(),
                Long.class
        );
        if (postId == null || postId <= 0) {
            throw new IllegalArgumentException(
                    "Mã bài viết không hợp lệ"
            );
        }
        PostDTO post = postService.getPostById(postId, viewerId);
        return Response.success(
                request.getRequestId(),
                "Lấy chi tiết bài viết thành công",
                JsonUtils.toJson(post)
        );
    }

    private Response<String> handleUpdatePost(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireData(request);
        UpdatePostDTO command = JsonUtils.fromJson(request.getData(), UpdatePostDTO.class);
        PostDTO post = postService.updatePost(userId, userDAO.isAdmin(userId), command);
        // Client chỉ lấy tiêu đề/nội dung/chủ đề từ sự kiện, giữ trạng thái "đã thích" của riêng mình.
        broadcastPostUpdated(post, sourceConnection);
        return Response.success(
                request.getRequestId(),
                "Đã cập nhật bài viết",
                JsonUtils.toJson(post)
        );
    }

    private Response<String> handleDeletePost(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        long postId = requireId(request, "Mã bài viết không hợp lệ");
        postService.deletePost(userId, userDAO.isAdmin(userId), postId);
        broadcastPostRemoved(postId, "DELETED", sourceConnection);
        return Response.success(
                request.getRequestId(),
                "Đã xóa bài viết",
                JsonUtils.toJson(postId)
        );
    }

    private Response<String> handlePostLike(
            Request<String> request,
            ClientHandler sourceConnection,
            boolean liked
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireData(request);
        Long postId = JsonUtils.fromJson(request.getData(), Long.class);
        if (postId == null || postId <= 0) {
            throw new IllegalArgumentException("Mã bài viết không hợp lệ");
        }

        PostLikeDTO result = liked
                ? postService.likePost(userId, postId)
                : postService.unlikePost(userId, postId);
        ServerEvent<String> event = new ServerEvent<>(
                ServerEventType.POST_LIKE_UPDATED,
                JsonUtils.toJson(result)
        );
        event.setTimestamp(result.getUpdatedAt());
        connectionManager.broadcastAuthenticated(event, sourceConnection);
        if (liked) notifyPostAuthor(postId, userId);

        return Response.success(
                request.getRequestId(),
                liked ? "Đã thích bài viết" : "Đã bỏ thích bài viết",
                JsonUtils.toJson(result)
        );
    }

    private void notifyPostAuthor(long postId, long userId) throws SQLException {
        PostDAO.PostOwnership post = postService.findOwnership(postId);
        if (post != null) {
            notificationService.notifyUser(post.authorId(), userId, NotificationService.LIKE,
                    "POST", String.valueOf(postId), "đã thích bài viết “" + post.title() + "”");
        }
    }

    private Response<String> handleCreateComment(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long authorId = requireUserId(
                request,
                sourceConnection
        );
        requireData(request);

        CreateCommentDTO createCommentDTO = JsonUtils.fromJson(
                request.getData(),
                CreateCommentDTO.class
        );
        CommentDTO createdComment =
                commentService.createComment(
                        authorId,
                        createCommentDTO
                );

        broadcastCommentCreated(createdComment, sourceConnection);
        notifyCommentCreated(createdComment);

        return Response.success(
                request.getRequestId(),
                "Bình luận thành công",
                JsonUtils.toJson(createdComment)
        );
    }

    private void notifyCommentCreated(CommentDTO comment) throws SQLException {
        long postId = comment.getPostId();
        String reference = String.valueOf(postId);
        PostDAO.PostOwnership post = postService.findOwnership(postId);
        Long parentId = comment.getParentCommentId();
        Long parentAuthorId = null;
        if (parentId != null && parentId > 0) {
            parentAuthorId = commentDAO.findOwnership(parentId).map(CommentDAO.CommentOwnership::authorId).orElse(null);
            if (parentAuthorId != null) {
                notificationService.notifyUser(parentAuthorId, comment.getAuthorId(), NotificationService.REPLY,
                        "POST", reference, "đã trả lời bình luận của bạn");
            }
        }
        if (post != null && !Objects.equals(parentAuthorId, post.authorId())) {
            notificationService.notifyUser(post.authorId(), comment.getAuthorId(), NotificationService.COMMENT,
                    "POST", reference, "đã bình luận bài viết “" + post.title() + "”");
        }
    }

    private Response<String> handleGetComments(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        requireUserId(request, sourceConnection);
        requireData(request);
        Long postId = JsonUtils.fromJson(
                request.getData(),
                Long.class
        );
        if (postId == null || postId <= 0) {
            throw new IllegalArgumentException(
                    "Mã bài viết không hợp lệ"
            );
        }
        List<CommentDTO> comments =
                commentService.getCommentsByPostId(postId);
        return Response.success(
                request.getRequestId(),
                "Lấy danh sách bình luận thành công",
                JsonUtils.toJson(comments)
        );
    }

    private Response<String> handleDeleteComment(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        long commentId = requireId(request, "Mã bình luận không hợp lệ");
        CommentDAO.CommentOwnership comment = commentService.deleteComment(userId, userDAO.isAdmin(userId), commentId);
        ContentRemovedEventDTO removed = broadcastCommentRemoved(comment, "DELETED", sourceConnection);
        return Response.success(
                request.getRequestId(),
                "Đã xóa bình luận",
                JsonUtils.toJson(removed)
        );
    }

    private Response<String> handleSendMessage(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long senderId = requireUserId(request, sourceConnection);
        requireData(request);
        SendMessageDTO command = JsonUtils.fromJson(
                request.getData(), SendMessageDTO.class);
        MessageDTO message = messageService.relayMessage(senderId, command);

        ServerEvent<String> event = new ServerEvent<>(
                ServerEventType.MESSAGE_RECEIVED,
                JsonUtils.toJson(message)
        );
        event.setTimestamp(message.getCreatedAt());
        boolean delivered = connectionManager.sendToUser(message.getReceiverId(), event);
        if (delivered && message.getStatus() == MessageStatus.SENT) {
            message = messageService.markDelivered(message.getClientMessageId());
            pushMessageStatus(senderId, message);
        }

        return Response.success(
                request.getRequestId(),
                "Gửi tin nhắn thành công",
                JsonUtils.toJson(message)
        );
    }


    private Response<String> handleGetMessages(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long currentUserId = requireUserId(request, sourceConnection);
        requireData(request);
        GetMessagesDTO query = JsonUtils.fromJson(
                request.getData(), GetMessagesDTO.class);
        List<MessageDTO> messages = messageService.getMessages(currentUserId, query);
        for (int index = 0; index < messages.size(); index++) {
            MessageDTO message = messages.get(index);
            if (message.getReceiverId() == currentUserId
                    && message.getStatus() == MessageStatus.SENT) {
                MessageDTO delivered = messageService.markDelivered(
                        message.getClientMessageId());
                messages.set(index, delivered);
                pushMessageStatus(delivered.getSenderId(), delivered);
            }
        }
        return Response.success(
                request.getRequestId(),
                "Lấy lịch sử tin nhắn thành công",
                JsonUtils.toJson(messages)
        );
    }

    private Response<String> handleGetConversations(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long currentUserId = requireUserId(request, sourceConnection);
        List<ConversationDTO> conversations = messageService.getConversations(
                currentUserId, connectionManager.getOnlineUserIds());
        return Response.success(
                request.getRequestId(),
                "Lấy danh sách hội thoại thành công",
                JsonUtils.toJson(conversations)
        );
    }

    private Response<String> handleMarkMessagesRead(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long currentUserId = requireUserId(request, sourceConnection);
        requireData(request);
        MarkMessagesReadDTO command = JsonUtils.fromJson(
                request.getData(), MarkMessagesReadDTO.class);
        if (command == null) {
            throw new IllegalArgumentException("Dữ liệu đánh dấu đã đọc không hợp lệ");
        }
        MessageReadEventDTO receipt = messageService.markMessagesRead(
                currentUserId, command.getOtherUserId());
        if (!receipt.getMessageIds().isEmpty()) {
            ServerEvent<String> event = new ServerEvent<>(
                    ServerEventType.MESSAGE_READ,
                    JsonUtils.toJson(receipt)
            );
            event.setTimestamp(receipt.getReadAt());
            connectionManager.sendToUser(command.getOtherUserId(), event);
        }
        return Response.success(
                request.getRequestId(),
                "Đã đánh dấu tin nhắn là đã đọc",
                JsonUtils.toJson(receipt)
        );
    }

    private void pushMessageStatus(long senderId, MessageDTO message) {
        ServerEvent<String> event = new ServerEvent<>(
                ServerEventType.MESSAGE_STATUS_UPDATED,
                JsonUtils.toJson(message)
        );
        event.setTimestamp(System.currentTimeMillis());
        connectionManager.sendToUser(senderId, event);
    }

    private Response<String> handleGetNotifications(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        return Response.success(
                request.getRequestId(),
                "Lấy thông báo thành công",
                JsonUtils.toJson(notificationService.getNotifications(userId))
        );
    }

    private Response<String> handleMarkNotificationsRead(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        MarkNotificationsReadDTO command = hasData(request)
                ? JsonUtils.fromJson(request.getData(), MarkNotificationsReadDTO.class)
                : new MarkNotificationsReadDTO();
        List<Long> ids = command == null || command.getNotificationIds() == null
                ? List.of()
                : command.getNotificationIds();
        return Response.success(
                request.getRequestId(),
                "Đã đánh dấu thông báo là đã đọc",
                JsonUtils.toJson(notificationService.markRead(userId, ids))
        );
    }

    private void pushNotification(NotificationDTO notification) {
        ServerEvent<String> event = new ServerEvent<>(
                ServerEventType.NOTIFICATION_CREATED,
                JsonUtils.toJson(notification)
        );
        event.setTimestamp(notification.getCreatedAt());
        connectionManager.sendToUser(notification.getUserId(), event);
    }

    private Response<String> handleAiRagQuery(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws IOException, SQLException {

        long userId = requireUserId(request, sourceConnection);
        requireData(request);

        JsonObject payload =
                JsonParser.parseString(request.getData())
                        .getAsJsonObject();

        if (!payload.has("question")
                || payload.get("question").isJsonNull()) {
            throw new IllegalArgumentException("Thiếu câu hỏi AI");
        }

        String question = payload.get("question")
                .getAsString()
                .trim();

        if (question.isEmpty()) {
            throw new IllegalArgumentException(
                    "Câu hỏi AI không được để trống"
            );
        }
        Long attachmentId = null;

        if (payload.has("attachmentId")
                && !payload.get("attachmentId").isJsonNull()) {

            try {
                attachmentId = payload.get("attachmentId")
                        .getAsLong();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(
                        "attachmentId không hợp lệ"
                );
            }

            if (attachmentId <= 0) {
                throw new IllegalArgumentException(
                        "attachmentId phải lớn hơn 0"
                );
            }
            if (!postAttachmentDAO.canUserAccessAttachment(
                    attachmentId, userId)) {
                throw new SecurityException(
                        "Bạn không có quyền truy cập tài liệu này"
                );
            }
            if (!postAttachmentDAO.isVisibleDocument(attachmentId)) {
                throw new IllegalArgumentException(
                        "Tài liệu không phải PDF hợp lệ hoặc đã bị ẩn"
                );
            }
        }
        String answer = nexoraRagService.ask(
                question,
                request.getToken(),
                attachmentId
        );
        JsonObject result = new JsonObject();
        result.addProperty("answer", answer);

        return Response.success(
                request.getRequestId(),
                "NEXORA AI đã trả lời",
                result.toString()
        );
    }

    private long requireUserId(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        String token = request.getToken();
        if (token == null || token.isBlank()) {
            throw new SecurityException(
                    "Bạn chưa đăng nhập"
            );
        }

        long userId = authService.requireActiveUser(token);

        connectionManager.authenticate(
                sourceConnection,
                userId,
                token
        );
        return userId;
    }

    private void requireData(Request<String> request) {
        if (!hasData(request)) {
            throw new IllegalArgumentException(
                    "Dữ liệu request không được để trống"
            );
        }
    }

    private boolean hasData(Request<String> request) {
        return request.getData() != null
                && !request.getData().isBlank()
                && !"null".equals(request.getData());
    }

    private long requireId(Request<String> request, String message) {
        requireData(request);
        Long id = JsonUtils.fromJson(request.getData(), Long.class);
        if (id == null || id <= 0) throw new IllegalArgumentException(message);
        return id;
    }

    /** Mã người dùng trong data; không gửi thì dùng chính người đang đăng nhập. */
    private long optionalId(Request<String> request, long defaultId) {
        return hasData(request) ? requireId(request, "Mã người dùng không hợp lệ") : defaultId;
    }


    private Response<String> handleRequestCall(Request<String> request, ClientHandler sourceConnection) throws SQLException {
        long callerId = requireUserId(request, sourceConnection);
        requireData(request);
        CallRequestDTO command = JsonUtils.fromJson(
                request.getData(),
                CallRequestDTO.class
        );
        CallDTO call = callService.requestCall(callerId,command);
        try {
            call = callService.setParticipantNames(call.getCallId(),
                    displayName(call.getCallerId()), displayName(call.getCalleeId()));
        } catch (SQLException | RuntimeException exception) {
            // Không để cuộc gọi treo ở RINGING (cả hai bị coi là bận tới khi hết 45 giây).
            try {
                callService.endCall(callerId, call.getCallId());
            } catch (RuntimeException ignored) {
                // Cuộc gọi đã kết thúc bởi luồng khác.
            }
            throw exception;
        }
        pushCallUpdate(call,false);
        return Response.success(
                request.getRequestId(),
                "Đã gửi yêu cầu cuộc gọi",
                JsonUtils.toJson(withPorts(call))
        );
    }

    private Response<String> handleCallDecision(Request<String> request,ClientHandler sourceConnection,String decision) throws SQLException {
        long userId = requireUserId(request,sourceConnection);
        requireData(request);

        CallDecisionDTO command = JsonUtils.fromJson(
                request.getData(),
                CallDecisionDTO.class
        );

        if(command == null || command.getCallId() == null || command.getCallId().isBlank()) {
            throw new IllegalArgumentException(
                    "Mã cuộc gọi không hợp lệ"
            );
        }
        CallDTO call = switch (decision) {
            case "ACCEPT" -> callService.acceptCall(userId,command.getCallId());
            case "REJECT" -> callService.rejectCall(userId,command.getCallId());
            case "END"    -> callService.endCall(userId,command.getCallId());
            default -> throw new IllegalArgumentException(
                    "Thao tác cuộc gọi không hợp lệ"
            );
        };
        if("ACCEPT".equals(decision)){
            registerRelays(call);
        }
        else {
            releaseRelays(call);
            notifyMissedCall(call, userId);
        }
        pushCallUpdate(call,true);
        String message = switch (decision){
            case "ACCEPT" -> "Đã chấp nhận cuộc gọi";
            case "REJECT" -> "Đã từ chối cuộc gọi";
            case "END"    -> "Đã kết thúc cuộc gọi";
            default -> "Đã cập nhật cuộc gọi";
        };
        return Response.success(
                request.getRequestId(),
                message,
                JsonUtils.toJson(withPorts(call))
        );
    }

    private Response<String> handleGetCallHistory(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        return Response.success(
                request.getRequestId(),
                "Lấy lịch sử cuộc gọi thành công",
                JsonUtils.toJson(callHistoryDAO.findByUser(userId, CALL_HISTORY_LIMIT))
        );
    }

    private void pushCallUpdate(
            CallDTO call,
            boolean notifyCaller
    ){
        ServerEvent<String> event = new ServerEvent<>(
                ServerEventType.CALL_UPDATED,
                JsonUtils.toJson(withPorts(call))
        );

        event.setTimestamp(System.currentTimeMillis());

        if(notifyCaller) {
            connectionManager.sendToUser(
                    call.getCallerId(),
                    event
            );

        }
        connectionManager.sendToUser(
                call.getCalleeId(),
                event
        );
    }

    /** Cổng UDP thật của relay để Client không phải cấu hình cứng. */
    private CallDTO withPorts(CallDTO call) {
        call.setAudioPort(audioRelayServer.getSnapshot().port());
        call.setVideoPort(videoRelayServer == null ? 0 : videoRelayServer.getSnapshot().port());
        return call;
    }

    private void registerRelays(CallDTO call) {
        // Chỉ nhận gói UDP từ IP của các kết nối TCP đã xác thực của hai người trong cuộc gọi.
        Set<InetAddress> hosts = new HashSet<>(connectionManager.getUserHosts(call.getCallerId()));
        hosts.addAll(connectionManager.getUserHosts(call.getCalleeId()));
        audioRelayServer.registerCall(call.getCallId(), hosts);
        if (videoRelayServer != null && "VIDEO".equals(call.getType())) {
            videoRelayServer.registerCall(call.getCallId(), hosts);
        }
    }

    private void releaseRelays(CallDTO call) {
        audioRelayServer.removeCall(call.getCallId());
        if (videoRelayServer != null) videoRelayServer.removeCall(call.getCallId());
    }

    private long lastMediaPacketAt(String callId) {
        long audio = audioRelayServer.getLastPacketAt(callId);
        return videoRelayServer == null ? audio : Math.max(audio, videoRelayServer.getLastPacketAt(callId));
    }

    /** Server tự kết thúc cuộc gọi (không trả lời, mất media). */
    private void handleCallAutoEnded(CallDTO call) {
        releaseRelays(call);
        pushCallUpdate(call, true);
        notifyMissedCall(call, null);
    }

    /** Người nhận chưa bắt máy và không tự từ chối/ngắt thì được báo cuộc gọi nhỡ. */
    private void notifyMissedCall(CallDTO call, Long endedBy) {
        if (call.getAnsweredAt() > 0 || CallService.REJECTED.equals(call.getStatus())) return;
        if (endedBy != null && endedBy == call.getCalleeId()) return;
        notificationService.notifyUser(call.getCalleeId(), call.getCallerId(), NotificationService.MISSED_CALL,
                "CALL", call.getCallId(),
                "VIDEO".equals(call.getType()) ? "đã gọi video cho bạn (cuộc gọi nhỡ)" : "đã gọi cho bạn (cuộc gọi nhỡ)");
    }

    /** Email chỉ gửi cho chính chủ tài khoản; danh sách/hồ sơ gửi cho người khác bỏ email. */
    private static List<UserDTO> hideEmails(List<UserDTO> users, long viewerId) {
        for (UserDTO user : users) {
            if (user != null && user.getId() != viewerId) user.setEmail(null);
        }
        return users;
    }

    private String displayName(long userId) throws SQLException {
        return userDAO.findById(userId)
                .map(user -> user.getFullName() == null || user.getFullName().isBlank()
                        ? user.getUsername() : user.getFullName())
                .orElse("Người dùng #" + userId);
    }

    private Response<String> authenticateResponse(Response<String> response, ClientHandler connection) {
        if (response.isSuccess()) {
            AuthResponseDTO auth = JsonUtils.fromJson(response.getData(), AuthResponseDTO.class);
            connectionManager.authenticate(connection, auth.getUser().getId(), auth.getToken());
        }
        return response;
    }

    private void broadcastPostUpdated(PostDTO post, ClientHandler excluded) {
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.POST_UPDATED, JsonUtils.toJson(post));
        event.setTimestamp(System.currentTimeMillis());
        connectionManager.broadcastAuthenticated(event, excluded);
    }

    private void broadcastPostRemoved(long postId, String reason, ClientHandler excluded) {
        long timestamp = System.currentTimeMillis();
        ContentRemovedEventDTO removed = new ContentRemovedEventDTO(postId, null, 0, reason, timestamp);
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.POST_REMOVED, JsonUtils.toJson(removed));
        event.setTimestamp(timestamp);
        connectionManager.broadcastAuthenticated(event, excluded);
    }

    private void broadcastCommentCreated(CommentDTO comment, ClientHandler excluded) throws SQLException {
        int commentCount = commentService.countComments(comment.getPostId());
        long timestamp = System.currentTimeMillis();
        CommentCreatedEventDTO eventData =
                new CommentCreatedEventDTO(
                        comment.getPostId(),
                        comment,
                        commentCount,
                        timestamp
                );
        ServerEvent<String> event = new ServerEvent<>(
                ServerEventType.COMMENT_CREATED,
                JsonUtils.toJson(eventData)
        );
        event.setTimestamp(timestamp);
        connectionManager.broadcastAuthenticated(event, excluded);
    }

    private ContentRemovedEventDTO broadcastCommentRemoved(
            CommentDAO.CommentOwnership comment,
            String reason,
            ClientHandler excluded
    ) throws SQLException {
        long timestamp = System.currentTimeMillis();
        ContentRemovedEventDTO removed = new ContentRemovedEventDTO(comment.postId(), comment.commentId(),
                commentService.countComments(comment.postId()), reason, timestamp);
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.COMMENT_REMOVED, JsonUtils.toJson(removed));
        event.setTimestamp(timestamp);
        connectionManager.broadcastAuthenticated(event, excluded);
        return removed;
    }

    // ===== Thao tác quản trị (gọi từ giao diện Server khi Server đang chạy) =====

    /** Đổi trạng thái bài viết, đồng bộ tới các Client và báo cho tác giả. */
    public void moderatePost(long postId, String status) throws SQLException {
        PostDAO.PostOwnership previous = postService.moderatePost(postId, status);
        if (status.equals(previous.status())) return;
        if ("VISIBLE".equals(status)) {
            broadcastPostUpdated(postService.getPostById(postId, 0), null);
        } else {
            broadcastPostRemoved(postId, status, null);
        }
        notificationService.notifyUser(previous.authorId(), null, NotificationService.MODERATION,
                "POST", String.valueOf(postId),
                "Bài viết “" + previous.title() + "” " + moderationText(status));
        System.out.println("[ADMIN] Bài viết #" + postId + ": " + previous.status() + " -> " + status);
    }

    /** Đổi trạng thái bình luận, đồng bộ số bình luận tới các Client và báo cho tác giả. */
    public void moderateComment(long commentId, String status) throws SQLException {
        CommentDAO.CommentOwnership previous = commentService.moderateComment(commentId, status);
        if (status.equals(previous.status())) return;
        if ("VISIBLE".equals(status)) {
            broadcastCommentCreated(commentService.getCommentById(commentId), null);
        } else {
            broadcastCommentRemoved(previous, status, null);
        }
        notificationService.notifyUser(previous.authorId(), null, NotificationService.MODERATION,
                "POST", String.valueOf(previous.postId()),
                "Một bình luận của bạn " + moderationText(status));
        System.out.println("[ADMIN] Bình luận #" + commentId + ": " + previous.status() + " -> " + status);
    }

    private String moderationText(String status) {
        return switch (status) {
            case "VISIBLE" -> "đã được quản trị viên khôi phục";
            case "HIDDEN" -> "đã bị quản trị viên ẩn";
            default -> "đã bị quản trị viên xóa";
        };
    }

    public List<CallDTO> getActiveCalls() {
        List<CallDTO> calls = callService.getActiveCalls();
        calls.forEach(this::withPorts);
        return calls;
    }

    public CallDTO endCallByAdmin(String callId) {
        CallDTO call = callService.endCallByAdmin(callId);
        releaseRelays(call);
        pushCallUpdate(call, true);
        notifyMissedCall(call, null);
        System.out.println("[ADMIN] Đã kết thúc cuộc gọi " + callId);
        return call;
    }

    public RequestStatistics getStatistics() {
        return statistics;
    }
}
