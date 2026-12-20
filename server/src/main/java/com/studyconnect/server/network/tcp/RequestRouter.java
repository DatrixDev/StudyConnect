package com.studyconnect.server.network.tcp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.backup.MaintenanceMode;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.model.dao.CommentDAO;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.GroupCallHistoryDAO;
import com.studyconnect.server.model.dao.ModerationDAO;
import com.studyconnect.server.model.dao.DocumentStatsDAO;
import com.studyconnect.server.util.ServerConfig;
import com.studyconnect.server.model.dao.ModerationStore;
import com.studyconnect.server.model.dao.NotificationDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.model.dao.PostDAO;
import com.studyconnect.server.model.dao.StudyGroupDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.network.udp.GroupMediaRouter;
import com.studyconnect.server.network.udp.VideoRelayServer;
import com.studyconnect.server.security.ActionPermissions;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.service.*;

import java.io.IOException;
import java.net.InetAddress;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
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
    private final GroupChatService groupChatService;
    private final GroupCallService groupCallService;
    private final GroupMediaRouter groupMediaRouter;
    private final StudyGroupService studyGroupService;
    private final DocumentService documentService;
    private volatile ModerationService moderationService;
    private volatile ModerationStore moderationStore;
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

    private volatile PermissionService permissionService;
    private final AuditService auditService;
    /** Người gọi đã được xác minh ở bước kiểm tra quyền, để handler không truy vấn database lần nữa. */
    private final ThreadLocal<VerifiedCaller> verifiedCaller = new ThreadLocal<>();

    private record VerifiedCaller(String token, long userId) {
    }

    private final java.util.function.BiConsumer<Collection<Long>, String> permissionListener =
            this::pushPermissionsChanged;

    /** Phản hồi sẽ được gửi sau (câu hỏi AI chạy nền); ClientHandler không gửi đối tượng này. */
    public static final Response<String> DEFERRED = Response.success(null, "DEFERRED", null);
    static final String AI_SOURCE_POST_ATTACHMENT = "post_attachment";
    static final String AI_SOURCE_AI_ATTACHMENT = "ai_attachment";
    private static final int MAX_AI_QUESTION_LENGTH = 4000;
    private static final int MAX_AI_REQUESTS_PER_USER = 2;
    private static final int AI_QUEUE_CAPACITY = 32;
    private final AiRequestGrants aiGrants = AiRequestGrants.getDefault();
    private final java.util.concurrent.ConcurrentHashMap<Long, AtomicInteger> aiRequestsPerUser =
            new java.util.concurrent.ConcurrentHashMap<>();
    private java.util.concurrent.ExecutorService aiExecutor;
    private volatile AiBackend aiBackend = AiBackend.defaultBackend();
    /** Giai đoạn 4: hội thoại Nexora AI có lịch sử (null khi chạy không có database). */
    private volatile com.studyconnect.server.service.ai.AiChatService aiChatService;
    private volatile com.studyconnect.server.service.ai.AiIndexingService aiIndexingService;
    private volatile com.studyconnect.server.service.ai.AiAccess aiAccess;
    /** Database đã có V13 chưa; test dùng bộ nhớ thì luôn có. */
    private volatile java.util.function.BooleanSupplier aiSchemaReady =
            com.studyconnect.server.model.database.SchemaFeatures::nexoraAi;
    /** Giai đoạn 5: học tập với Nexora AI (null khi chạy không có database). */
    private volatile com.studyconnect.server.service.learning.LearningService learningService;
    /** Database đã có V14 chưa; test dùng bộ nhớ thì luôn có. */
    private volatile java.util.function.BooleanSupplier learningSchemaReady =
            com.studyconnect.server.model.database.SchemaFeatures::aiLearning;
    /** Giai đoạn 6: Nexora gợi ý kiểm duyệt và phân tích bảo mật (null khi chạy không có database). */
    private volatile com.studyconnect.server.service.insight.InsightService insightService;
    /** Database đã có V15 chưa; test dùng bộ nhớ thì luôn có. */
    private volatile java.util.function.BooleanSupplier insightSchemaReady =
            com.studyconnect.server.model.database.SchemaFeatures::aiInsight;

    /** Phần gọi ra ngoài của Nexora AI (n8n + database), tách ra để kiểm thử. */
    public interface AiBackend {
        String ask(NexoraRagService.Query query) throws IOException;

        boolean ownsAiAttachment(long aiAttachmentId, long userId) throws SQLException;

        boolean canAccessPostAttachment(long attachmentId, long userId) throws SQLException;

        boolean isVisiblePostDocument(long attachmentId) throws SQLException;

        static AiBackend defaultBackend() {
            NexoraRagService rag = new NexoraRagService();
            PostAttachmentDAO posts = new PostAttachmentDAO();
            com.studyconnect.server.model.dao.AiAttachmentDAO ai = new com.studyconnect.server.model.dao.AiAttachmentDAO();
            return new AiBackend() {
                @Override
                public String ask(NexoraRagService.Query query) throws IOException {
                    return rag.ask(query);
                }

                @Override
                public boolean ownsAiAttachment(long aiAttachmentId, long userId) throws SQLException {
                    return ai.findUsable(aiAttachmentId, userId).isPresent();
                }

                @Override
                public boolean canAccessPostAttachment(long attachmentId, long userId) throws SQLException {
                    return posts.canUserAccessAttachment(attachmentId, userId);
                }

                @Override
                public boolean isVisiblePostDocument(long attachmentId) throws SQLException {
                    return posts.isVisibleDocument(attachmentId);
                }
            };
        }
    }

    /** Thay phần gọi n8n/database của Nexora AI (dùng trong test). */
    public void useAiBackend(AiBackend backend) {
        this.aiBackend = Objects.requireNonNull(backend, "backend");
    }

    
    public RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer
    ) {
        this(connectionManager, postCreatedListener, audioRelayServer, null,
                new CallService(connectionManager), new RequestStatistics(), false,
                new AuthService(), new UserDAO(), new GroupChatService(),
                GroupCallService.DEFAULT_MAX_PARTICIPANTS, 45, null, null, null, null, null, true);
    }


    public RequestRouter(
            ClientConnectionManager connectionManager,
            AudioRelayServer audioRelayServer,
            AuthService authService,
            UserDAO userDAO,
            GroupChatService groupChatService
    ) {
        this(connectionManager, null, audioRelayServer, null, new CallService(connectionManager),
                new RequestStatistics(), false, authService, userDAO, groupChatService,
                GroupCallService.DEFAULT_MAX_PARTICIPANTS, 45, null, null, null, null, null, false);
    }


    public RequestRouter(
            ClientConnectionManager connectionManager,
            AudioRelayServer audioRelayServer,
            VideoRelayServer videoRelayServer,
            AuthService authService,
            UserDAO userDAO,
            GroupChatService groupChatService,
            GroupMediaRouter groupMediaRouter,
            GroupCallService groupCallService
    ) {
        this(connectionManager, null, audioRelayServer, videoRelayServer, new CallService(connectionManager),
                new RequestStatistics(), false, authService, userDAO, groupChatService,
                groupCallService.getMaxParticipants(), 45, null, groupMediaRouter, groupCallService, null, null, false);
    }


    public RequestRouter(
            ClientConnectionManager connectionManager,
            AudioRelayServer audioRelayServer,
            AuthService authService,
            UserDAO userDAO,
            GroupChatService groupChatService,
            StudyGroupService studyGroupService
    ) {
        this(connectionManager, null, audioRelayServer, null, new CallService(connectionManager),
                new RequestStatistics(), false, authService, userDAO, groupChatService,
                GroupCallService.DEFAULT_MAX_PARTICIPANTS, 45, null, null, null, studyGroupService, null, false);
    }


    public RequestRouter(
            ClientConnectionManager connectionManager,
            AudioRelayServer audioRelayServer,
            AuthService authService,
            UserDAO userDAO,
            GroupChatService groupChatService,
            StudyGroupService studyGroupService,
            DocumentService documentService
    ) {
        this(connectionManager, null, audioRelayServer, null, new CallService(connectionManager),
                new RequestStatistics(), false, authService, userDAO, groupChatService,
                GroupCallService.DEFAULT_MAX_PARTICIPANTS, 45, null, null, null, studyGroupService, documentService,
                false);
    }


    public RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer,
            VideoRelayServer videoRelayServer,
            CallService callService,
            RequestStatistics statistics,
            int groupCallMaxParticipants,
            int ringTimeoutSeconds
    ) {
        this(connectionManager, postCreatedListener, audioRelayServer, videoRelayServer,
                callService, statistics, true, new AuthService(), new UserDAO(), new GroupChatService(),
                groupCallMaxParticipants, ringTimeoutSeconds, new GroupCallHistoryDAO(), null, null, null, null, true);
    }

    public RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer,
            VideoRelayServer videoRelayServer,
            CallService callService,
            RequestStatistics statistics
    ) {
        this(connectionManager, postCreatedListener, audioRelayServer, videoRelayServer, callService, statistics,
                GroupCallService.DEFAULT_MAX_PARTICIPANTS, 45);
    }

    private RequestRouter(
            ClientConnectionManager connectionManager,
            Consumer<PostDTO> postCreatedListener,
            AudioRelayServer audioRelayServer,
            VideoRelayServer videoRelayServer,
            CallService callService,
            RequestStatistics statistics,
            boolean recordLastSeen,
            AuthService authService,
            UserDAO userDAO,
            GroupChatService groupChatService,
            int groupCallMaxParticipants,
            int ringTimeoutSeconds,
            GroupCallHistoryDAO groupCallHistoryDAO,
            GroupMediaRouter groupMediaRouter,
            GroupCallService groupCallService,
            StudyGroupService studyGroupService,
            DocumentService documentService,
            boolean defaultDatabaseFeatures
    ) {
        this.authService = Objects.requireNonNull(authService, "authService");
        this.postService = new PostService();
        this.commentService = new CommentService();
        this.messageService = new MessageService();
        this.userService = new UserService();
        this.notificationService = new NotificationService(new NotificationDAO(), this::pushNotification);
        this.userDAO = Objects.requireNonNull(userDAO, "userDAO");
        this.groupChatService = Objects.requireNonNull(groupChatService, "groupChatService");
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


        this.groupMediaRouter = groupMediaRouter != null ? groupMediaRouter
                : new GroupMediaRouter(this.connectionManager::getUserHosts);
        this.groupCallService = groupCallService != null ? groupCallService
                : new GroupCallService(this.groupChatService, groupCallHistoryDAO, this.groupMediaRouter,
                groupCallMaxParticipants, ringTimeoutSeconds);
        this.audioRelayServer.setGroupRouter(this.groupMediaRouter, GroupMediaRouter.CHANNEL_AUDIO);
        if (this.videoRelayServer != null) {
            this.videoRelayServer.setGroupRouter(this.groupMediaRouter, GroupMediaRouter.CHANNEL_VIDEO);
        }
        this.groupCallService.setOtherCallBusy(this.callService::isBusy);
        this.callService.setOtherCallBusy(this.groupCallService::isInCall);
        this.groupCallService.setUpdateListener(this::publishGroupCallUpdate);

        this.auditService = defaultDatabaseFeatures ? AuditService.getDefault() : AuditService.logOnly();
        usePermissionService(defaultDatabaseFeatures ? PermissionService.getDefault()
                : new PermissionService(null, this.userDAO));


        if (studyGroupService != null) {
            this.studyGroupService = studyGroupService;
        } else if (defaultDatabaseFeatures) {
            this.studyGroupService = new StudyGroupService(new StudyGroupDAO(this.groupChatService.getGroupDAO()),
                    this.groupChatService, this.userDAO);
        } else {
            this.studyGroupService = null;
        }

        if (documentService != null) {
            this.documentService = documentService;
        } else if (defaultDatabaseFeatures && this.studyGroupService != null) {
            this.documentService = new DocumentService(new DocumentDAO(), this.studyGroupService.getDao(),
                    com.studyconnect.server.util.ServerConfig.current().getMaxLibraryMb() * 1024L * 1024L);
        } else {
            this.documentService = null;
        }

        if (defaultDatabaseFeatures && this.documentService != null) {
            ServerConfig config = ServerConfig.current();
            this.documentService.useStats(new DocumentStatsService(new DocumentStatsDAO(),
                    DocumentStatsService.settingsFrom(config)));
        }

        if (defaultDatabaseFeatures) {
            useModerationStore(new ModerationDAO());
            moderationService.startExpirySweeper();
            startNexora(ServerConfig.current());
        }
    }

    /** Dựng Nexora AI với MySQL, n8n thật và kiểm tra sức khỏe dịch vụ định kỳ. */
    private void startNexora(ServerConfig config) {
        com.studyconnect.server.service.ai.AiSettings settings = com.studyconnect.server.service.ai.AiSettings.from(config);
        com.studyconnect.server.service.learning.LearningSettings learning =
                com.studyconnect.server.service.learning.LearningSettings.from(config);
        // Một hàng đợi chung cho hội thoại và học tập: giới hạn yêu cầu đang chờ của mỗi người dùng tính gộp.
        com.studyconnect.server.service.ai.AiGateway gateway = new com.studyconnect.server.service.ai.AiGateway(settings,
                new com.studyconnect.server.service.ai.HttpAiTransport(settings.authHeader(), settings.authValue()),
                System::currentTimeMillis, learning.threads(), learning.queueCapacity());
        com.studyconnect.server.service.ai.AiHealthMonitor health =
                new com.studyconnect.server.service.ai.AiHealthMonitor(settings);
        com.studyconnect.server.service.ai.AiAccess access = com.studyconnect.server.service.ai.AiAccess.create(
                new PostAttachmentDAO(), new com.studyconnect.server.model.dao.AiAttachmentDAO(), documentService);
        com.studyconnect.server.model.dao.AiJobDAO jobs = new com.studyconnect.server.model.dao.AiJobDAO();
        com.studyconnect.server.model.dao.AiConversationDAO conversations =
                new com.studyconnect.server.model.dao.AiConversationDAO();
        java.time.Clock clock = java.time.Clock.systemDefaultZone();
        useAiChatService(new com.studyconnect.server.service.ai.AiChatService(settings, conversations, jobs, gateway,
                health, access, aiGrants, clock), access);
        aiSchemaReady = com.studyconnect.server.model.database.SchemaFeatures::nexoraAi;
        useLearningService(com.studyconnect.server.service.learning.LearningService.create(settings, learning,
                new com.studyconnect.server.model.dao.LearningDAO(), jobs, gateway, access, conversations, aiGrants,
                health, documentService == null ? null
                        : com.studyconnect.server.service.learning.LearningService.documentSource(documentService),
                clock));
        learningSchemaReady = com.studyconnect.server.model.database.SchemaFeatures::aiLearning;
        useInsightService(new com.studyconnect.server.service.insight.InsightService(
                com.studyconnect.server.service.insight.InsightSettings.from(config), settings.chatModel(),
                new com.studyconnect.server.model.dao.InsightDAO(), jobs, gateway, auditService, clock));
        insightSchemaReady = com.studyconnect.server.model.database.SchemaFeatures::aiInsight;
        if (documentService != null) {
            DocumentDAO documents = documentService.getDao();
            aiIndexingService = new com.studyconnect.server.service.ai.AiIndexingService(settings, gateway, jobs,
                    aiGrants, id -> documents.findById(id, 0));
        }
        health.start();
        System.out.println("[NEXORA] " + settings);
        System.out.println("[NEXORA] " + learning);
        System.out.println("[NEXORA] " + insightService.settings());
    }

    /** Bật Nexora hỗ trợ quản trị với dịch vụ cho trước (test dùng kho dữ liệu trong bộ nhớ). */
    public void useInsightService(com.studyconnect.server.service.insight.InsightService service) {
        insightService = service;
        insightSchemaReady = () -> true;
        if (service != null) service.setReviewSink(this::publishReview);
    }

    public com.studyconnect.server.service.insight.InsightService getInsightService() {
        return insightService;
    }

    /** GUI Server: dịch vụ chỉ dùng được khi database đã có V15. */
    public boolean insightReady() {
        return insightService != null && insightSchemaReady.getAsBoolean();
    }

    private void publishReview(long userId, com.studyconnect.common.dto.AiReviewDTO review) {
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.MODERATION_AI_UPDATED, JsonUtils.toJson(review));
        connectionManager.sendToUser(userId, event);
    }

    /** Bật học tập với Nexora AI với dịch vụ cho trước (test dùng kho dữ liệu trong bộ nhớ). */
    public void useLearningService(com.studyconnect.server.service.learning.LearningService service) {
        learningService = service;
        learningSchemaReady = () -> true;
        if (service != null) service.setEventSink(this::publishLearning);
    }

    public com.studyconnect.server.service.learning.LearningService getLearningService() {
        return learningService;
    }

    private void publishLearning(long userId, com.studyconnect.common.dto.LearningEventDTO update) {
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.LEARNING_UPDATED, JsonUtils.toJson(update));
        connectionManager.sendToUser(userId, event);
    }

    /** Bật hội thoại Nexora AI với dịch vụ cho trước (test dùng kho dữ liệu trong bộ nhớ). */
    public void useAiChatService(com.studyconnect.server.service.ai.AiChatService service,
                                 com.studyconnect.server.service.ai.AiAccess access) {
        com.studyconnect.server.service.ai.AiChatService previous = aiChatService;
        if (previous != null && previous != service) {
            previous.gateway().shutdown();
            if (previous.health() != null) previous.health().stop();
        }
        aiChatService = service;
        aiAccess = access;
        aiSchemaReady = () -> true;
        if (service != null) service.setEventSink(this::publishAiJob);
    }

    public void useAiIndexing(com.studyconnect.server.service.ai.AiIndexingService service) {
        aiIndexingService = service;
    }

    public com.studyconnect.server.service.ai.AiChatService getAiChatService() {
        return aiChatService;
    }

    public com.studyconnect.server.service.ai.AiIndexingService getAiIndexingService() {
        return aiIndexingService;
    }

    /** Kiểm tra quyền nguồn tài liệu cho HTTP nội bộ của n8n; null khi chưa bật Nexora AI. */
    public com.studyconnect.server.service.ai.AiAccess getAiAccess() {
        return aiAccess;
    }

    private void publishAiJob(long userId, com.studyconnect.common.dto.AiJobEventDTO job) {
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.AI_JOB_UPDATED, JsonUtils.toJson(job));
        connectionManager.sendToUser(userId, event);
    }

    /** Bật báo cáo vi phạm/kiểm duyệt với nguồn dữ liệu cho trước (test dùng bản trong bộ nhớ). */
    public void useModerationStore(ModerationStore store) {
        ModerationService previous = moderationService;
        if (previous != null) previous.stopExpirySweeper();
        moderationStore = store;
        moderationService = new ModerationService(store, permissionService, userDAO, auditService,
                moderationContentGateway(), moderationNotifier(), legacyDocumentReports());
    }

    public ModerationService getModerationService() {
        return moderationService;
    }

    /** Nội dung cho kiểm duyệt: đổi trạng thái qua moderatePost/Comment/Document để phát sự kiện và báo tác giả. */
    public ModerationService.ContentGateway moderationContentGateway() {
        return new ModerationContentGateway(new PostDAO(), commentDAO, documentService == null ? null : new DocumentDAO(),
                documentService, userDAO, (type, id, status, note) -> {
            switch (type) {
                case ReportDTO.TARGET_POST -> moderatePost(id, status, note);
                case ReportDTO.TARGET_COMMENT -> moderateComment(id, status, note);
                case ReportDTO.TARGET_DOCUMENT -> moderateDocument(id, status, note);
                default -> throw new IllegalArgumentException("Loại nội dung không hợp lệ");
            }
        });
    }

    private ModerationService.Notifier moderationNotifier() {
        return new ModerationService.Notifier() {
            @Override
            public void notifyUser(long userId, String referenceType, String referenceId, String content) {
                notificationService.notifyUser(userId, null, NotificationService.MODERATION, referenceType,
                        referenceId, content);
            }

            @Override
            public void queueChanged() {
                pushModerationQueue();
            }
        };
    }

    private ModerationService.LegacyDocumentReports legacyDocumentReports() {
        return documentService == null ? null
                : new com.studyconnect.server.service.LegacyDocumentReports(documentService, new DocumentDAO());
    }

    /** Báo số báo cáo đang mở cho người có quyền REPORT_VIEW đang online (Client v3). */
    private void pushModerationQueue() {
        ModerationService service = moderationService;
        if (service == null) return;
        try {
            long open = service.countOpenReports();
            ServerEvent<String> event = new ServerEvent<>(ServerEventType.MODERATION_QUEUE_CHANGED,
                    JsonUtils.toJson(open));
            event.setTimestamp(System.currentTimeMillis());
            for (Long userId : connectionManager.getOnlineUserIds()) {
                if (userId != null && permissionService.has(userId, Permission.REPORT_VIEW)) {
                    connectionManager.sendToUser(userId, event);
                }
            }
        } catch (SQLException | RuntimeException exception) {
            System.err.println("[MODERATION] Không thể báo hàng chờ thay đổi: " + exception.getMessage());
        }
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
        try {
            publishGroupCallUpdate(groupCallService.disconnectUser(userId));
        } catch (RuntimeException exception) {
            System.err.println("Không thể cập nhật cuộc gọi nhóm khi user offline: " + exception.getMessage());
        }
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

    /** Hành động vẫn được phục vụ khi bảo trì: Client biết Server còn sống và đọc được thông báo. */
    private static final java.util.Set<ActionType> MAINTENANCE_ALLOWED =
            java.util.EnumSet.of(ActionType.PING, ActionType.CLIENT_HELLO, ActionType.LOGOUT);
    private volatile MaintenanceMode maintenance = MaintenanceMode.getDefault();

    /** Dùng trong test để không phụ thuộc tệp trạng thái bảo trì của máy chạy test. */
    public void setMaintenanceMode(MaintenanceMode maintenance) {
        this.maintenance = maintenance == null ? MaintenanceMode.getDefault() : maintenance;
    }

    public Response<String> route(
            Request<String> request,
            ClientHandler sourceConnection
    ) {
        long startedAt = System.nanoTime();
        Response<String> response = dispatch(request, sourceConnection);
        if (response == DEFERRED) return response;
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

        ActionPermissions.Rule rule = ActionPermissions.ruleFor(request.getAction());
        if (rule == null) {
            return Response.error(request.getRequestId(), StatusCode.BAD_REQUEST,
                    "Server chưa hỗ trợ hành động: " + request.getAction());
        }
        MaintenanceMode.State maintenanceState = maintenance.state();
        if (maintenanceState.enabled() && !MAINTENANCE_ALLOWED.contains(request.getAction())) {
            // Chế độ bảo trì (spec §28): chỉ cho bắt tay, ping và đăng xuất; GUI Server vẫn quản trị bình thường.
            return Response.error(request.getRequestId(), StatusCode.SERVER_ERROR, maintenanceState.userMessage());
        }

        try {
            if (rule.requiresLogin()) {
                long userId = verifyCaller(request);
                if (rule.kind() == ActionPermissions.Kind.PERMISSION) {
                    requirePermission(userId, rule.permission(), request, sourceConnection);
                }
            }
            return switch (request.getAction()) {
                case PING -> handlePing(request, sourceConnection);
                case REGISTER -> authenticateResponse(handleRegister(request, sourceConnection), sourceConnection, true);
                case LOGIN -> authenticateResponse(handleLogin(request, sourceConnection), sourceConnection, false);
                case GET_MY_PERMISSIONS -> handleGetMyPermissions(request, sourceConnection);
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

                case CLIENT_HELLO -> handleClientHello(request, sourceConnection);
                case GROUP_CREATE -> handleGroupCreate(request, sourceConnection);
                case GROUP_LIST -> handleGroupList(request, sourceConnection);
                case GROUP_GET_DETAIL -> handleGroupDetail(request, sourceConnection);
                case GROUP_RENAME, GROUP_ADD_MEMBERS, GROUP_REMOVE_MEMBER, GROUP_LEAVE,
                     GROUP_TRANSFER_OWNERSHIP, GROUP_SET_ROLE -> handleGroupCommand(request, sourceConnection);
                case GROUP_SEND_MESSAGE -> handleGroupSendMessage(request, sourceConnection);
                case GROUP_GET_MESSAGES -> handleGroupGetMessages(request, sourceConnection);
                case GROUP_MARK_READ -> handleGroupMarkRead(request, sourceConnection);
                case GROUP_CALL_START, GROUP_CALL_JOIN, GROUP_CALL_DECLINE, GROUP_CALL_LEAVE, GROUP_CALL_END,
                     GROUP_CALL_MEDIA_STATE -> handleGroupCall(request, sourceConnection);
                case GROUP_CALL_GET_ACTIVE -> handleGroupCallActive(request, sourceConnection);
                case GROUP_CALL_HISTORY -> handleGroupCallHistory(request, sourceConnection);
                case STUDY_GROUP_CREATE, STUDY_GROUP_SEARCH, STUDY_GROUP_GET, STUDY_GROUP_UPDATE, STUDY_GROUP_JOIN,
                     STUDY_GROUP_CANCEL_REQUEST, STUDY_GROUP_INVITE, STUDY_GROUP_DECIDE_REQUEST,
                     STUDY_GROUP_LIST_REQUESTS, STUDY_GROUP_MY_REQUESTS, STUDY_GROUP_MEMBERS, STUDY_GROUP_POSTS,
                     STUDY_GROUP_POST_CREATE, STUDY_GROUP_POST_DELETE -> handleStudyGroup(request, sourceConnection);
                case DOCUMENT_SEARCH, DOCUMENT_GET, DOCUMENT_UPDATE, DOCUMENT_DELETE, DOCUMENT_REPORT,
                     DOCUMENT_MY_STATS, DOCUMENT_LEADERBOARD ->
                        handleDocument(request, sourceConnection);
                case AI_STATUS, AI_CONVERSATION_LIST, AI_CONVERSATION_GET, AI_CONVERSATION_RENAME,
                     AI_CONVERSATION_DELETE, AI_CHAT_SEND, AI_CHAT_CANCEL, AI_CHAT_RETRY ->
                        handleNexora(request, sourceConnection);
                case LEARNING_STATUS, LEARNING_CANCEL, LEARNING_STATS, LEARNING_PREFERENCES_GET,
                     LEARNING_PREFERENCES_UPDATE, SUMMARY_CREATE, SUMMARY_LIST, SUMMARY_GET, SUMMARY_DELETE,
                     QUIZ_GENERATE, QUIZ_LIST, QUIZ_GET, QUIZ_RENAME, QUIZ_DELETE, QUIZ_ATTEMPT_START,
                     QUIZ_ATTEMPT_ANSWER, QUIZ_ATTEMPT_SUBMIT, QUIZ_ATTEMPT_GET, QUIZ_ATTEMPT_LIST, FLASHCARD_GENERATE,
                     FLASHCARD_DECK_CREATE, FLASHCARD_DECK_LIST, FLASHCARD_DECK_GET, FLASHCARD_DECK_RENAME,
                     FLASHCARD_DECK_DELETE, FLASHCARD_CARD_SAVE, FLASHCARD_CARD_DELETE, FLASHCARD_REVIEW,
                     RECOMMENDATION_LIST -> handleLearning(request, sourceConnection);
                case CONTENT_REPORT, MODERATION_REPORTS, MODERATION_REPORT_UPDATE, MODERATION_SET_CONTENT_STATUS,
                     MODERATION_WARN_USER, MODERATION_RESTRICT_USER, MODERATION_LIFT_RESTRICTION,
                     MODERATION_RESTRICTIONS, MODERATION_HISTORY -> handleModeration(request, sourceConnection);
                case MODERATION_AI_ANALYZE, MODERATION_AI_REVIEWS -> handleModerationAi(request, sourceConnection);
                default -> Response.error(
                        request.getRequestId(),
                        StatusCode.BAD_REQUEST,
                        "Server chưa hỗ trợ hành động: "
                                + request.getAction()
                );
            };
        } catch (PermissionDeniedException exception) {
            return Response.error(request.getRequestId(), StatusCode.FORBIDDEN, exception.getMessage());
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
        } finally {
            verifiedCaller.remove();
        }
    }

    /** Thay PermissionService (test dùng để giả lập người dùng thiếu quyền). */
    public void usePermissionService(PermissionService service) {
        PermissionService previous = this.permissionService;
        if (previous != null) previous.clearChangeListener(permissionListener);
        this.permissionService = Objects.requireNonNull(service, "permissionService");
        this.permissionService.setChangeListener(permissionListener);
        if (moderationStore != null) useModerationStore(moderationStore);
    }

    public PermissionService getPermissionService() {
        return permissionService;
    }

    private long verifyCaller(Request<String> request) throws SQLException {
        String token = request.getToken();
        if (token == null || token.isBlank()) throw new SecurityException("Bạn chưa đăng nhập");
        long userId = authService.requireActiveUser(token);
        verifiedCaller.set(new VerifiedCaller(token, userId));
        return userId;
    }

    private void requirePermission(long userId, Permission permission, Request<String> request,
                                   ClientHandler connection) throws SQLException {
        com.studyconnect.server.security.UserAccess access = permissionService.getAccess(userId);
        if (permissionService.allows(access, permission)) return;
        PermissionDeniedException denial = permissionService.denial(access, permission);
        if (!denial.isRestriction()) {
            auditService.securityEvent("PERMISSION_DENIED", AuditService.SEVERITY_LOW, userId, null,
                    clientIp(connection), request.getAction() + " cần " + permission.name());
        }
        throw denial;
    }

    private boolean hasPermission(long userId, Permission permission) throws SQLException {
        return permissionService.has(userId, permission);
    }

    private static String clientIp(ClientHandler connection) {
        if (connection == null) return null;
        InetAddress address = connection.getInetAddress();
        return address == null ? null : address.getHostAddress();
    }

    private AuditService.Actor actor(long userId, ClientHandler connection) {
        return new AuditService.Actor(userId, "USER", null, clientIp(connection));
    }

    private Response<String> handleGetMyPermissions(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        return Response.success(request.getRequestId(), "Lấy quyền thành công",
                JsonUtils.toJson(permissionService.getAccess(userId).toDTO()));
    }

    /** Đẩy PERMISSIONS_CHANGED tới các kết nối protocol v3 của người dùng. */
    private void pushPermissionsChanged(Collection<Long> userIds, String reason) {
        for (Long userId : userIds) {
            if (userId == null) continue;
            try {
                AccessDTO access = permissionService.getAccess(userId).toDTO();
                access.setReason(reason);
                ServerEvent<String> event = new ServerEvent<>(ServerEventType.PERMISSIONS_CHANGED,
                        JsonUtils.toJson(access));
                event.setTimestamp(System.currentTimeMillis());
                connectionManager.sendToUser(userId, event);
            } catch (SQLException | RuntimeException exception) {
                System.err.println("[RBAC] Không thể gửi PERMISSIONS_CHANGED cho #" + userId + ": "
                        + exception.getMessage());
            }
        }
    }

    
    private boolean isPermissionDenied(Request<String> request) {
        if (request.getAction() == ActionType.AI_RAG_QUERY) return false;
        String token = request.getToken();
        return token != null && sessionManager.getUserId(token) != null;
    }

    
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
            Request<String> request,
            ClientHandler sourceConnection
    ) {
        requireData(request);
        RegisterDTO registerDTO = JsonUtils.fromJson(
                request.getData(),
                RegisterDTO.class
        );
        return authService.register(
                request.getRequestId(),
                registerDTO,
                clientIp(sourceConnection)
        );
    }

    private Response<String> handleLogin(
            Request<String> request,
            ClientHandler sourceConnection
    ) {
        requireData(request);
        LoginDTO loginDTO = JsonUtils.fromJson(
                request.getData(),
                LoginDTO.class
        );
        return authService.login(
                request.getRequestId(),
                loginDTO,
                clientIp(sourceConnection)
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

    
    private Response<String> handleResumeSession(
            Request<String> request,
            ClientHandler sourceConnection
    ) throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        UserDTO user = userDAO.findById(userId)
                .orElseThrow(() -> new SecurityException("Tài khoản không còn tồn tại"));
        user.setOnline(true);
        AuthResponseDTO auth = new AuthResponseDTO(request.getToken(), user);
        auth.setAccess(accessOrNull(userId));
        return Response.success(
                request.getRequestId(),
                "Đã khôi phục phiên đăng nhập",
                JsonUtils.toJson(auth)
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
        PostDTO post = postService.updatePost(userId, hasPermission(userId, Permission.CONTENT_MODERATE), command);
        if (post.getAuthorId() != userId) {
            auditService.success(actor(userId, sourceConnection), "POST_EDIT_BY_MODERATOR", "POST", post.getId(),
                    "Sửa bài viết của người dùng #" + post.getAuthorId());
        }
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
        PostDAO.PostOwnership deleted = postService.deletePost(userId,
                hasPermission(userId, Permission.CONTENT_MODERATE), postId);
        if (deleted.authorId() != userId) {
            auditService.success(actor(userId, sourceConnection), "POST_DELETE_BY_MODERATOR", "POST", postId,
                    "Xóa bài viết của người dùng #" + deleted.authorId());
        }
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
        CommentDAO.CommentOwnership comment = commentService.deleteComment(userId,
                hasPermission(userId, Permission.CONTENT_MODERATE), commentId);
        if (comment.authorId() != userId && comment.postAuthorId() != userId) {
            auditService.success(actor(userId, sourceConnection), "COMMENT_DELETE_BY_MODERATOR", "COMMENT",
                    commentId, "Xóa bình luận của người dùng #" + comment.authorId());
        }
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

        JsonObject payload;
        try {
            payload = JsonParser.parseString(request.getData()).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Dữ liệu câu hỏi AI không hợp lệ");
        }

        if (!payload.has("question") || payload.get("question").isJsonNull()) {
            throw new IllegalArgumentException("Thiếu câu hỏi AI");
        }
        String question = payload.get("question").getAsString().trim();
        if (question.isEmpty()) {
            throw new IllegalArgumentException("Câu hỏi AI không được để trống");
        }
        if (question.length() > MAX_AI_QUESTION_LENGTH) {
            throw new IllegalArgumentException("Câu hỏi AI tối đa " + MAX_AI_QUESTION_LENGTH + " ký tự");
        }

        Long requestedId = null;
        if (payload.has("attachmentId") && !payload.get("attachmentId").isJsonNull()) {
            try {
                requestedId = payload.get("attachmentId").getAsLong();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("attachmentId không hợp lệ");
            }
            if (requestedId <= 0) {
                throw new IllegalArgumentException("attachmentId phải lớn hơn 0");
            }
        }
        String sourceType = payload.has("sourceType") && !payload.get("sourceType").isJsonNull()
                ? payload.get("sourceType").getAsString().trim().toLowerCase(java.util.Locale.ROOT) : null;

        Long postAttachmentId = null;
        Long aiAttachmentId = null;
        if (requestedId != null) {
            if (AI_SOURCE_AI_ATTACHMENT.equals(sourceType)) {
                // Tệp tải lên riêng cho AI: chỉ chủ sở hữu được hỏi về tệp này.
                if (!aiBackend.ownsAiAttachment(requestedId, userId)) {
                    throw new PermissionDeniedException("Bạn không có quyền sử dụng tệp AI này");
                }
                aiAttachmentId = requestedId;
            } else if (sourceType == null || AI_SOURCE_POST_ATTACHMENT.equals(sourceType)) {
                if (!aiBackend.canAccessPostAttachment(requestedId, userId)) {
                    throw new PermissionDeniedException("Bạn không có quyền truy cập tài liệu này");
                }
                if (!aiBackend.isVisiblePostDocument(requestedId)) {
                    throw new IllegalArgumentException("Tài liệu không phải PDF hợp lệ hoặc đã bị ẩn");
                }
                postAttachmentId = requestedId;
                sourceType = AI_SOURCE_POST_ATTACHMENT;
            } else {
                throw new IllegalArgumentException("sourceType không hợp lệ");
            }
        }

        int timeoutSeconds = com.studyconnect.server.util.ServerConfig.current().getAiRagTimeoutSeconds();
        AiRequestGrants.Grant grant = aiGrants.issue(userId, postAttachmentId, aiAttachmentId,
                (timeoutSeconds + 30) * 1000L);
        NexoraRagService.Query query = new NexoraRagService.Query(question, grant.token(), postAttachmentId,
                aiAttachmentId, sourceType);

        AiBackend backend = aiBackend;
        if (sourceConnection == null) {
            try {
                return aiAnswer(request.getRequestId(), backend.ask(query));
            } finally {
                aiGrants.revoke(grant.token());
            }
        }

        // Gọi n8n trên luồng riêng: kết nối của người dùng vẫn nhận/gửi tin nhắn trong lúc chờ AI.
        AtomicInteger running = aiRequestsPerUser.computeIfAbsent(userId, id -> new AtomicInteger());
        if (running.incrementAndGet() > MAX_AI_REQUESTS_PER_USER) {
            running.decrementAndGet();
            aiGrants.revoke(grant.token());
            throw new IllegalStateException("Bạn đang có câu hỏi AI chưa trả lời, vui lòng đợi.");
        }
        long startedAt = System.nanoTime();
        try {
            aiExecutor().execute(() -> {
                Response<String> response;
                try {
                    response = aiAnswer(request.getRequestId(), backend.ask(query));
                } catch (IOException exception) {
                    System.err.println("[NEXORA][SERVER] ERROR requestId=" + request.getRequestId() + " "
                            + exception.getMessage());
                    response = Response.error(request.getRequestId(), StatusCode.SERVER_ERROR,
                            "Không thể kết nối NEXORA AI: " + exception.getMessage());
                } catch (RuntimeException exception) {
                    System.err.println("[NEXORA][SERVER] ERROR requestId=" + request.getRequestId() + " "
                            + exception);
                    response = Response.error(request.getRequestId(), StatusCode.SERVER_ERROR,
                            "NEXORA AI gặp lỗi khi xử lý câu hỏi");
                } finally {
                    aiGrants.revoke(grant.token());
                    running.decrementAndGet();
                }
                statistics.record(ActionType.AI_RAG_QUERY, userId, response.getStatusCode(),
                        (System.nanoTime() - startedAt) / 1_000_000);
                try {
                    sourceConnection.sendResponse(response);
                } catch (IOException | RuntimeException closed) {
                    System.err.println("[NEXORA][SERVER] Client đã ngắt trước khi nhận câu trả lời: "
                            + request.getRequestId());
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            running.decrementAndGet();
            aiGrants.revoke(grant.token());
            throw new IllegalStateException("Nexora AI đang bận, vui lòng thử lại sau ít phút.");
        }
        return DEFERRED;
    }

    private static Response<String> aiAnswer(String requestId, String answer) {
        JsonObject result = new JsonObject();
        result.addProperty("answer", answer);
        return Response.success(requestId, "NEXORA AI đã trả lời", result.toString());
    }

    private synchronized java.util.concurrent.ExecutorService aiExecutor() {
        if (aiExecutor == null) {
            int threads = com.studyconnect.server.util.ServerConfig.current().getAiMaxConcurrentRequests();
            java.util.concurrent.atomic.AtomicInteger counter = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.ThreadPoolExecutor executor = new java.util.concurrent.ThreadPoolExecutor(
                    threads, threads, 60, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(AI_QUEUE_CAPACITY), runnable -> {
                Thread thread = new Thread(runnable, "nexora-ai-" + counter.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
            executor.allowCoreThreadTimeOut(true);
            aiExecutor = executor;
        }
        return aiExecutor;
    }

    /** Dừng luồng chờ Nexora AI khi tắt Server. */
    public synchronized void shutdownAi() {
        if (aiExecutor != null) {
            aiExecutor.shutdownNow();
            aiExecutor = null;
        }
        com.studyconnect.server.service.ai.AiChatService chat = aiChatService;
        if (chat != null) {
            chat.gateway().shutdown();
            if (chat.health() != null) chat.health().stop();
        }
        com.studyconnect.server.service.learning.LearningService learning = learningService;
        if (learning != null) learning.gateway().shutdown();
        ModerationService moderation = moderationService;
        if (moderation != null) moderation.stopExpirySweeper();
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

        VerifiedCaller verified = verifiedCaller.get();
        long userId = verified != null && token.equals(verified.token())
                ? verified.userId()
                : authService.requireActiveUser(token);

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
        if (command == null) throw new IllegalArgumentException("Dữ liệu cuộc gọi không hợp lệ");
        Permission callPermission = "VIDEO".equalsIgnoreCase(command.getType())
                ? Permission.VIDEO_CALL : Permission.AUDIO_CALL;
        requirePermission(callerId, callPermission, request, sourceConnection);
        CallDTO call = callService.requestCall(callerId,command);
        try {
            call = callService.setParticipantNames(call.getCallId(),
                    displayName(call.getCallerId()), displayName(call.getCalleeId()));
        } catch (SQLException | RuntimeException exception) {
            try {
                callService.endCall(callerId, call.getCallId());
            } catch (RuntimeException ignored) {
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
            // Mã hóa media khi mọi kết nối của cả hai người đều là Client biết giải mã; nếu không giữ dạng rõ như cũ.
            boolean mediaCrypto = connectionManager.allConnectionsAtLeast(call.getCallerId(),
                    ProtocolInfo.VERSION_MEDIA_CRYPTO)
                    && connectionManager.allConnectionsAtLeast(call.getCalleeId(), ProtocolInfo.VERSION_MEDIA_CRYPTO);
            call.setMediaKey(mediaCrypto ? MediaCrypto.newKey() : null);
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

    
    private CallDTO withPorts(CallDTO call) {
        call.setAudioPort(audioRelayServer.getSnapshot().port());
        call.setVideoPort(videoRelayServer == null ? 0 : videoRelayServer.getSnapshot().port());
        return call;
    }

    private void registerRelays(CallDTO call) {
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

    
    private void handleCallAutoEnded(CallDTO call) {
        releaseRelays(call);
        pushCallUpdate(call, true);
        notifyMissedCall(call, null);
    }

    
    private void notifyMissedCall(CallDTO call, Long endedBy) {
        if (call.getAnsweredAt() > 0 || CallService.REJECTED.equals(call.getStatus())) return;
        if (endedBy != null && endedBy == call.getCalleeId()) return;
        notificationService.notifyUser(call.getCalleeId(), call.getCallerId(), NotificationService.MISSED_CALL,
                "CALL", call.getCallId(),
                "VIDEO".equals(call.getType()) ? "đã gọi video cho bạn (cuộc gọi nhỡ)" : "đã gọi cho bạn (cuộc gọi nhỡ)");
    }

    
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




    private Response<String> handleClientHello(Request<String> request, ClientHandler sourceConnection) {
        requireData(request);
        ProtocolHelloDTO hello = JsonUtils.fromJson(request.getData(), ProtocolHelloDTO.class);
        if (hello == null || hello.getProtocolVersion() < ProtocolInfo.VERSION_LEGACY) {
            throw new IllegalArgumentException("Phiên bản giao thức không hợp lệ");
        }
        int negotiated = Math.min(hello.getProtocolVersion(), ProtocolInfo.CURRENT);
        if (sourceConnection != null) sourceConnection.setProtocolVersion(negotiated);
        return Response.success(request.getRequestId(), "Đã thống nhất phiên bản giao thức",
                JsonUtils.toJson(serverHello(negotiated)));
    }


    public ProtocolHelloDTO serverHello(int negotiatedVersion) {
        ProtocolHelloDTO hello = new ProtocolHelloDTO(negotiatedVersion, "StudyConnect Server");
        List<String> features = new ArrayList<>();
        if (negotiatedVersion >= ProtocolInfo.VERSION_GROUPS) {
            features.add(ProtocolInfo.FEATURE_GROUP_CHAT);
            features.add(ProtocolInfo.FEATURE_GROUP_CALL);
            if (studyGroupService != null) features.add(ProtocolInfo.FEATURE_STUDY_GROUPS);
            if (documentService != null) features.add(ProtocolInfo.FEATURE_DOCUMENT_LIBRARY);
        }
        if (negotiatedVersion >= ProtocolInfo.VERSION_RBAC) {
            features.add(ProtocolInfo.FEATURE_RBAC);
            features.add(ProtocolInfo.FEATURE_MODERATION);
            if (documentService != null && documentService.getStats() != null) {
                features.add(ProtocolInfo.FEATURE_DOCUMENT_STATS);
            }
            // Chỉ bật khi đã có workflow v3 và V13: nếu không, Client giữ luồng AI_RAG_QUERY đang chạy.
            if (aiChatService != null && aiChatService.configured() && aiSchemaReady.getAsBoolean()) {
                features.add(ProtocolInfo.FEATURE_AI_CONVERSATIONS);
            }
            // Học tập (xem, làm bài, ôn thẻ, gợi ý) chạy được cả khi chưa cấu hình workflow tạo nội dung.
            if (learningService != null && learningSchemaReady.getAsBoolean()) {
                features.add(ProtocolInfo.FEATURE_AI_LEARNING);
            }
            // Gợi ý kiểm duyệt: cần V15 và workflow; Client chỉ hiện nút khi người dùng có quyền xem báo cáo.
            if (insightService != null && insightService.settings().moderationConfigured()
                    && insightSchemaReady.getAsBoolean()) {
                features.add(ProtocolInfo.FEATURE_AI_MODERATION);
            }
        }
        hello.setFeatures(features);
        if (documentService != null) {
            hello.setMaxDocumentBytes(documentService.getMaxBytes());
            hello.setDocumentExtensions(com.studyconnect.common.util.DocumentFormats.extensions());
            hello.setPreviewExtensions(com.studyconnect.common.util.DocumentFormats.previewExtensions());
        }
        hello.setMaxGroupMembers(groupChatService.getMaxMembers());
        hello.setMaxGroupCallParticipants(groupCallService.getMaxParticipants());
        hello.setMaxGroupNameLength(GroupChatService.MAX_NAME_LENGTH);
        hello.setMaxMessageLength(GroupChatService.MAX_CONTENT_LENGTH);
        return hello;
    }

    private void requireGroupProtocol(ClientHandler sourceConnection) {
        if (sourceConnection != null && sourceConnection.getProtocolVersion() < ProtocolInfo.VERSION_GROUPS) {
            throw new IllegalArgumentException("Client chưa hỗ trợ chat nhóm, hãy cập nhật ứng dụng");
        }
    }

    private Response<String> handleGroupCreate(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        CreateGroupDTO command = JsonUtils.fromJson(request.getData(), CreateGroupDTO.class);
        GroupChatService.GroupChange change = groupChatService.create(userId, command);
        if (change.changed()) publishGroupChange(change);
        ConversationDTO conversation = groupChatService.findConversation(userId, change.groupId())
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhóm vừa tạo"));
        return Response.success(request.getRequestId(),
                change.changed() ? "Đã tạo nhóm" : "Nhóm đã được tạo trước đó", JsonUtils.toJson(conversation));
    }

    private Response<String> handleGroupList(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        List<ConversationDTO> conversations = groupChatService.listConversations(userId);
        for (ConversationDTO conversation : conversations) {
            GroupCallDTO active = groupCallService.activeForGroup(conversation.getGroupId());
            if (active == null) continue;
            conversation.setActiveCallId(active.getCallId());
            conversation.setActiveCallType(active.getType());
            conversation.setActiveCallParticipants(active.joinedCount());
        }
        return Response.success(request.getRequestId(), "Lấy danh sách nhóm thành công",
                JsonUtils.toJson(conversations));
    }

    private Response<String> handleGroupDetail(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GroupCommandDTO command = JsonUtils.fromJson(request.getData(), GroupCommandDTO.class);
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        GroupDetailDTO detail = groupChatService.detail(userId, command.getGroupId(),
                connectionManager.getOnlineUserIds());
        return Response.success(request.getRequestId(), "Lấy thông tin nhóm thành công", JsonUtils.toJson(detail));
    }

    private Response<String> handleGroupCommand(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GroupCommandDTO command = JsonUtils.fromJson(request.getData(), GroupCommandDTO.class);
        GroupChatService.GroupChange change;
        String message;
        ActionType action = request.getAction();
        if (action == ActionType.GROUP_RENAME) {
            change = groupChatService.rename(userId, command);
            message = "Đã đổi tên nhóm";
        } else if (action == ActionType.GROUP_ADD_MEMBERS) {
            change = groupChatService.addMembers(userId, command);
            message = change.changed() ? "Đã thêm thành viên" : "Những người này đã ở trong nhóm";
        } else if (action == ActionType.GROUP_REMOVE_MEMBER) {
            change = groupChatService.removeMember(userId, command);
            message = "Đã xóa thành viên khỏi nhóm";
        } else if (action == ActionType.GROUP_LEAVE) {
            change = groupChatService.leave(userId, command);
            message = "Bạn đã rời nhóm";
        } else if (action == ActionType.GROUP_SET_ROLE) {
            change = groupChatService.setRole(userId, command);
            message = "Đã cập nhật vai trò";
        } else {
            change = groupChatService.transferOwnership(userId, command);
            message = "Đã chuyển quyền chủ nhóm";
        }
        if (change.changed()) publishGroupChange(change);
        return Response.success(request.getRequestId(), message, JsonUtils.toJson(change.toEvent()));
    }

    private Response<String> handleGroupSendMessage(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long senderId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        SendGroupMessageDTO command = JsonUtils.fromJson(request.getData(), SendGroupMessageDTO.class);
        GroupChatService.SendOutcome outcome = groupChatService.send(senderId, command);
        MessageDTO message = outcome.message();
        if (outcome.created()) {
            ServerEvent<String> event = new ServerEvent<>(ServerEventType.GROUP_MESSAGE_RECEIVED,
                    JsonUtils.toJson(message));
            event.setTimestamp(message.getCreatedAt());
            List<Long> recipients = outcome.recipientIds().stream().filter(id -> id != senderId).toList();
            Set<Long> delivered = connectionManager.sendToUsers(recipients, event);

            connectionManager.sendToUser(senderId, event, sourceConnection);
            if (!delivered.isEmpty()) message = groupChatService.markDelivered(message, delivered);
        }
        return Response.success(request.getRequestId(),
                outcome.created() ? "Gửi tin nhắn nhóm thành công" : "Tin nhắn đã được gửi trước đó",
                JsonUtils.toJson(message));
    }

    private Response<String> handleGroupGetMessages(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GetGroupMessagesDTO query = JsonUtils.fromJson(request.getData(), GetGroupMessagesDTO.class);
        GroupChatService.HistoryPage page = groupChatService.messages(userId, query);
        if (page.changedReceipt() != null) pushGroupReceipt(page.changedReceipt(), page.memberIds());
        return Response.success(request.getRequestId(), "Lấy tin nhắn nhóm thành công",
                JsonUtils.toJson(page.messages()));
    }

    private Response<String> handleGroupMarkRead(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GroupReceiptDTO command = JsonUtils.fromJson(request.getData(), GroupReceiptDTO.class);
        if (command == null) throw new IllegalArgumentException("Dữ liệu đánh dấu đã đọc không hợp lệ");
        GroupReceiptDTO receipt = groupChatService.markRead(userId, command.getGroupId(),
                command.getLastReadMessageId());
        if (receipt != null) pushGroupReceipt(receipt, groupChatService.activeMemberIds(command.getGroupId()));
        return Response.success(request.getRequestId(), "Đã đánh dấu tin nhắn nhóm là đã đọc",
                receipt == null ? null : JsonUtils.toJson(receipt));
    }

    private void pushGroupReceipt(GroupReceiptDTO receipt, Collection<Long> memberIds) {
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.GROUP_RECEIPT_UPDATED, JsonUtils.toJson(receipt));
        event.setTimestamp(receipt.getTimestamp());
        connectionManager.sendToUsers(memberIds, event);
    }


    private void publishGroupChange(GroupChatService.GroupChange change) {
        publishGroupChange(change, true);
    }


    private void publishGroupChange(GroupChatService.GroupChange change, boolean syncStudyGroup) {
        GroupChangeEventDTO data = change.toEvent();
        ServerEvent<String> updated = new ServerEvent<>(ServerEventType.GROUP_UPDATED, JsonUtils.toJson(data));
        updated.setTimestamp(data.getTimestamp());
        connectionManager.sendToUsers(change.recipientIds(), updated);
        if (!change.removedUserIds().isEmpty()) {
            GroupChangeEventDTO removedData = change.toEvent();
            removedData.setSystemMessage(null);
            ServerEvent<String> removed = new ServerEvent<>(ServerEventType.GROUP_REMOVED,
                    JsonUtils.toJson(removedData));
            removed.setTimestamp(removedData.getTimestamp());
            connectionManager.sendToUsers(change.removedUserIds(), removed);

            publishGroupCallUpdate(groupCallService.onMembershipLost(change.groupId(), change.removedUserIds(),
                    GroupChangeEventDTO.DISBANDED.equals(change.change())));
        }
        if (!syncStudyGroup || studyGroupService == null) return;
        try {
            studyGroupService.onChatGroupChanged(change).ifPresent(this::publishStudyGroup);
        } catch (SQLException | RuntimeException exception) {
            System.err.println("Không thể đồng bộ nhóm học tập sau thay đổi nhóm chat: " + exception.getMessage());
        }
    }



    private Response<String> handleStudyGroup(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        if (studyGroupService == null) throw new IllegalArgumentException("Server chưa bật chức năng nhóm học tập");
        StudyGroupCommandDTO command = request.getData() == null || request.getData().isBlank()
                ? new StudyGroupCommandDTO()
                : JsonUtils.fromJson(request.getData(), StudyGroupCommandDTO.class);
        if (command == null) command = new StudyGroupCommandDTO();
        String requestId = request.getRequestId();
        switch (request.getAction()) {
            case STUDY_GROUP_SEARCH -> {
                return Response.success(requestId, "Lấy danh sách nhóm học tập thành công",
                        JsonUtils.toJson(studyGroupService.search(userId, command)));
            }
            case STUDY_GROUP_GET -> {
                return Response.success(requestId, "Lấy thông tin nhóm học tập thành công",
                        JsonUtils.toJson(studyGroupService.get(userId, command.getStudyGroupId())));
            }
            case STUDY_GROUP_LIST_REQUESTS -> {
                return Response.success(requestId, "Lấy danh sách yêu cầu thành công",
                        JsonUtils.toJson(studyGroupService.requests(userId, command.getStudyGroupId())));
            }
            case STUDY_GROUP_MY_REQUESTS -> {
                return Response.success(requestId, "Lấy lời mời và yêu cầu thành công",
                        JsonUtils.toJson(studyGroupService.myRequests(userId)));
            }
            case STUDY_GROUP_MEMBERS -> {
                return Response.success(requestId, "Lấy danh sách thành viên thành công",
                        JsonUtils.toJson(studyGroupService.members(userId, command.getStudyGroupId(),
                                connectionManager.getOnlineUserIds())));
            }
            case STUDY_GROUP_POSTS -> {
                return Response.success(requestId, "Lấy bài thảo luận thành công",
                        JsonUtils.toJson(studyGroupService.posts(userId, command)));
            }
            default -> {

            }
        }
        StudyGroupService.Outcome<?> outcome;
        String message;
        switch (request.getAction()) {
            case STUDY_GROUP_CREATE -> {
                outcome = studyGroupService.create(userId, command);
                message = outcome.event() != null ? "Đã tạo nhóm học tập" : "Nhóm học tập đã được tạo trước đó";
            }
            case STUDY_GROUP_UPDATE -> {
                outcome = studyGroupService.update(userId, command);
                message = "Đã cập nhật nhóm học tập";
            }
            case STUDY_GROUP_JOIN -> {
                outcome = studyGroupService.join(userId, command);
                StudyGroupDTO joined = (StudyGroupDTO) outcome.value();
                message = joined.isMember() ? "Bạn đã tham gia nhóm" : "Đã gửi yêu cầu tham gia, chờ quản lý nhóm duyệt";
            }
            case STUDY_GROUP_CANCEL_REQUEST -> {
                outcome = studyGroupService.cancelRequest(userId, command);
                message = "Đã hủy yêu cầu tham gia";
            }
            case STUDY_GROUP_INVITE -> {
                outcome = studyGroupService.invite(userId, command);
                message = "Đã gửi lời mời";
            }
            case STUDY_GROUP_DECIDE_REQUEST -> {
                outcome = studyGroupService.decide(userId, command);
                message = command.isApprove() ? "Đã chấp nhận" : "Đã từ chối";
            }
            case STUDY_GROUP_POST_CREATE -> {
                outcome = studyGroupService.createPost(userId, command);
                message = "Đã đăng bài";
            }
            case STUDY_GROUP_POST_DELETE -> {
                outcome = studyGroupService.deletePost(userId, command);
                message = "Đã xóa bài viết";
            }
            default -> throw new IllegalArgumentException("Action nhóm học tập không hợp lệ");
        }
        if (outcome.groupChange() != null && outcome.groupChange().changed()) {
            publishGroupChange(outcome.groupChange(), false);
        }
        publishStudyGroup(outcome);
        return Response.success(requestId, message, JsonUtils.toJson(outcome.value()));
    }


    private void publishStudyGroup(StudyGroupService.Outcome<?> outcome) {
        if (outcome == null || outcome.event() == null || outcome.recipients().isEmpty()) return;
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.STUDY_GROUP_UPDATED,
                JsonUtils.toJson(outcome.event()));
        event.setTimestamp(outcome.event().getTimestamp());
        connectionManager.sendToUsers(outcome.recipients(), event);
    }

    public StudyGroupService getStudyGroupService() {
        return studyGroupService;
    }

    public DocumentService getDocumentService() {
        return documentService;
    }


    private Response<String> handleDocument(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        if (documentService == null) throw new IllegalArgumentException("Server chưa bật thư viện tài liệu");
        DocumentCommandDTO command = request.getData() == null || request.getData().isBlank()
                ? new DocumentCommandDTO() : JsonUtils.fromJson(request.getData(), DocumentCommandDTO.class);
        if (command == null) command = new DocumentCommandDTO();
        String requestId = request.getRequestId();
        switch (request.getAction()) {
            case DOCUMENT_SEARCH -> {
                return Response.success(requestId, "Lấy danh sách tài liệu thành công",
                        JsonUtils.toJson(documentService.search(userId, command)));
            }
            case DOCUMENT_GET -> {
                DocumentDTO document = documentService.get(userId, command.getDocumentId());
                documentService.recordView(userId, document);
                return Response.success(requestId, "Lấy thông tin tài liệu thành công", JsonUtils.toJson(document));
            }
            case DOCUMENT_MY_STATS -> {
                return Response.success(requestId, "Lấy thống kê đóng góp thành công",
                        JsonUtils.toJson(requireDocumentStats().myStats(userId)));
            }
            case DOCUMENT_LEADERBOARD -> {
                String period = command.getScope();
                return Response.success(requestId, "Lấy bảng xếp hạng thành công",
                        JsonUtils.toJson(requireDocumentStats().leaderboard(period)));
            }
            case DOCUMENT_UPDATE -> {
                DocumentService.Updated updated = documentService.update(userId, command);
                publishDocumentChange(updated.change());
                return Response.success(requestId, "Đã cập nhật tài liệu", JsonUtils.toJson(updated.document()));
            }
            case DOCUMENT_DELETE -> {
                DocumentService.Change change = documentService.delete(userId, command.getDocumentId());
                publishDocumentChange(change);
                return Response.success(requestId, "Đã xóa tài liệu", JsonUtils.toJson(change.event()));
            }
            case DOCUMENT_REPORT -> {
                ModerationService moderation = moderationService;
                if (moderation == null) {
                    documentService.report(userId, command);
                } else {
                    moderation.report(userId, ModerationCommandDTO.report(ReportDTO.TARGET_DOCUMENT,
                            command.getDocumentId(), ModerationService.fromLegacyReason(command.getReason()),
                            command.getDetail()));
                }
                return Response.success(requestId, "Đã gửi báo cáo, quản trị viên sẽ xem xét", null);
            }
            default -> throw new IllegalArgumentException("Thao tác tài liệu không hợp lệ");
        }
    }


    private DocumentStatsService requireDocumentStats() {
        DocumentStatsService stats = documentService == null ? null : documentService.getStats();
        if (stats == null) throw new IllegalStateException("Server chưa bật thống kê tài liệu");
        return stats;
    }

    public void publishDocumentChange(DocumentService.Change change) {
        if (change == null || change.event() == null) return;
        com.studyconnect.server.service.ai.AiIndexingService indexing = aiIndexingService;
        if (indexing != null && aiSchemaReady.getAsBoolean()) indexing.documentChanged(change.event().getDocumentId());
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.DOCUMENT_UPDATED,
                JsonUtils.toJson(change.event()));
        event.setTimestamp(change.event().getTimestamp());
        if (change.broadcast()) connectionManager.broadcastAuthenticated(event, null);
        else connectionManager.sendToUsers(change.recipients(), event);
    }


    private Response<String> handleNexora(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        if (sourceConnection != null && sourceConnection.getProtocolVersion() < ProtocolInfo.VERSION_RBAC) {
            throw new IllegalArgumentException("Client chưa hỗ trợ lịch sử Nexora AI, hãy cập nhật ứng dụng");
        }
        com.studyconnect.server.service.ai.AiChatService service = aiChatService;
        if (service == null) throw new IllegalStateException("Server chưa bật Nexora AI");
        if (!aiSchemaReady.getAsBoolean()) {
            throw new IllegalStateException("Database chưa áp dụng migration V13 (lịch sử Nexora AI)");
        }
        com.studyconnect.common.dto.AiCommandDTO command = request.getData() == null || request.getData().isBlank()
                ? new com.studyconnect.common.dto.AiCommandDTO()
                : JsonUtils.fromJson(request.getData(), com.studyconnect.common.dto.AiCommandDTO.class);
        if (command == null) command = new com.studyconnect.common.dto.AiCommandDTO();
        String requestId = request.getRequestId();
        return switch (request.getAction()) {
            case AI_STATUS -> Response.success(requestId, "Trạng thái Nexora AI",
                    JsonUtils.toJson(service.status(userId)));
            case AI_CONVERSATION_LIST -> Response.success(requestId, "Danh sách cuộc hội thoại",
                    JsonUtils.toJson(service.list(userId, command)));
            case AI_CONVERSATION_GET -> Response.success(requestId, "Nội dung cuộc hội thoại",
                    JsonUtils.toJson(service.get(userId, requireId(command.getConversationId(), "cuộc hội thoại"))));
            case AI_CONVERSATION_RENAME -> Response.success(requestId, "Đã đổi tên cuộc hội thoại",
                    JsonUtils.toJson(service.rename(userId, requireId(command.getConversationId(), "cuộc hội thoại"),
                            command.getTitle())));
            case AI_CONVERSATION_DELETE -> {
                service.delete(userId, requireId(command.getConversationId(), "cuộc hội thoại"));
                yield Response.success(requestId, "Đã xóa cuộc hội thoại", null);
            }
            case AI_CHAT_SEND -> Response.success(requestId, "Nexora AI đã nhận câu hỏi",
                    JsonUtils.toJson(service.send(userId, command)));
            case AI_CHAT_CANCEL -> Response.success(requestId, "Đã gửi yêu cầu hủy",
                    JsonUtils.toJson(service.cancel(userId, requireId(command.getJobId(), "yêu cầu"))));
            case AI_CHAT_RETRY -> Response.success(requestId, "Đang tạo lại câu trả lời",
                    JsonUtils.toJson(service.retry(userId, requireId(command.getMessageId(), "câu trả lời"))));
            default -> throw new IllegalArgumentException("Action không hợp lệ");
        };
    }

    private static long requireId(Long value, String label) {
        if (value == null || value <= 0) throw new IllegalArgumentException("Mã " + label + " không hợp lệ");
        return value;
    }

    private Response<String> handleLearning(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        if (sourceConnection != null && sourceConnection.getProtocolVersion() < ProtocolInfo.VERSION_RBAC) {
            throw new IllegalArgumentException("Client chưa hỗ trợ học tập với Nexora AI, hãy cập nhật ứng dụng");
        }
        com.studyconnect.server.service.learning.LearningService service = learningService;
        if (service == null) throw new IllegalStateException("Server chưa bật học tập với Nexora AI");
        if (!learningSchemaReady.getAsBoolean()) {
            throw new IllegalStateException("Database chưa áp dụng migration V14 (học tập với Nexora AI)");
        }
        service.recover();
        com.studyconnect.common.dto.LearningCommandDTO command = request.getData() == null || request.getData().isBlank()
                ? new com.studyconnect.common.dto.LearningCommandDTO()
                : JsonUtils.fromJson(request.getData(), com.studyconnect.common.dto.LearningCommandDTO.class);
        if (command == null) command = new com.studyconnect.common.dto.LearningCommandDTO();
        String requestId = request.getRequestId();
        com.studyconnect.server.service.learning.QuizService quizzes = service.quizzes();
        com.studyconnect.server.service.learning.FlashcardService flashcards = service.flashcards();
        return switch (request.getAction()) {
            case LEARNING_STATUS -> Response.success(requestId, "Trạng thái học tập",
                    JsonUtils.toJson(service.status(userId)));
            case LEARNING_CANCEL -> Response.success(requestId, "Đã gửi yêu cầu hủy",
                    JsonUtils.toJson(service.generator().cancel(userId, command.getKind(),
                            requireId(command.getId(), "yêu cầu"))));
            case LEARNING_STATS -> Response.success(requestId, "Thống kê học tập",
                    JsonUtils.toJson(service.stats(userId)));
            case LEARNING_PREFERENCES_GET -> Response.success(requestId, "Tùy chọn gợi ý",
                    JsonUtils.toJson(service.recommendations().preferences(userId)));
            case LEARNING_PREFERENCES_UPDATE -> Response.success(requestId, "Đã lưu tùy chọn gợi ý",
                    JsonUtils.toJson(service.recommendations().updatePreferences(userId, command)));
            case SUMMARY_CREATE -> Response.success(requestId, "Nexora AI đã nhận yêu cầu tóm tắt",
                    JsonUtils.toJson(service.generator().summarize(userId, command)));
            case SUMMARY_LIST -> Response.success(requestId, "Danh sách bản tóm tắt",
                    JsonUtils.toJson(service.summaries(userId, command)));
            case SUMMARY_GET -> Response.success(requestId, "Nội dung bản tóm tắt",
                    JsonUtils.toJson(service.summary(userId, requireId(command.getId(), "bản tóm tắt"))));
            case SUMMARY_DELETE -> {
                service.deleteSummary(userId, requireId(command.getId(), "bản tóm tắt"));
                yield Response.success(requestId, "Đã xóa bản tóm tắt", null);
            }
            case QUIZ_GENERATE -> Response.success(requestId, "Nexora AI đã nhận yêu cầu tạo đề",
                    JsonUtils.toJson(service.generator().generateQuiz(userId, command)));
            case QUIZ_LIST -> Response.success(requestId, "Danh sách đề trắc nghiệm",
                    JsonUtils.toJson(quizzes.list(userId, command)));
            case QUIZ_GET -> Response.success(requestId, "Nội dung đề trắc nghiệm",
                    JsonUtils.toJson(quizzes.get(userId, requireId(command.getId(), "đề trắc nghiệm"))));
            case QUIZ_RENAME -> Response.success(requestId, "Đã đổi tên đề trắc nghiệm",
                    JsonUtils.toJson(quizzes.rename(userId, requireId(command.getId(), "đề trắc nghiệm"),
                            command.getTitle())));
            case QUIZ_DELETE -> {
                quizzes.delete(userId, requireId(command.getId(), "đề trắc nghiệm"));
                yield Response.success(requestId, "Đã xóa đề trắc nghiệm", null);
            }
            case QUIZ_ATTEMPT_START -> Response.success(requestId, "Bắt đầu làm bài",
                    JsonUtils.toJson(quizzes.start(userId, requireId(command.getId(), "đề trắc nghiệm"),
                            command.getQuizMode())));
            case QUIZ_ATTEMPT_ANSWER -> Response.success(requestId, "Đã lưu câu trả lời",
                    JsonUtils.toJson(quizzes.answer(userId, requireId(command.getId(), "lần làm bài"),
                            command.getQuestionId(), command.getSelectedIndex())));
            case QUIZ_ATTEMPT_SUBMIT -> Response.success(requestId, "Đã nộp bài",
                    JsonUtils.toJson(quizzes.submit(userId, requireId(command.getId(), "lần làm bài"))));
            case QUIZ_ATTEMPT_GET -> Response.success(requestId, "Chi tiết lần làm bài",
                    JsonUtils.toJson(quizzes.attempt(userId, requireId(command.getId(), "lần làm bài"))));
            case QUIZ_ATTEMPT_LIST -> Response.success(requestId, "Lịch sử làm bài",
                    JsonUtils.toJson(quizzes.attempts(userId, command)));
            case FLASHCARD_GENERATE -> Response.success(requestId, "Nexora AI đã nhận yêu cầu tạo thẻ",
                    JsonUtils.toJson(service.generator().generateFlashcards(userId, command)));
            case FLASHCARD_DECK_CREATE -> Response.success(requestId, "Đã tạo bộ thẻ",
                    JsonUtils.toJson(flashcards.create(userId, command)));
            case FLASHCARD_DECK_LIST -> Response.success(requestId, "Danh sách bộ thẻ",
                    JsonUtils.toJson(flashcards.list(userId, command)));
            case FLASHCARD_DECK_GET -> Response.success(requestId, "Nội dung bộ thẻ",
                    JsonUtils.toJson(flashcards.get(userId, requireId(command.getId(), "bộ thẻ"))));
            case FLASHCARD_DECK_RENAME -> Response.success(requestId, "Đã đổi tên bộ thẻ",
                    JsonUtils.toJson(flashcards.rename(userId, requireId(command.getId(), "bộ thẻ"),
                            command.getTitle())));
            case FLASHCARD_DECK_DELETE -> {
                flashcards.delete(userId, requireId(command.getId(), "bộ thẻ"));
                yield Response.success(requestId, "Đã xóa bộ thẻ", null);
            }
            case FLASHCARD_CARD_SAVE -> Response.success(requestId, "Đã lưu thẻ",
                    JsonUtils.toJson(flashcards.save(userId, command)));
            case FLASHCARD_CARD_DELETE -> {
                flashcards.deleteCard(userId, requireId(command.getCardId(), "thẻ"));
                yield Response.success(requestId, "Đã xóa thẻ", null);
            }
            case FLASHCARD_REVIEW -> Response.success(requestId, "Đã ghi kết quả ôn tập",
                    JsonUtils.toJson(flashcards.review(userId, requireId(command.getCardId(), "thẻ"),
                            command.getResult())));
            case RECOMMENDATION_LIST -> Response.success(requestId, "Gợi ý tài liệu",
                    JsonUtils.toJson(service.recommendations().list(userId)));
            default -> throw new IllegalArgumentException("Action không hợp lệ");
        };
    }

    private Response<String> handleModeration(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        ModerationService moderation = moderationService;
        if (moderation == null) throw new IllegalStateException("Server chưa bật chức năng kiểm duyệt");
        ModerationCommandDTO command = request.getData() == null || request.getData().isBlank()
                ? new ModerationCommandDTO() : JsonUtils.fromJson(request.getData(), ModerationCommandDTO.class);
        if (command == null) command = new ModerationCommandDTO();
        String requestId = request.getRequestId();
        AuditService.Actor who = actor(userId, sourceConnection);
        com.studyconnect.server.security.UserAccess access = permissionService.getAccess(userId);
        return switch (request.getAction()) {
            case CONTENT_REPORT -> {
                long id = moderation.report(userId, command);
                yield Response.success(requestId, "Đã gửi báo cáo. Kiểm duyệt viên sẽ xem xét.", JsonUtils.toJson(id));
            }
            case MODERATION_REPORTS -> Response.success(requestId, "Lấy danh sách báo cáo thành công",
                    JsonUtils.toJson(moderation.reports(command)));
            case MODERATION_REPORT_UPDATE -> Response.success(requestId,
                    moderation.updateReport(access, who, command), null);
            case MODERATION_SET_CONTENT_STATUS -> Response.success(requestId,
                    moderation.setContentStatus(access, who, command), null);
            case MODERATION_WARN_USER -> Response.success(requestId, moderation.warnUser(access, who, command), null);
            case MODERATION_RESTRICT_USER -> {
                long id = moderation.restrictUser(access, who, command);
                yield Response.success(requestId, "Đã hạn chế quyền", JsonUtils.toJson(id));
            }
            case MODERATION_LIFT_RESTRICTION -> Response.success(requestId,
                    moderation.liftRestriction(access, who, command), null);
            case MODERATION_RESTRICTIONS -> Response.success(requestId, "Lấy danh sách hạn chế thành công",
                    JsonUtils.toJson(moderation.restrictions(command)));
            case MODERATION_HISTORY -> Response.success(requestId, "Lấy lịch sử kiểm duyệt thành công",
                    JsonUtils.toJson(moderation.history(command)));
            default -> throw new IllegalArgumentException("Thao tác kiểm duyệt không hợp lệ");
        };
    }

    private Response<String> handleModerationAi(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        if (sourceConnection != null && sourceConnection.getProtocolVersion() < ProtocolInfo.VERSION_RBAC) {
            throw new IllegalArgumentException("Client chưa hỗ trợ gợi ý kiểm duyệt, hãy cập nhật ứng dụng");
        }
        com.studyconnect.server.service.insight.InsightService service = insightService;
        if (service == null) throw new IllegalStateException("Server chưa bật Nexora gợi ý kiểm duyệt");
        if (!insightSchemaReady.getAsBoolean()) {
            throw new IllegalStateException("Database chưa áp dụng migration V15 (Nexora hỗ trợ quản trị)");
        }
        ModerationCommandDTO command = request.getData() == null || request.getData().isBlank()
                ? null : JsonUtils.fromJson(request.getData(), ModerationCommandDTO.class);
        if (command == null || command.getReportId() <= 0) throw new IllegalArgumentException("Mã báo cáo không hợp lệ");
        com.studyconnect.server.security.UserAccess access = permissionService.getAccess(userId);
        String requestId = request.getRequestId();
        return switch (request.getAction()) {
            case MODERATION_AI_ANALYZE -> Response.success(requestId, "Nexora đang phân tích báo cáo",
                    JsonUtils.toJson(service.analyzeReport(access, actor(userId, sourceConnection),
                            command.getReportId())));
            case MODERATION_AI_REVIEWS -> Response.success(requestId, "Lấy đề xuất của Nexora thành công",
                    JsonUtils.toJson(service.reviewsForReport(access, command.getReportId())));
            default -> throw new IllegalArgumentException("Thao tác không hợp lệ");
        };
    }

    public void moderateDocument(long documentId, String status, String note) throws SQLException {
        if (documentService == null) throw new IllegalStateException("Thư viện tài liệu chưa bật");
        publishDocumentChange(documentService.moderate(documentId, status, note));
    }

    private Response<String> handleGroupCall(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GroupCallCommandDTO command = JsonUtils.fromJson(request.getData(), GroupCallCommandDTO.class);
        if (command == null) throw new IllegalArgumentException("Lệnh cuộc gọi nhóm không hợp lệ");
        ActionType action = request.getAction();
        if (action == ActionType.GROUP_CALL_START || action == ActionType.GROUP_CALL_JOIN) {
            boolean mediaCrypto = sourceConnection != null
                    && sourceConnection.getProtocolVersion() >= ProtocolInfo.VERSION_MEDIA_CRYPTO;
            GroupCallService.Result result = action == ActionType.GROUP_CALL_START
                    ? groupCallService.start(userId, command.getGroupId(), command.getType(), mediaCrypto)
                    : groupCallService.join(userId, command.getCallId(), mediaCrypto);
            publishGroupCallUpdate(result.update());
            String message = action == ActionType.GROUP_CALL_START
                    && GroupCallDTO.CHANGE_STARTED.equals(result.call().getChange())
                    ? "Đã bắt đầu cuộc gọi nhóm" : "Đã tham gia cuộc gọi nhóm";
            return Response.success(request.getRequestId(), message, JsonUtils.toJson(withGroupPorts(result.call())));
        }
        GroupCallService.Update update;
        String message;
        if (action == ActionType.GROUP_CALL_DECLINE) {
            update = groupCallService.decline(userId, command.getCallId());
            message = "Đã từ chối cuộc gọi nhóm";
        } else if (action == ActionType.GROUP_CALL_LEAVE) {
            update = groupCallService.leave(userId, command.getCallId());
            message = "Đã rời cuộc gọi nhóm";
        } else if (action == ActionType.GROUP_CALL_END) {
            update = groupCallService.end(userId, command.getCallId());
            message = "Đã kết thúc cuộc gọi nhóm";
        } else {
            update = groupCallService.setMediaState(userId, command.getCallId(), command.isMicEnabled(),
                    command.isCameraEnabled());
            message = "Đã cập nhật trạng thái mic/camera";
        }
        publishGroupCallUpdate(update);
        return Response.success(request.getRequestId(), message,
                update == null ? null : JsonUtils.toJson(update.call()));
    }

    private Response<String> handleGroupCallActive(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GroupCallCommandDTO command = JsonUtils.fromJson(request.getData(), GroupCallCommandDTO.class);
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        GroupCallDTO active = groupCallService.active(userId, command.getGroupId());
        return Response.success(request.getRequestId(),
                active == null ? "Nhóm không có cuộc gọi đang diễn ra" : "Nhóm đang có cuộc gọi",
                active == null ? null : JsonUtils.toJson(withGroupPorts(active)));
    }

    private Response<String> handleGroupCallHistory(Request<String> request, ClientHandler sourceConnection)
            throws SQLException {
        long userId = requireUserId(request, sourceConnection);
        requireGroupProtocol(sourceConnection);
        requireData(request);
        GroupCallCommandDTO command = JsonUtils.fromJson(request.getData(), GroupCallCommandDTO.class);
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        return Response.success(request.getRequestId(), "Lấy lịch sử cuộc gọi nhóm thành công",
                JsonUtils.toJson(groupCallService.history(userId, command.getGroupId(), command.getLimit())));
    }

    private GroupCallDTO withGroupPorts(GroupCallDTO call) {
        if (call == null) return null;
        call.setAudioPort(audioRelayServer.getSnapshot().port());
        call.setVideoPort(videoRelayServer == null || !call.isVideo() ? 0 : videoRelayServer.getSnapshot().port());
        return call;
    }


    private void publishGroupCallUpdate(GroupCallService.Update update) {
        if (update == null || update.call() == null) return;
        GroupCallDTO call = update.call();
        call.setMediaToken(0);
        call.setMediaKey(null); // khóa chỉ đi trong phản hồi riêng cho người tham gia, không phát cho cả nhóm
        Set<Long> recipients = new HashSet<>();
        try {
            recipients.addAll(groupChatService.activeMemberIds(call.getGroupId()));
        } catch (SQLException exception) {
            recipients.addAll(GroupCallService.participantIds(call));
            System.err.println("Không đọc được thành viên nhóm khi gửi cập nhật cuộc gọi: " + exception.getMessage());
        }
        recipients.addAll(update.extraRecipients());
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.GROUP_CALL_UPDATED, JsonUtils.toJson(call));
        connectionManager.sendToUsers(recipients, event);
    }

    public GroupCallService getGroupCallService() {
        return groupCallService;
    }

    public GroupMediaRouter getGroupMediaRouter() {
        return groupMediaRouter;
    }


    public List<GroupCallDTO> getActiveGroupCalls() {
        return groupCallService.activeCalls();
    }

    public GroupCallDTO endGroupCallByAdmin(String callId) {
        GroupCallService.Update update = groupCallService.endByAdmin(callId);
        publishGroupCallUpdate(update);
        System.out.println("[ADMIN] Đã kết thúc cuộc gọi nhóm " + callId);
        return update == null ? null : update.call();
    }

    public GroupChatService getGroupChatService() {
        return groupChatService;
    }

    private Response<String> authenticateResponse(Response<String> response, ClientHandler connection,
                                                  boolean registered) {
        if (response.isSuccess()) {
            AuthResponseDTO auth = JsonUtils.fromJson(response.getData(), AuthResponseDTO.class);
            long userId = auth.getUser().getId();
            if (registered) permissionService.onUserRegistered(userId);
            connectionManager.authenticate(connection, userId, auth.getToken());
            auth.setAccess(accessOrNull(userId));
            response.setData(JsonUtils.toJson(auth));
        }
        return response;
    }

    /** Quyền để gửi kèm phản hồi đăng nhập; lỗi database không làm hỏng đăng nhập (Client hỏi lại sau). */
    private AccessDTO accessOrNull(long userId) {
        try {
            return permissionService.getAccess(userId).toDTO();
        } catch (SQLException exception) {
            System.err.println("[RBAC] Không thể đọc quyền của #" + userId + ": " + exception.getMessage());
            return null;
        }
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


    
    public void moderatePost(long postId, String status) throws SQLException {
        moderatePost(postId, status, null);
    }

    public void moderatePost(long postId, String status, String note) throws SQLException {
        PostDAO.PostOwnership previous = postService.moderatePost(postId, status);
        if (status.equals(previous.status())) return;
        if ("VISIBLE".equals(status)) {
            broadcastPostUpdated(postService.getPostById(postId, 0), null);
        } else {
            broadcastPostRemoved(postId, status, null);
        }
        notificationService.notifyUser(previous.authorId(), null, NotificationService.MODERATION,
                "POST", String.valueOf(postId),
                "Bài viết “" + previous.title() + "” " + moderationText(status) + reasonSuffix(note));
        System.out.println("[ADMIN] Bài viết #" + postId + ": " + previous.status() + " -> " + status);
    }

    
    public void moderateComment(long commentId, String status) throws SQLException {
        moderateComment(commentId, status, null);
    }

    public void moderateComment(long commentId, String status, String note) throws SQLException {
        CommentDAO.CommentOwnership previous = commentService.moderateComment(commentId, status);
        if (status.equals(previous.status())) return;
        if ("VISIBLE".equals(status)) {
            broadcastCommentCreated(commentService.getCommentById(commentId), null);
        } else {
            broadcastCommentRemoved(previous, status, null);
        }
        notificationService.notifyUser(previous.authorId(), null, NotificationService.MODERATION,
                "POST", String.valueOf(previous.postId()),
                "Một bình luận của bạn " + moderationText(status) + reasonSuffix(note));
        System.out.println("[ADMIN] Bình luận #" + commentId + ": " + previous.status() + " -> " + status);
    }

    private static String reasonSuffix(String note) {
        return note == null || note.isBlank() ? "" : ". Lý do: " + note.trim();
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
