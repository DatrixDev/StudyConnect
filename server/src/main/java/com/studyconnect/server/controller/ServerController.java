package com.studyconnect.server.controller;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.AuditLogDAO;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.SecurityEventDAO;
import com.studyconnect.server.security.AdminConsoleService;
import com.studyconnect.server.security.AdminSession;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.security.RoleManagementService;
import com.studyconnect.server.security.UserAccess;
import com.studyconnect.server.view.AdminLoginDialog;
import com.studyconnect.server.view.AuditPanel;
import com.studyconnect.server.view.ModerationPanel;
import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.server.model.dao.ModerationDAO;
import com.studyconnect.server.model.dao.NotificationDAO;
import com.studyconnect.server.service.LegacyDocumentReports;
import com.studyconnect.server.service.ModerationContentGateway;
import com.studyconnect.server.service.ModerationService;
import com.studyconnect.server.service.NotificationService;
import com.studyconnect.server.view.RoleEditorDialog;
import com.studyconnect.server.view.RolesPanel;
import com.studyconnect.server.event.ServerEventListener;
import com.studyconnect.server.model.dao.AiMonitorDAO;
import com.studyconnect.server.model.database.SchemaFeatures;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.model.dao.CommentDAO;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.GroupCallHistoryDAO;
import com.studyconnect.server.model.dao.GroupChatDAO;
import com.studyconnect.server.model.dao.StudyGroupDAO;
import com.studyconnect.server.model.dao.FollowDAO;
import com.studyconnect.server.model.dao.MessageDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.model.dao.PostDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.dto.AdminCommentDTO;
import com.studyconnect.server.model.dto.AdminFileDTO;
import com.studyconnect.server.model.dto.AdminPostDTO;
import com.studyconnect.server.model.dto.AdminUserDTO;
import com.studyconnect.server.model.dto.AdminUserDetailDTO;
import com.studyconnect.server.model.dto.ConnectedClientDTO;
import com.studyconnect.server.model.dto.DashboardSnapshot;
import com.studyconnect.server.model.dto.ServiceStatusDTO;
import com.studyconnect.server.network.file.FileTransferServer;
import com.studyconnect.server.network.http.InternalAiHttpServer;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.ClientConnectionManager;
import com.studyconnect.server.network.tcp.RequestStatistics;
import com.studyconnect.server.network.tcp.TCPServer;
import com.studyconnect.server.network.udp.UDPServer;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.CommentService;
import com.studyconnect.server.service.DocumentService;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.server.network.udp.GroupMediaRouter;
import com.studyconnect.server.service.PostService;
import com.studyconnect.server.util.ServerConfig;
import com.studyconnect.server.util.ServerLog;
import com.studyconnect.server.view.CallMonitorPanel;
import com.studyconnect.server.view.DataTablePanel;
import com.studyconnect.server.view.FilePanel;
import com.studyconnect.server.view.ServerFrame;
import com.studyconnect.server.view.ServerTheme;
import com.studyconnect.server.view.SettingsPanel;
import com.studyconnect.server.view.DocumentAdminPanel;
import com.studyconnect.server.view.DocumentStatsPanel;
import com.studyconnect.server.model.dao.DocumentAdminDAO;
import com.studyconnect.server.model.dao.DocumentStatsDAO;
import com.studyconnect.server.model.dao.DocumentStatsStore;
import com.studyconnect.server.service.DocumentStatsService;
import com.studyconnect.server.service.StatsTimeline;
import com.studyconnect.server.util.CsvWriter;
import com.studyconnect.common.dto.StatsPointDTO;
import java.awt.Component;
import java.awt.GridLayout;

import javax.swing.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;


public class ServerController implements ServerEventListener {
    private static final int LIST_LIMIT = 1000;
    private static final int CALL_HISTORY_LIMIT = 300;

    private final ServerFrame view;
    private final UserDAO userDAO = new UserDAO();
    private final PostDAO postDAO = new PostDAO();
    private final CommentDAO commentDAO = new CommentDAO();
    private final MessageDAO messageDAO = new MessageDAO();
    private final FollowDAO followDAO = new FollowDAO();
    private final PostAttachmentDAO attachmentDAO = new PostAttachmentDAO();
    private final CallHistoryDAO callHistoryDAO = new CallHistoryDAO();
    private final AiMonitorDAO aiMonitorDAO = new AiMonitorDAO();
    private final GroupChatDAO groupChatDAO = new GroupChatDAO();
    private final StudyGroupDAO studyGroupDAO = new StudyGroupDAO(groupChatDAO);
    private final DocumentDAO documentDAO = new DocumentDAO();
    private final DocumentAdminDAO documentAdminDAO = new DocumentAdminDAO();
    private int libraryGeneration;
    private final GroupCallHistoryDAO groupCallHistoryDAO = new GroupCallHistoryDAO();
    private final AuthService authService = new AuthService();
    private final PostService postService = new PostService();
    private final CommentService commentService = new CommentService();
    private final RbacDAO rbacDAO = new RbacDAO();
    private final AuditLogDAO auditLogDAO = new AuditLogDAO();
    private final SecurityEventDAO securityEventDAO = new SecurityEventDAO();
    private final PermissionService permissionService = PermissionService.getDefault();
    private final AuditService auditService = AuditService.getDefault();
    private final com.studyconnect.server.security.SecurityEventThrottle transferEventThrottle =
            new com.studyconnect.server.security.SecurityEventThrottle(60_000);
    private final ModerationDAO moderationDAO = new ModerationDAO();
    private final RoleManagementService roleService =
            new RoleManagementService(rbacDAO, userDAO, permissionService, auditService);
    private final AdminConsoleService adminConsole =
            new AdminConsoleService(authService, userDAO, permissionService, auditService, roleService);
    /** Trang cần đăng nhập quản trị và một trong các quyền tương ứng; trang khác dành cho người vận hành. */
    private static final Map<String, Set<Permission>> PAGE_PERMISSIONS = Map.of(
            ServerFrame.USERS_PAGE, Set.of(Permission.USER_VIEW),
            ServerFrame.CONTENT_PAGE, Set.of(Permission.CONTENT_MODERATE, Permission.REPORT_VIEW),
            ServerFrame.COMMUNICATION_PAGE, Set.of(Permission.CALL_MANAGE),
            ServerFrame.FILES_PAGE, Set.of(Permission.DOCUMENT_MANAGE),
            ServerFrame.AI_PAGE, Set.of(Permission.AI_MONITOR),
            ServerFrame.ROLES_PAGE, Set.of(Permission.ROLE_MANAGE, Permission.PERMISSION_MANAGE),
            ServerFrame.AUDIT_PAGE, Set.of(Permission.AUDIT_LOG_VIEW, Permission.SECURITY_VIEW),
            ServerFrame.MODERATION_PAGE, Set.of(Permission.REPORT_VIEW, Permission.MODERATION_HISTORY_VIEW));
    private volatile AdminSession adminSession;
    private boolean loginInProgress;
    private final Timer adminIdleTimer;
    private final Set<String> loading = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean logsChanged = new AtomicBoolean(true);
    private final Map<Long, String> usernames = new ConcurrentHashMap<>();
    private final Consumer<ServerLog.Entry> logListener;
    private final Timer refreshTimer;
    private final Timer liveTimer;

    private volatile TCPServer server;
    private volatile FileTransferServer fileTransferServer;
    private volatile InternalAiHttpServer aiHttpServer;
    private volatile String aiHttpError = "Server chưa khởi động";
    private volatile long startedAt;
    private boolean transitioning;
    private boolean tcpStoppedWhileStarting;
    private boolean stopRequestedWhileStarting;
    private Runnable afterStopWhileStarting;
    private String currentPage = ServerFrame.DASHBOARD_PAGE;

    public ServerController(ServerFrame view) {
        if (view == null) throw new IllegalArgumentException("ServerFrame không được null");
        this.view = view;
        logListener = entry -> {
            logsChanged.set(true);
            view.appendLog(entry.message());
        };
        ServerLog.getInstance().addListener(logListener);
        initializeEvents();
        initializeActions();
        refreshTimer = new Timer(5_000, event -> refreshPeriodic());
        refreshTimer.setCoalesce(true);
        refreshTimer.start();
        liveTimer = new Timer(1_000, event -> refreshLive());
        liveTimer.setCoalesce(true);
        liveTimer.start();
        adminIdleTimer = new Timer(30_000, event -> {
            AdminSession session = adminSession;
            if (session != null && session.expired()) endAdminSession(true);
        });
        adminIdleTimer.start();
        initializeAdminAccess();
        view.getSettingsPanel().setConfig(ServerConfig.current());
        refreshDashboard();
        refreshUsers();
    }


    private void initializeEvents() {
        view.addStartListener(event -> startServer());
        view.addStopListener(event -> stopServer(null));
        view.addClearLogListener(event -> view.clearLog());
        view.addUserRefreshListener(event -> refreshUsers());
        view.addUserDetailListener(event -> showUserDetail());
        view.addUserStatusListener(event -> toggleSelectedUserStatus());
        view.addUserRoleListener(event -> manageSelectedUserRoles());
        view.getNetworkPanel().setDisconnectListener(id -> {
            TCPServer current = server;
            if (current == null) return;
            runPrivileged("Không thể ngắt kết nối", Permission.SESSION_MANAGE, (access, actor) -> {
                boolean closed = current.disconnectClient(id);
                adminLog(closed ? "Đã ngắt kết nối " + id : "Kết nối đã đóng trước đó: " + id);
                auditService.success(actor, "CONNECTION_DISCONNECT", "CONNECTION", id,
                        closed ? "Ngắt kết nối từ GUI Server" : "Kết nối đã đóng trước đó");
            }, this::refreshNetwork);
        });
        view.addPageChangeListener(page -> {
            currentPage = page;
            refreshPage(page);
        });
        view.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                refreshTimer.stop();
                liveTimer.stop();
                adminIdleTimer.stop();
                ServerLog.getInstance().removeListener(logListener);
                stopServer(() -> {
                    ServerLog.getInstance().close();
                    view.dispose();
                    System.exit(0);
                });
            }
        });
    }

    private void refreshPage(String page) {
        Set<Permission> needed = PAGE_PERMISSIONS.get(page);
        if (needed == null) {
            loadPage(page);
            return;
        }
        // Kiểm tra lại quyền ở database trước khi tải dữ liệu của trang quản trị.
        AdminSession session = adminSession;
        new SwingWorker<UserAccess, Void>() {
            @Override
            protected UserAccess doInBackground() throws Exception {
                UserAccess access = adminConsole.require(session, null);
                if (!hasAny(access, needed)) throw PermissionService.denied(needed.iterator().next());
                return access;
            }

            @Override
            protected void done() {
                try {
                    get();
                    updateAdminIdentity();
                    if (page.equals(currentPage)) loadPage(page);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    handleAdminFailure(exception.getCause());
                    if (page.equals(currentPage)) view.openPage(ServerFrame.DASHBOARD_PAGE);
                }
            }
        }.execute();
    }

    private void loadPage(String page) {
        switch (page) {
            case ServerFrame.DASHBOARD_PAGE -> refreshDashboard();
            case ServerFrame.NETWORK_PAGE -> refreshNetwork();
            case ServerFrame.USERS_PAGE -> {
                refreshUsers();
                refreshFollows();
                refreshMemberships();
            }
            case ServerFrame.CONTENT_PAGE -> refreshContent();
            case ServerFrame.COMMUNICATION_PAGE -> refreshCommunication();
            case ServerFrame.FILES_PAGE -> {
                refreshFiles();
                refreshTransfers();
            }
            case ServerFrame.AI_PAGE -> refreshAi();
            case ServerFrame.LOGS_PAGE -> refreshLogs();
            case ServerFrame.SETTINGS_PAGE -> view.getSettingsPanel().setConfig(ServerConfig.current());
            case ServerFrame.ROLES_PAGE -> refreshRoles();
            case ServerFrame.AUDIT_PAGE -> refreshAudit();
            case ServerFrame.MODERATION_PAGE -> refreshModeration();
            default -> {
            }
        }
    }


    private void refreshPeriodic() {
        if (ServerFrame.DASHBOARD_PAGE.equals(currentPage)) refreshDashboard();
        if (ServerFrame.AI_PAGE.equals(currentPage) && canView(currentPage)) refreshAiOverview();
    }


    private void refreshLive() {
        if (!canView(currentPage)) return;
        switch (currentPage) {
            case ServerFrame.NETWORK_PAGE -> refreshNetwork();
            case ServerFrame.COMMUNICATION_PAGE -> refreshActiveCalls();
            case ServerFrame.FILES_PAGE -> refreshTransfers();
            case ServerFrame.LOGS_PAGE -> {
                if (logsChanged.get()) refreshLogs();
            }
            default -> {
            }
        }
    }

    private void initializeActions() {
        view.getFollowPanel().addAction("Làm mới", false, false, ignored -> refreshFollows());
        view.getMembershipPanel().addAction("Làm mới", false, false, ignored -> refreshMemberships());

        DataTablePanel<AdminPostDTO> posts = view.getContentPanel().posts();
        posts.addAction("Làm mới", false, false, ignored -> refreshContent());
        posts.addAction("Chi tiết", false, true, this::showPostDetail);
        posts.setDoubleClickAction(this::showPostDetail);
        posts.addAction("Ẩn bài viết", false, true, post -> moderatePost(post, "HIDDEN"));
        posts.addAction("Khôi phục", false, true, post -> moderatePost(post, "VISIBLE"));
        posts.addAction("Xóa", true, true, post -> moderatePost(post, "DELETED"));

        DataTablePanel<AdminCommentDTO> comments = view.getContentPanel().comments();
        comments.addAction("Làm mới", false, false, ignored -> refreshContent());
        comments.addAction("Chi tiết", false, true, this::showCommentDetail);
        comments.setDoubleClickAction(this::showCommentDetail);
        comments.addAction("Ẩn bình luận", false, true, comment -> moderateComment(comment, "HIDDEN"));
        comments.addAction("Khôi phục", false, true, comment -> moderateComment(comment, "VISIBLE"));
        comments.addAction("Xóa", true, true, comment -> moderateComment(comment, "DELETED"));

        view.getContentPanel().likes().addAction("Làm mới", false, false, ignored -> refreshContent());
        view.getContentPanel().studyGroups().addAction("Làm mới", false, false, ignored -> refreshContent());
        view.getContentPanel().studyPosts().addAction("Làm mới", false, false, ignored -> refreshContent());
        DataTablePanel<DocumentDAO.AdminDocumentRow> documents = view.getContentPanel().documents();
        documents.addAction("Làm mới", false, false, ignored -> refreshContent());
        documents.addAction("Chi tiết", false, true, this::showDocumentDetail);
        documents.setDoubleClickAction(this::showDocumentDetail);
        documents.addAction("Ẩn tài liệu", false, true, doc -> moderateDocument(doc.id(), doc.title(), doc.status(), "HIDDEN"));
        documents.addAction("Hiện lại", false, true, doc -> moderateDocument(doc.id(), doc.title(), doc.status(), "ACTIVE"));
        documents.addAction("Xóa (mềm)", true, true, doc -> moderateDocument(doc.id(), doc.title(), doc.status(), "DELETED"));
        initializeModerationActions();

        view.getCommunicationPanel().messages().addAction("Làm mới", false, false,
                ignored -> refreshMessages());
        initializeCallActions(view.getCommunicationPanel().audioCalls(), "AUDIO");
        initializeCallActions(view.getCommunicationPanel().videoCalls(), "VIDEO");
        view.getCommunicationPanel().groups().addAction("Làm mới", false, false, ignored -> refreshCommunication());
        var groupCalls = view.getCommunicationPanel().groupCalls();
        groupCalls.active().addAction("Chi tiết", false, true, call -> ServerTheme.showDetail(view,
                "Cuộc gọi nhóm", com.studyconnect.server.view.GroupCallMonitorPanel.detailText(call)));
        groupCalls.active().addAction("Kết thúc cuộc gọi nhóm", true, true, this::endGroupCall);
        groupCalls.history().addAction("Làm mới", false, false, ignored -> refreshGroupCallHistory());
        groupCalls.history().addAction("Chi tiết", false, true, call -> ServerTheme.showDetail(view,
                "Cuộc gọi nhóm", com.studyconnect.server.view.GroupCallMonitorPanel.detailText(call)));

        view.getFilePanel().files().addAction("Làm mới", false, false, ignored -> refreshFiles());
        view.getFilePanel().files().addAction("Chi tiết", false, true, this::showFileDetail);
        view.getFilePanel().files().setDoubleClickAction(this::showFileDetail);
        initializeLibraryActions();

        view.getAiPanel().requests().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().documents().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().services().addAction("Kiểm tra lại", false, false, ignored -> refreshAi());
        view.getAiPanel().logs().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().jobs().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().jobs().addAction("Lập chỉ mục lại tài liệu", false, true, this::reindexFromJob);
        view.getAiPanel().errors().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().usage().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().errors().addAction("Nạp tài liệu chưa có chỉ mục", true, false, ignored -> backfillIndex());

        DataTablePanel<ServerLog.Entry> logs = view.getLogPanel().entries();
        logs.addAction("Chi tiết", false, true, entry -> ServerTheme.showDetail(view, "Nhật ký",
                entry.format()));
        logs.setDoubleClickAction(entry -> ServerTheme.showDetail(view, "Nhật ký", entry.format()));
        logs.addAction("Xuất ra file", false, false, ignored -> exportLogs());
        logs.addAction("Xóa bộ nhớ", false, false, ignored -> clearLogMemory());

        RolesPanel rolesPanel = view.getRolesPanel();
        rolesPanel.roles().addAction("Làm mới", false, false, ignored -> refreshRoles());
        rolesPanel.roles().addAction("Chi tiết", false, true,
                role -> ServerTheme.showDetail(view, "Vai trò " + role.code(), RolesPanel.roleDetail(role)));
        rolesPanel.roles().setDoubleClickAction(
                role -> ServerTheme.showDetail(view, "Vai trò " + role.code(), RolesPanel.roleDetail(role)));
        rolesPanel.roles().addAction("Tạo vai trò", true, false, ignored -> editRole(null));
        rolesPanel.roles().addAction("Sửa vai trò", false, true, this::editRole);
        rolesPanel.admins().addAction("Làm mới", false, false, ignored -> refreshRoles());
        rolesPanel.admins().addAction("Gán / thu hồi vai trò", true, true,
                user -> manageUserRoles(user.userId(), user.username()));

        AuditPanel auditPanel = view.getAuditPanel();
        auditPanel.auditLogs().addAction("Làm mới", false, false, ignored -> refreshAudit());
        auditPanel.auditLogs().addAction("Chi tiết", false, true,
                row -> ServerTheme.showDetail(view, "Nhật ký kiểm toán", AuditPanel.auditDetail(row)));
        auditPanel.auditLogs().setDoubleClickAction(
                row -> ServerTheme.showDetail(view, "Nhật ký kiểm toán", AuditPanel.auditDetail(row)));
        auditPanel.securityEvents().addAction("Làm mới", false, false, ignored -> refreshAudit());
        auditPanel.securityEvents().addAction("Chi tiết", false, true,
                row -> ServerTheme.showDetail(view, "Sự kiện bảo mật", AuditPanel.securityDetail(row)));
        auditPanel.securityEvents().setDoubleClickAction(
                row -> ServerTheme.showDetail(view, "Sự kiện bảo mật", AuditPanel.securityDetail(row)));
        auditPanel.findings().addAction("Phân tích lại", false, false, ignored -> refreshSecurityAnalysis());
        auditPanel.findings().addAction("Chi tiết", false, true,
                row -> ServerTheme.showDetail(view, "Phát hiện bảo mật", AuditPanel.findingDetail(row)));
        auditPanel.findings().setDoubleClickAction(
                row -> ServerTheme.showDetail(view, "Phát hiện bảo mật", AuditPanel.findingDetail(row)));
        auditPanel.findings().addAction("Tạo báo cáo bằng Nexora", true, false, ignored -> requestSecurityReport());
        auditPanel.windowSelector().addActionListener(event -> refreshSecurityAnalysis());
        auditPanel.securityReports().addAction("Làm mới", false, false, ignored -> refreshSecurityAnalysis());
        auditPanel.securityReports().addAction("Xem báo cáo", false, true, this::showSecurityReport);
        auditPanel.securityReports().setDoubleClickAction(this::showSecurityReport);
        auditPanel.securityReports().addAction("Xuất Markdown", false, true, this::exportSecurityReport);

        SettingsPanel settings = view.getSettingsPanel();
        settings.addSaveListener(event -> saveSettings());
        settings.addReloadListener(event -> reloadSettings());
        settings.addTestDatabaseListener(event -> testDatabase());
    }

    private void initializeCallActions(CallMonitorPanel panel, String type) {
        panel.active().addAction("Kết thúc cuộc gọi", true, true, call -> endCall(call));
        panel.history().addAction("Làm mới", false, false, ignored -> refreshCallHistory(panel, type));
    }


    
    public void startServices() {
        if (SwingUtilities.isEventDispatchThread()) startServer();
        else SwingUtilities.invokeLater(this::startServer);
    }

    
    public void stopServicesForShutdown() {
        TCPServer tcp = server;
        FileTransferServer files = fileTransferServer;
        InternalAiHttpServer ai = aiHttpServer;
        try {
            if (tcp != null) tcp.stop();
        } finally {
            try {
                if (files != null) files.stop();
            } finally {
                if (ai != null) ai.stop();
            }
        }
    }

    private void startServer() {
        TCPServer current = server;
        if (transitioning || (current != null && current.isRunning())) {
            view.appendLog("Server đang chạy");
            return;
        }
        ServerConfig config = ServerConfig.current();
        try {
            config.validate();
        } catch (IllegalArgumentException exception) {
            view.showError("Cấu hình không hợp lệ: " + exception.getMessage()
                    + "\nHãy sửa trong menu \"Cài đặt Server\".");
            return;
        }
        transitioning = true;
        tcpStoppedWhileStarting = false;
        stopRequestedWhileStarting = false;
        afterStopWhileStarting = null;
        view.setServerRunning(true);
        view.setClientCount(0);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                try {
                    int closed = callHistoryDAO.closeUnfinishedCalls();
                    if (closed > 0) serverLog("Đã đóng " + closed + " bản ghi cuộc gọi dang dở từ lần chạy trước");
                } catch (SQLException exception) {
                    ServerLog.getInstance().error(ServerLog.Category.ERROR,
                            "Không thể cập nhật lịch sử cuộc gọi dang dở: " + DatabaseConnection.rootMessage(exception));
                }
                try {
                    int closedGroupCalls = new com.studyconnect.server.model.dao.GroupCallHistoryDAO().closeUnfinishedCalls();
                    if (closedGroupCalls > 0) serverLog("Đã đóng " + closedGroupCalls + " cuộc gọi nhóm dang dở từ lần chạy trước");
                } catch (SQLException exception) {

                    ServerLog.getInstance().error(ServerLog.Category.ERROR,
                            "Không thể cập nhật lịch sử cuộc gọi nhóm (đã áp dụng migration V7 chưa?): "
                                    + DatabaseConnection.rootMessage(exception));
                }
                try {
                    com.studyconnect.server.model.database.SchemaStatus.Result schema =
                            com.studyconnect.server.model.database.SchemaStatus.read();
                    if (schema.upToDate()) {
                        serverLog(schema.describe());
                    } else {
                        ServerLog.getInstance().error(ServerLog.Category.ERROR, schema.describe());
                    }
                    permissionService.recheckRbac();
                } catch (SQLException exception) {
                    ServerLog.getInstance().error(ServerLog.Category.ERROR,
                            "Không đọc được phiên bản schema: " + DatabaseConnection.rootMessage(exception));
                }
                // TLS required mà keystore lỗi thì dừng khởi động (không chạy dạng rõ trái cấu hình).
                com.studyconnect.server.network.guard.ServerTls tls = createTls(config);
                tlsStatus = tls.status();
                if (!tls.status().ready() && tls.status().mode() != com.studyconnect.server.network.guard.ServerTls.Mode.OFF) {
                    ServerLog.getInstance().error(ServerLog.Category.ERROR, tls.status().detail());
                }
                TCPServer tcpServer = new TCPServer(config, ServerController.this);
                FileTransferServer fileServer = new FileTransferServer(config);
                tcpServer.setTls(tls);
                fileServer.setTls(tls);
                tcpServer.setConnectionRejectedListener(ServerController.this::recordConnectionRejected);
                if (tls.status().ready()) serverLog("TLS: " + tls.status().modeLabel() + " • " + tls.status().detail());

                fileServer.setDocumentListener(change -> {
                    if (tcpServer.isRunning()) tcpServer.getRequestRouter().publishDocumentChange(change);
                });
                fileServer.setFailureListener(ServerController.this::recordTransferFailure);
                var insight = tcpServer.getRequestRouter().getInsightService();
                if (insight != null) {
                    insight.setChangeListener(() -> SwingUtilities.invokeLater(() -> {
                        if (ServerFrame.MODERATION_PAGE.equals(currentPage)) refreshModeration();
                        if (ServerFrame.AUDIT_PAGE.equals(currentPage)) refreshSecurityAnalysis();
                    }));
                }
                server = tcpServer;
                fileTransferServer = fileServer;
                startedAt = System.currentTimeMillis();
                try {
                    com.studyconnect.server.model.dao.DocumentDAO libraryDao = new com.studyconnect.server.model.dao.DocumentDAO();
                    InternalAiHttpServer aiServer = new InternalAiHttpServer(config,
                            tcpServer.getRequestRouter().getAiAccess(), new InternalAiHttpServer.LibrarySource() {
                                @Override
                                public java.util.Optional<com.studyconnect.common.dto.DocumentDTO> document(long id)
                                        throws SQLException {
                                    return libraryDao.findById(id, 0);
                                }

                                @Override
                                public java.util.Optional<String> storedName(long id) throws SQLException {
                                    return libraryDao.findStoredName(id);
                                }
                            });
                    aiServer.start();
                    aiHttpServer = aiServer;
                    aiHttpError = null;
                    serverLog("AI HTTP Server đang chạy tại " + aiServer.describeAddress());
                } catch (IOException | IllegalArgumentException exception) {
                    aiHttpServer = null;
                    aiHttpError = exception.getMessage();
                    ServerLog.getInstance().error(ServerLog.Category.AI,
                            "Không thể khởi động AI HTTP Server: " + exception.getMessage());
                }
                serverLog("Đang khởi động TCP Server tại " + config.getBindHost() + ":" + config.getTcpPort());
                serverLog("Đang khởi động File Server tại cổng " + config.getFilePort());
                startDaemon(fileServer::run, "studyconnect-file-server");
                startDaemon(tcpServer::run, "studyconnect-tcp-server");
                return null;
            }

            @Override
            protected void done() {
                transitioning = false;
                if (stopRequestedWhileStarting) {
                    Runnable after = afterStopWhileStarting;
                    stopRequestedWhileStarting = false;
                    afterStopWhileStarting = null;
                    stopServer(after);
                    return;
                }
                try {
                    get();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.showError("Không thể khởi động Server: " + rootMessage(exception));
                    stopServer(null);
                    return;
                }
                if (tcpStoppedWhileStarting) {
                    handleTcpStopped();
                    return;
                }
                refreshPage(currentPage);
            }
        }.execute();
    }

    private void stopServer(Runnable afterStopped) {
        if (transitioning) {
            stopRequestedWhileStarting = true;
            if (afterStopped != null) afterStopWhileStarting = afterStopped;
            return;
        }
        TCPServer tcpServer = server;
        FileTransferServer fileServer = fileTransferServer;
        InternalAiHttpServer aiServer = aiHttpServer;
        server = null;
        fileTransferServer = null;
        aiHttpServer = null;
        aiHttpError = "Server đã dừng";
        startedAt = 0;
        transitioning = true;
        view.setServerRunning(false);
        view.setClientCount(0);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                if (aiServer != null) aiServer.stop();
                if (tcpServer != null) tcpServer.stop();
                if (fileServer != null) fileServer.stop();
                return null;
            }

            @Override
            protected void done() {
                transitioning = false;
                Runnable after = afterStopped;
                if (stopRequestedWhileStarting) {
                    stopRequestedWhileStarting = false;
                    if (afterStopWhileStarting != null) after = afterStopWhileStarting;
                    afterStopWhileStarting = null;
                }
                if (after != null) {
                    after.run();
                    return;
                }
                refreshPage(currentPage);
            }
        }.execute();
    }

    private static void startDaemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }


    private void refreshDashboard() {
        if (!loading.add("dashboard")) return;
        new SwingWorker<DashboardSnapshot, Void>() {
            @Override
            protected DashboardSnapshot doInBackground() {
                TCPServer current = server;
                boolean running = current != null && current.isRunning();
                ServerConfig config = ServerConfig.current();
                List<ClientConnectionManager.ConnectionSnapshot> connections =
                        current == null ? Collections.emptyList() : current.getConnectionSnapshots();
                List<ConnectedClientDTO> clients = new ArrayList<>();
                for (ClientConnectionManager.ConnectionSnapshot connection : connections) {
                    String username = connection.userId() == null ? "Chưa xác thực"
                            : usernames.getOrDefault(connection.userId(), "User #" + connection.userId());
                    clients.add(new ConnectedClientDTO(connection.userId(), username, connection.ipAddress(),
                            connection.port(), connection.connectedAt(), connection.authenticated()));
                }

                long totalUsers = -1;
                long totalPosts = -1;
                long postsToday = -1;
                String databaseError = null;
                try {
                    long users = userDAO.countAll();
                    long posts = postDAO.countByStatus("VISIBLE");
                    long today = postDAO.countCreatedToday();
                    totalUsers = users;
                    totalPosts = posts;
                    postsToday = today;
                } catch (SQLException exception) {
                    databaseError = DatabaseConnection.rootMessage(exception);
                }

                SystemMetrics metrics = systemMetrics();
                return new DashboardSnapshot(
                        resolveLocalIp(),
                        current == null ? config.getTcpPort() : current.getPort(),
                        running,
                        connections.size(),
                        current == null ? 0 : current.getOnlineUserIds().size(),
                        totalUsers,
                        totalPosts,
                        postsToday,
                        running && startedAt > 0 ? System.currentTimeMillis() - startedAt : 0,
                        ManagementFactory.getThreadMXBean().getThreadCount(),
                        metrics.cpuPercent(),
                        metrics.usedMemory(),
                        metrics.totalMemory(),
                        clients,
                        serviceStatuses(current, databaseError)
                );
            }

            @Override
            protected void done() {
                loading.remove("dashboard");
                try {
                    view.updateDashboard(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.appendLog("Không thể cập nhật tổng quan: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private List<ServiceStatusDTO> serviceStatuses(TCPServer current, String databaseError) {
        List<ServiceStatusDTO> services = new ArrayList<>();
        boolean tcpRunning = current != null && current.isRunning();
        services.add(new ServiceStatusDTO("TCP", tcpRunning, tcpRunning
                ? "Cổng " + current.getPort() + ", " + current.getClientCount() + " kết nối" : "Đã dừng"));
        FileTransferServer fileServer = fileTransferServer;
        boolean fileRunning = fileServer != null && fileServer.isRunning();
        services.add(new ServiceStatusDTO("File", fileRunning,
                fileRunning ? "Cổng " + fileServer.getPort() : "Đã dừng"));
        services.add(udpStatus("UDP thoại", current == null ? null : current.getUdpSnapshot()));
        services.add(udpStatus("UDP video", current == null ? null : current.getVideoSnapshot()));
        services.add(new ServiceStatusDTO("AI HTTP", aiHttpServer != null,
                aiHttpServer != null ? aiHttpAddress() : valueOr(aiHttpError, "Đã dừng")));
        services.add(new ServiceStatusDTO("MySQL", databaseError == null,
                databaseError == null ? DatabaseConnection.describe() : databaseError));
        return services;
    }

    private ServiceStatusDTO udpStatus(String name, UDPServer.Snapshot snapshot) {
        boolean running = snapshot != null && snapshot.running();
        return new ServiceStatusDTO(name, running, running
                ? "Cổng " + snapshot.port() + ", " + snapshot.sessions() + " phiên" : "Đã dừng");
    }


    private void refreshNetwork() {
        TCPServer current = server;
        FileTransferServer fileServer = fileTransferServer;
        String fileInfo = fileServer == null || !fileServer.isRunning()
                ? "File Server: đã dừng."
                : "File Server: Đang chạy\nCổng: " + fileServer.getPort()
                + "  •  Kết nối đang mở: " + fileServer.getConnectionCount()
                + "\nThư mục tệp bài viết: " + fileServer.getUploadDirectory()
                + "\nThư mục ảnh đại diện: " + fileServer.getAvatarDirectory();
        view.getNetworkPanel().setSnapshots(current != null && current.isRunning(),
                current == null ? List.of() : current.getConnectionSnapshots(),
                current == null ? null : current.getUdpSnapshot(),
                current == null ? null : current.getVideoSnapshot(),
                fileInfo, usernames);
    }


    private void refreshUsers() {
        if (!loading.add("users")) return;
        view.setUserLoading(true);
        new SwingWorker<List<AdminUserDTO>, Void>() {
            @Override
            protected List<AdminUserDTO> doInBackground() throws Exception {
                TCPServer current = server;
                Set<Long> onlineIds = current == null ? Set.of() : current.getOnlineUserIds();
                List<AdminUserDTO> result = new ArrayList<>();
                for (AdminUserDTO user : userDAO.findAllForAdmin()) {
                    result.add(user.withOnline(onlineIds.contains(user.id())));
                }
                return result;
            }

            @Override
            protected void done() {
                loading.remove("users");
                view.setUserLoading(false);
                try {
                    List<AdminUserDTO> users = get();
                    usernames.clear();
                    for (AdminUserDTO user : users) usernames.put(user.id(), user.username());
                    view.setUsers(users);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.showUserError("Không thể tải người dùng: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void refreshFollows() {
        load("follows", view.getFollowPanel(), () -> followDAO.findAllForAdmin(LIST_LIMIT));
    }

    private void showUserDetail() {
        AdminUserDTO user = view.getSelectedUser();
        if (user == null) {
            view.showError("Vui lòng chọn một người dùng.");
            return;
        }
        new SwingWorker<AdminUserDetailDTO, Void>() {
            @Override
            protected AdminUserDetailDTO doInBackground() throws Exception {
                return userDAO.findAdminDetail(user.id());
            }

            @Override
            protected void done() {
                try {
                    view.getUserPanel().showUserDetail(view, user, get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.showError("Không thể tải chi tiết người dùng: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void toggleSelectedUserStatus() {
        AdminUserDTO user = view.getSelectedUser();
        if (user == null) {
            view.showError("Vui lòng chọn một người dùng.");
            return;
        }
        boolean locking = !"LOCKED".equalsIgnoreCase(user.status());
        String nextStatus = locking ? "LOCKED" : "ACTIVE";
        if (locking && !view.confirm("Khóa tài khoản " + user.username()
                + "?\nNgười dùng sẽ bị đăng xuất khỏi mọi thiết bị đang kết nối.")) {
            return;
        }
        runPrivileged("Không thể cập nhật trạng thái", Permission.USER_LOCK, (access, actor) -> {
            try {
                roleService.checkAccountStatusChange(access, user.id(), locking);
            } catch (SecurityException | IllegalStateException exception) {
                auditService.record(actor, locking ? "USER_LOCK" : "USER_UNLOCK", "USER", user.id(),
                        AuditService.RESULT_DENIED, exception.getMessage());
                throw exception;
            }
            if (!authService.updateAccountStatus(user.id(), nextStatus)) {
                throw new IllegalStateException("Không tìm thấy người dùng cần cập nhật.");
            }
            TCPServer current = server;
            if (locking && current != null) {
                current.revokeUser(user.id(), "Tài khoản của bạn đã bị quản trị viên khóa.");
            }
            adminLog("User #" + user.id() + " (" + user.username() + "): " + nextStatus);
            auditService.success(actor, locking ? "USER_LOCK" : "USER_UNLOCK", "USER", user.id(), user.username());
        }, this::refreshUsers);
    }

    private void manageSelectedUserRoles() {
        AdminUserDTO user = view.getSelectedUser();
        if (user == null) {
            view.showError("Vui lòng chọn một người dùng.");
            return;
        }
        manageUserRoles(user.id(), user.username());
    }


    private void refreshContent() {
        load("posts", view.getContentPanel().posts(), postDAO::findAllForAdmin);
        load("comments", view.getContentPanel().comments(), () -> commentDAO.findAllForAdmin(LIST_LIMIT));
        load("likes", view.getContentPanel().likes(), () -> postDAO.findLikesForAdmin(LIST_LIMIT));
        load("study-groups", view.getContentPanel().studyGroups(), () -> studyGroupDAO.findForAdmin(LIST_LIMIT));
        load("study-posts", view.getContentPanel().studyPosts(), () -> studyGroupDAO.findPostsForAdmin(LIST_LIMIT));
        load("documents", view.getContentPanel().documents(), () -> documentDAO.findForAdmin(LIST_LIMIT));
    }

    private void refreshMemberships() {
        load("memberships", view.getMembershipPanel(), () -> groupChatDAO.findMembershipsForAdmin(LIST_LIMIT));
    }

    private void showDocumentDetail(DocumentDAO.AdminDocumentRow doc) {
        ServerTheme.showDetail(view, "Tài liệu #" + doc.id(),
                "Tiêu đề: " + doc.title()
                        + "\nMôn học: " + valueOr(doc.subject(), "--")
                        + "\nTệp: " + doc.originalName() + " (" + doc.mimeType() + ", "
                        + ServerTheme.formatBytes(doc.sizeBytes()) + ")"
                        + "\nTên lưu trữ: " + doc.storedName()
                        + "\nNgười tải lên: " + doc.uploaderName() + " (#" + doc.uploaderId() + ")"
                        + "\nChia sẻ: " + com.studyconnect.server.view.ContentPanel.shareText(doc)
                        + "\nTrạng thái: " + com.studyconnect.server.view.ContentPanel.documentStatusText(doc.status())
                        + "\nLượt tải: " + doc.downloadCount() + "  •  Báo cáo đang mở: " + doc.openReports()
                        + "\nTạo lúc: " + ServerTheme.formatTime(doc.createdAt())
                        + "\nSửa lúc: " + ServerTheme.formatTime(doc.updatedAt()));
    }

    private DocumentService offlineDocumentService() {
        return new DocumentService(documentDAO, studyGroupDAO,
                ServerConfig.current().getMaxLibraryMb() * 1024L * 1024L);
    }

    private void moderateDocument(long documentId, String title, String currentStatus, String status) {
        if (status.equals(currentStatus)) {
            view.showInfo("Tài liệu đã ở trạng thái này.");
            return;
        }
        String action = switch (status) {
            case "HIDDEN" -> "Ẩn";
            case "ACTIVE" -> "Hiện lại";
            default -> "Xóa mềm";
        };
        if (!view.confirm(action + " tài liệu #" + documentId + " \"" + title + "\"?"
                + "\nTệp trên đĩa và dòng dữ liệu được giữ nguyên; có thể khôi phục."
                + ("ACTIVE".equals(status) ? "" : "\nCác báo cáo đang mở của tài liệu sẽ được đánh dấu đã xử lý."))) {
            return;
        }
        String note = askModerationNote("ACTIVE".equals(status));
        if (note == null) return;
        changeContentStatus("Không thể cập nhật tài liệu", ReportDTO.TARGET_DOCUMENT, documentId,
                "ACTIVE".equals(status) ? "VISIBLE" : status, note,
                "Tài liệu #" + documentId + ": " + currentStatus + " -> " + status);
    }

    private void showPostDetail(AdminPostDTO post) {
        ServerTheme.showDetail(view, "Bài viết #" + post.id(),
                "Tiêu đề: " + post.title()
                        + "\nTác giả: " + post.authorName() + " (#" + post.authorId() + ")"
                        + "\nChủ đề: " + valueOr(post.subject(), "--")
                        + "\nTrạng thái: " + post.status()
                        + "\nTạo lúc: " + ServerTheme.formatTime(post.createdAt())
                        + "\nSửa lúc: " + ServerTheme.formatTime(post.updatedAt())
                        + "\nLượt thích: " + post.likeCount() + "  •  Bình luận: " + post.commentCount()
                        + "  •  Tệp: " + post.attachmentCount()
                        + "\n\n" + valueOr(post.content(), ""));
    }

    private void showCommentDetail(AdminCommentDTO comment) {
        ServerTheme.showDetail(view, "Bình luận #" + comment.id(),
                "Bài viết: #" + comment.postId() + " " + comment.postTitle()
                        + "\nNgười viết: " + comment.authorName() + " (#" + comment.authorId() + ")"
                        + "\nTrả lời bình luận: " + (comment.parentCommentId() == null ? "--"
                        : "#" + comment.parentCommentId())
                        + "\nTrạng thái: " + comment.status()
                        + "\nThời gian: " + ServerTheme.formatTime(comment.createdAt())
                        + "\n\n" + valueOr(comment.content(), ""));
    }

    private void moderatePost(AdminPostDTO post, String status) {
        if (status.equals(post.status())) {
            view.showInfo("Bài viết đã ở trạng thái này.");
            return;
        }
        if (!view.confirm("Chuyển bài viết #" + post.id() + " sang trạng thái " + status + "?"
                + "\nClient đang mở sẽ được cập nhật và tác giả nhận thông báo."
                + "\nDữ liệu không bị xóa khỏi database và có thể khôi phục.")) {
            return;
        }
        String note = askModerationNote("VISIBLE".equals(status));
        if (note == null) return;
        changeContentStatus("Không thể cập nhật bài viết", ReportDTO.TARGET_POST, post.id(), status, note,
                "Bài viết #" + post.id() + ": " + post.status() + " -> " + status);
    }

    private void moderateComment(AdminCommentDTO comment, String status) {
        if (status.equals(comment.status())) {
            view.showInfo("Bình luận đã ở trạng thái này.");
            return;
        }
        if (!view.confirm("Chuyển bình luận #" + comment.id() + " sang trạng thái " + status + "?"
                + "\nDữ liệu không bị xóa khỏi database và có thể khôi phục.")) {
            return;
        }
        String note = askModerationNote("VISIBLE".equals(status));
        if (note == null) return;
        changeContentStatus("Không thể cập nhật bình luận", ReportDTO.TARGET_COMMENT, comment.id(), status, note,
                "Bình luận #" + comment.id() + ": " + comment.status() + " -> " + status);
    }


    private void refreshCommunication() {
        refreshMessages();
        load("chat-groups", view.getCommunicationPanel().groups(), () -> groupChatDAO.findGroupsForAdmin(LIST_LIMIT));
        refreshGroupCallHistory();
        refreshActiveCalls();
        refreshCallHistory(view.getCommunicationPanel().audioCalls(), "AUDIO");
        refreshCallHistory(view.getCommunicationPanel().videoCalls(), "VIDEO");
    }

    private void refreshMessages() {
        load("messages", view.getCommunicationPanel().messages(), () -> messageDAO.findAllForAdmin(LIST_LIMIT));
    }

    private void refreshCallHistory(CallMonitorPanel panel, String type) {
        load("calls-" + type, panel.history(), () -> callHistoryDAO.findAllForAdmin(type, CALL_HISTORY_LIMIT));
    }


    private void refreshActiveCalls() {
        TCPServer current = server;
        List<CallDTO> calls = current == null ? List.of() : current.getRequestRouter().getActiveCalls();
        List<CallDTO> audio = new ArrayList<>();
        List<CallDTO> video = new ArrayList<>();
        for (CallDTO call : calls) {
            if ("VIDEO".equalsIgnoreCase(call.getType())) video.add(call);
            else audio.add(call);
        }
        CallMonitorPanel audioPanel = view.getCommunicationPanel().audioCalls();
        CallMonitorPanel videoPanel = view.getCommunicationPanel().videoCalls();
        audioPanel.active().setItems(audio);
        videoPanel.active().setItems(video);
        audioPanel.setRelayStatus(relayText("UDP Audio Relay", current == null ? null : current.getUdpSnapshot()));
        videoPanel.setRelayStatus(relayText("UDP Video Relay", current == null ? null : current.getVideoSnapshot()));
        var groupPanel = view.getCommunicationPanel().groupCalls();
        if (current == null) {
            groupPanel.active().setItems(List.of());
            groupPanel.setRelayStatus("Cuộc gọi nhóm: Server chưa chạy.");
        } else {
            groupPanel.active().setItems(current.getRequestRouter().getActiveGroupCalls());
            GroupMediaRouter media = current.getRequestRouter().getGroupMediaRouter();
            groupPanel.setRelayStatus("Gọi nhóm dùng chung relay UDP " + ServerConfig.current().getAudioUdpPort()
                    + " (thoại) / " + ServerConfig.current().getVideoUdpPort() + " (video)  •  Tối đa "
                    + current.getRequestRouter().getGroupCallService().getMaxParticipants() + " người/cuộc gọi"
                    + "  •  Đang gọi: " + media.activeCalls() + " cuộc, " + media.activeParticipants() + " người"
                    + "  •  Gói chuyển tiếp/loại bỏ: " + media.forwardedPackets() + " / " + media.droppedPackets());
        }
    }

    private void refreshGroupCallHistory() {
        load("group-calls", view.getCommunicationPanel().groupCalls().history(),
                () -> groupCallHistoryDAO.findRecentForAdmin(CALL_HISTORY_LIMIT));
    }

    private void endGroupCall(GroupCallDTO call) {
        TCPServer current = server;
        if (current == null) return;
        if (!view.confirm("Kết thúc cuộc gọi nhóm " + call.getCallId() + " của nhóm \"" + call.getGroupName()
                + "\" cho mọi người tham gia?")) {
            return;
        }
        runAudited("Không thể kết thúc cuộc gọi nhóm", Permission.CALL_MANAGE, "GROUP_CALL_END", "GROUP_CALL",
                call.getCallId(), "Nhóm #" + call.getGroupId(), () -> {
            current.getRequestRouter().endGroupCallByAdmin(call.getCallId());
            adminLog("Kết thúc cuộc gọi nhóm " + call.getCallId() + " (nhóm #" + call.getGroupId() + ")");
        }, this::refreshCommunication);
    }

    private String relayText(String name, UDPServer.Snapshot snapshot) {
        if (snapshot == null) return name + ": đã dừng (Server chưa chạy).";
        return name + ": " + (snapshot.running() ? "đang chạy" : "đã dừng") + " tại cổng " + snapshot.port()
                + "  •  Phiên: " + snapshot.sessions()
                + "  •  Packet nhận/gửi/loại bỏ: " + snapshot.receivedPackets() + " / " + snapshot.sentPackets()
                + " / " + snapshot.droppedPackets();
    }

    private void endCall(CallDTO call) {
        TCPServer current = server;
        if (current == null) return;
        if (!view.confirm("Kết thúc cuộc gọi " + call.getCallId() + " giữa "
                + valueOr(call.getCallerName(), "User #" + call.getCallerId()) + " và "
                + valueOr(call.getCalleeName(), "User #" + call.getCalleeId()) + "?")) {
            return;
        }
        runAudited("Không thể kết thúc cuộc gọi", Permission.CALL_MANAGE, "CALL_END", "CALL", call.getCallId(),
                "User #" + call.getCallerId() + " - User #" + call.getCalleeId(),
                () -> current.getRequestRouter().endCallByAdmin(call.getCallId()), this::refreshCommunication);
    }


    private void refreshFiles() {
        refreshLibrary();
        load("files", view.getFilePanel().files(), () -> {
            Path uploadDirectory = Paths.get(ServerConfig.current().getUploadDirectory()).toAbsolutePath().normalize();
            List<FilePanel.FileRow> rows = new ArrayList<>();
            for (AdminFileDTO file : attachmentDAO.findAllForAdmin()) {
                rows.add(new FilePanel.FileRow(file, existsOnDisk(file.storagePath(), uploadDirectory)));
            }
            return rows;
        });
    }

    // ===== Thư viện tài liệu: quản lý, thống kê, quota, trùng lặp (Giai đoạn 3) =====

    /** Thống kê của Server đang chạy (dùng chung bộ nhớ đệm), hoặc bản ngoại tuyến khi Server dừng. */
    private DocumentStatsService documentStats() {
        TCPServer current = server;
        if (current != null && current.isRunning()) {
            DocumentService live = current.getRequestRouter().getDocumentService();
            if (live != null && live.getStats() != null) return live.getStats();
        }
        return new DocumentStatsService(new DocumentStatsDAO(documentDAO),
                DocumentStatsService.settingsFrom(ServerConfig.current()));
    }

    private void initializeLibraryActions() {
        FilePanel files = view.getFilePanel();
        DocumentAdminPanel library = files.library();
        library.setQueryListener(this::queryLibrary);
        library.addAction("Làm mới", false, false, ignored -> library.refresh());
        library.addAction("Chi tiết", false, true, this::showLibraryDetail);
        library.setDoubleClickAction(this::showLibraryDetail);
        library.addAction("Ẩn tài liệu", false, true, row -> moderateDocument(row.document().id(),
                row.document().title(), row.document().status(), "HIDDEN"));
        library.addAction("Hiện lại", false, true, row -> moderateDocument(row.document().id(),
                row.document().title(), row.document().status(), "ACTIVE"));
        library.addAction("Xóa (mềm)", false, true, row -> moderateDocument(row.document().id(),
                row.document().title(), row.document().status(), "DELETED"));
        library.addAction("Hạn chế tải lên", false, true, row -> restrictUploads(row.document().uploaderId(),
                row.document().uploaderName()));
        library.addAction("Xuất CSV", false, false, ignored -> exportLibraryCsv());

        DocumentStatsPanel stats = files.libraryStats();
        stats.setRefreshAction(this::refreshLibraryStats);
        stats.setExportAction(points -> exportTimelineCsv(points));

        DataTablePanel<DocumentAdminDAO.UserUsage> usage = files.usage();
        usage.addAction("Làm mới", false, false, ignored -> refreshLibraryUsage());
        usage.addAction("Xem tài liệu", false, true, row -> {
            files.showLibraryTab();
            library.setUploaderFilter(row.userId(), valueOr(row.name(), row.username()));
        });
        usage.addAction("Đặt quota", true, true, this::editQuota);
        usage.addAction("Về mặc định", false, true, this::resetQuota);
        usage.addAction("Hạn chế tải lên", false, true, row -> restrictUploads(row.userId(),
                valueOr(row.name(), row.username())));
        usage.addAction("Xuất CSV", false, false, ignored -> exportTableCsv(usage, "studyconnect-dung-luong-tai-lieu.csv",
                "usage"));
        usage.setDoubleClickAction(this::editQuota);

        DataTablePanel<DocumentAdminDAO.DuplicateGroup> duplicates = files.duplicates();
        duplicates.addAction("Làm mới", false, false, ignored -> refreshLibraryDuplicates());
        duplicates.addAction("Xem các bản", true, true, row -> {
            files.showLibraryTab();
            library.showHash(row.sha256());
        });
        duplicates.setDoubleClickAction(row -> {
            files.showLibraryTab();
            library.showHash(row.sha256());
        });
        duplicates.addAction("Xuất CSV", false, false, ignored -> exportTableCsv(duplicates,
                "studyconnect-tai-lieu-trung.csv", "duplicates"));
        files.addTabChangeListener(this::refreshSelectedLibraryTab);
    }

    private void refreshLibrary() {
        ServerConfig config = ServerConfig.current();
        view.getFilePanel().setDefaultQuota(config.getLibraryQuotaMb() * 1024L * 1024L, config.getLibraryDailyUploads());
        view.getFilePanel().library().refresh();
        refreshSelectedLibraryTab();
    }

    private void refreshSelectedLibraryTab() {
        if (!ServerFrame.FILES_PAGE.equals(currentPage) || !canView(currentPage)) return;
        Component selected = view.getFilePanel().selectedTab();
        if (selected == view.getFilePanel().libraryStats()) refreshLibraryStats();
        else if (selected == view.getFilePanel().usage()) refreshLibraryUsage();
        else if (selected == view.getFilePanel().duplicates()) refreshLibraryDuplicates();
    }

    private void queryLibrary(DocumentAdminDAO.Filter filter) {
        if (!canView(ServerFrame.FILES_PAGE)) return;
        DocumentAdminPanel panel = view.getFilePanel().library();
        int generation = ++libraryGeneration;
        panel.setLoading();
        new SwingWorker<DocumentAdminDAO.Page<DocumentAdminPanel.Row>, Void>() {
            @Override
            protected DocumentAdminDAO.Page<DocumentAdminPanel.Row> doInBackground() throws Exception {
                DocumentAdminDAO.Page<DocumentAdminDAO.LibraryRow> page = documentAdminDAO.findDocuments(filter);
                Path directory = Paths.get(ServerConfig.current().getLibraryDirectory()).toAbsolutePath().normalize();
                List<DocumentAdminPanel.Row> rows = new ArrayList<>();
                for (DocumentAdminDAO.LibraryRow row : page.items()) rows.add(new DocumentAdminPanel.Row(row,
                        storedInLibrary(directory, row.storedName())));
                return new DocumentAdminDAO.Page<>(rows, page.total());
            }

            @Override
            protected void done() {
                if (generation != libraryGeneration) return;
                try {
                    DocumentAdminDAO.Page<DocumentAdminPanel.Row> page = get();
                    panel.setPage(page.items(), page.total(), filter.offset());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    panel.showError("Không thể tải thư viện tài liệu: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private static boolean storedInLibrary(Path directory, String storedName) {
        try {
            Path file = directory.resolve(storedName).normalize();
            return file.startsWith(directory) && Files.isRegularFile(file);
        } catch (InvalidPathException exception) {
            return false;
        }
    }

    private void showLibraryDetail(DocumentAdminPanel.Row row) {
        DocumentAdminDAO.LibraryRow doc = row.document();
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                DocumentAdminDAO.AccessSummary access = documentAdminDAO.accessSummary(doc.id());
                List<DocumentAdminDAO.LibraryRow> same = new ArrayList<>();
                if (doc.duplicates() > 0) {
                    for (DocumentAdminDAO.LibraryRow other : documentAdminDAO.findDocuments(new DocumentAdminDAO.Filter(
                            doc.sha256(), null, null, null, false, false, 0, DocumentAdminDAO.Sort.OLDEST, 0, 50)).items()) {
                        if (other.id() != doc.id() && !"DELETED".equals(other.status())) same.add(other);
                    }
                }
                return DocumentAdminPanel.detail(doc, access, same);
            }

            @Override
            protected void done() {
                try {
                    ServerTheme.showDetail(view, "Tài liệu #" + doc.id(), get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.showError("Không thể tải chi tiết tài liệu: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void refreshLibraryStats() {
        if (!canView(ServerFrame.FILES_PAGE) || !loading.add("library-stats")) return;
        DocumentStatsPanel panel = view.getFilePanel().libraryStats();
        DocumentStatsPanel.Range range = panel.getRange();
        panel.setLoading();
        record Snapshot(DocumentAdminDAO.Overview overview, long openReports, long usable, long total, long downloads30,
                        boolean detailed, List<StatsPointDTO> timeline, List<DocumentStatsPanel.TopUploader> uploaders,
                        List<DocumentStatsPanel.TopDocument> documents) {
        }
        new SwingWorker<Snapshot, Void>() {
            @Override
            protected Snapshot doInBackground() throws Exception {
                DocumentStatsService stats = documentStats();
                List<StatsPointDTO> timeline = switch (range) {
                    case DAYS -> stats.timeline(StatsTimeline.Granularity.DAY, 14, 0);
                    case WEEKS -> stats.timeline(StatsTimeline.Granularity.WEEK, 12, 0);
                    case MONTHS -> stats.timeline(StatsTimeline.Granularity.MONTH, 12, 0);
                };
                List<DocumentAdminDAO.UserUsage> usage = new ArrayList<>(documentAdminDAO.userUsage(LIST_LIMIT));
                usage.sort(java.util.Comparator.comparingLong(DocumentAdminDAO.UserUsage::active).reversed());
                List<DocumentStatsPanel.TopUploader> uploaders = new ArrayList<>();
                for (DocumentAdminDAO.UserUsage row : usage.subList(0, Math.min(10, usage.size()))) {
                    if (row.documents() == 0) continue;
                    uploaders.add(new DocumentStatsPanel.TopUploader(row.userId(), valueOr(row.name(), row.username()),
                            row.active(), row.usedBytes(), row.downloads()));
                }
                List<DocumentStatsPanel.TopDocument> documents = new ArrayList<>();
                for (DocumentAdminDAO.LibraryRow row : documentAdminDAO.findDocuments(new DocumentAdminDAO.Filter(null,
                        "ACTIVE", null, null, false, false, 0, DocumentAdminDAO.Sort.DOWNLOADS, 0, 10)).items()) {
                    documents.add(new DocumentStatsPanel.TopDocument(row.id(), row.title(), row.uploaderName(),
                            row.downloads(), row.views()));
                }
                return new Snapshot(documentAdminDAO.overview(), documentDAO.countOpenReports(), stats.usableSpace(),
                        stats.totalSpace(), stats.getStore().countedSince(DocumentStatsStore.Kind.DOWNLOAD, 0,
                        30L * 24 * 3600), stats.getStore().detailedStats(), timeline, uploaders, documents);
            }

            @Override
            protected void done() {
                loading.remove("library-stats");
                try {
                    Snapshot data = get();
                    panel.setData(data.overview(), data.openReports(), data.usable(), data.total(), data.downloads30(),
                            data.detailed(), data.timeline(), data.uploaders(), data.documents());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    panel.showError("Không thể tải thống kê tài liệu: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void refreshLibraryUsage() {
        load("library-usage", view.getFilePanel().usage(), () -> documentAdminDAO.userUsage(LIST_LIMIT));
    }

    private void refreshLibraryDuplicates() {
        load("library-duplicates", view.getFilePanel().duplicates(), () -> documentAdminDAO.duplicates(LIST_LIMIT));
    }

    private void editQuota(DocumentAdminDAO.UserUsage row) {
        ServerConfig config = ServerConfig.current();
        JTextField total = new JTextField(row.quotaMb() == null ? "" : String.valueOf(row.quotaMb()), 10);
        JTextField daily = new JTextField(row.quotaDailyUploads() == null ? "" : String.valueOf(row.quotaDailyUploads()), 10);
        JTextField note = new JTextField(row.quotaNote() == null ? "" : row.quotaNote(), 28);
        JPanel form = new JPanel(new GridLayout(0, 1, 0, 4));
        form.add(new JLabel("Người dùng: " + valueOr(row.name(), row.username()) + " (#" + row.userId() + "), đang dùng "
                + ServerTheme.formatBytes(row.usedBytes())));
        form.add(new JLabel("Dung lượng tối đa (MB, 1–" + DocumentStatsService.MAX_QUOTA_MB + "; để trống = mặc định "
                + config.getLibraryQuotaMb() + " MB):"));
        form.add(total);
        form.add(new JLabel("Số tài liệu tải lên tối đa trong 24 giờ (1–" + DocumentStatsService.MAX_DAILY_UPLOADS
                + "; để trống = mặc định " + config.getLibraryDailyUploads() + "):"));
        form.add(daily);
        form.add(new JLabel("Ghi chú (không bắt buộc):"));
        form.add(note);
        if (JOptionPane.showConfirmDialog(view, form, "Quota thư viện tài liệu", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        Integer totalMb;
        Integer dailyUploads;
        try {
            totalMb = optionalInt(total.getText(), "Dung lượng tối đa");
            dailyUploads = optionalInt(daily.getText(), "Số tài liệu mỗi 24 giờ");
        } catch (IllegalArgumentException exception) {
            view.showError(exception.getMessage());
            return;
        }
        String detail = "Quota người dùng #" + row.userId() + ": " + (totalMb == null ? "mặc định" : totalMb + " MB")
                + ", " + (dailyUploads == null ? "mặc định" : dailyUploads + " tài liệu/24 giờ");
        runPrivileged("Không thể đặt quota", Permission.DOCUMENT_MANAGE, (access, actor) -> {
            try {
                documentStats().setQuota(row.userId(), totalMb, dailyUploads, note.getText(),
                        actor.userId() == null ? 0L : actor.userId());
            } catch (Exception exception) {
                auditService.record(actor, "DOCUMENT_QUOTA_SET", "USER", row.userId(), AuditService.RESULT_FAILED,
                        rootMessage(exception));
                throw exception;
            }
            auditService.success(actor, "DOCUMENT_QUOTA_SET", "USER", row.userId(), detail);
            adminLog(detail);
        }, this::refreshLibraryUsage);
    }

    private void resetQuota(DocumentAdminDAO.UserUsage row) {
        if (row.quotaMb() == null && row.quotaDailyUploads() == null) {
            view.showInfo("Người dùng này đang dùng quota mặc định.");
            return;
        }
        if (!view.confirm("Đưa quota của " + valueOr(row.name(), row.username()) + " về mặc định của Server?")) return;
        runAudited("Không thể đặt lại quota", Permission.DOCUMENT_MANAGE, "DOCUMENT_QUOTA_RESET", "USER", row.userId(),
                "Quota người dùng #" + row.userId() + " về mặc định",
                () -> documentStats().setQuota(row.userId(), null, null, null, 0L), this::refreshLibraryUsage);
    }

    private static Integer optionalInt(String text, String label) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) return null;
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(label + " phải là số nguyên");
        }
    }

    private void restrictUploads(long userId, String name) {
        restrictUser(userId, name, 0L, Permission.DOCUMENT_UPLOAD, () -> {
            if (ServerFrame.FILES_PAGE.equals(currentPage)) refreshSelectedLibraryTab();
        });
    }

    private Path chooseCsv(String fileName) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File(fileName));
        if (chooser.showSaveDialog(view) != JFileChooser.APPROVE_OPTION) return null;
        Path target = chooser.getSelectedFile().toPath();
        return target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".csv") ? target
                : target.resolveSibling(target.getFileName() + ".csv");
    }

    private <T> void exportTableCsv(DataTablePanel<T> table, String fileName, String kind) {
        List<Object[]> rows = table.visibleRowValues();
        if (rows.isEmpty()) {
            view.showInfo("Không có dòng nào để xuất.");
            return;
        }
        Path target = chooseCsv(fileName);
        if (target == null) return;
        List<String> header = table.columnNames();
        exportCsv(target, kind, () -> {
            CsvWriter.write(target, header, rows);
            return rows.size();
        });
    }

    private void exportTimelineCsv(List<StatsPointDTO> points) {
        if (points == null || points.isEmpty()) {
            view.showInfo("Chưa có số liệu để xuất.");
            return;
        }
        Path target = chooseCsv("studyconnect-thong-ke-tai-lieu.csv");
        if (target == null) return;
        List<Object[]> rows = new ArrayList<>();
        for (StatsPointDTO point : points) {
            rows.add(new Object[]{point.getLabel(), ServerTheme.formatTime(point.getStartMillis()), point.getUploads(),
                    point.getUploadBytes(), point.getDownloads(), point.getViews()});
        }
        exportCsv(target, "timeline", () -> {
            CsvWriter.write(target, List.of("Mốc", "Bắt đầu", "Tài liệu tải lên", "Dung lượng tải lên (byte)",
                    "Lượt tải được tính", "Lượt xem được tính"), rows);
            return rows.size();
        });
    }

    /** Xuất toàn bộ kết quả của bộ lọc hiện tại (mọi trang), tối đa 50.000 dòng. */
    private void exportLibraryCsv() {
        Path target = chooseCsv("studyconnect-thu-vien-tai-lieu.csv");
        if (target == null) return;
        DocumentAdminDAO.Filter filter = view.getFilePanel().library().currentFilter();
        exportCsv(target, "library", () -> {
            List<Object[]> rows = new ArrayList<>();
            int pageSize = DocumentAdminDAO.MAX_PAGE_SIZE;
            for (int offset = 0; offset < 50_000; offset += pageSize) {
                List<DocumentAdminDAO.LibraryRow> page = documentAdminDAO.findDocuments(filter.page(offset, pageSize)).items();
                for (DocumentAdminDAO.LibraryRow row : page) {
                    rows.add(new Object[]{row.id(), row.title(), row.subject(), row.originalName(), row.fileKind(),
                            row.sizeBytes(), row.sha256(), row.uploaderId(), row.uploaderName(), row.visibility(),
                            row.groupName(), row.status(), row.downloads(), row.views(), row.openReports(),
                            row.duplicates(), ServerTheme.formatTime(row.createdAt())});
                }
                if (page.size() < pageSize) break;
            }
            CsvWriter.write(target, List.of("ID", "Tiêu đề", "Môn học", "Tên tệp", "Loại", "Dung lượng (byte)",
                    "SHA-256", "ID người tải lên", "Người tải lên", "Phạm vi", "Nhóm", "Trạng thái", "Lượt tải",
                    "Lượt xem", "Báo cáo mở", "Bản trùng", "Tải lên lúc"), rows);
            return rows.size();
        });
    }

    private interface CsvJob {
        int write() throws Exception;
    }

    /** Xuất CSV cần quyền DOCUMENT_MANAGE và được ghi vào nhật ký kiểm toán. */
    private void exportCsv(Path target, String kind, CsvJob job) {
        runPrivileged("Không thể xuất CSV", Permission.DOCUMENT_MANAGE, (access, actor) -> {
            int count = job.write();
            auditService.success(actor, "DOCUMENT_EXPORT_CSV", "DOCUMENT_STATS", kind,
                    count + " dòng -> " + target.getFileName());
            adminLog("Đã xuất " + count + " dòng (" + kind + ") ra " + target);
            SwingUtilities.invokeLater(() -> view.showInfo("Đã xuất " + count + " dòng ra " + target));
        }, null);
    }


    private static boolean existsOnDisk(String storagePath, Path uploadDirectory) {
        if (storagePath == null || storagePath.isBlank()) return false;
        try {
            Path stored = Paths.get(storagePath).toAbsolutePath().normalize();
            return Files.isRegularFile(stored)
                    || Files.isRegularFile(uploadDirectory.resolve(stored.getFileName().toString()));
        } catch (InvalidPathException exception) {
            return false;
        }
    }

    private void showFileDetail(FilePanel.FileRow row) {
        AdminFileDTO file = row.file();
        ServerTheme.showDetail(view, "Tệp #" + file.id(),
                "Tên gốc: " + file.originalName()
                        + "\nĐịnh dạng: " + file.mimeType() + " (" + file.attachmentType() + ")"
                        + "\nDung lượng: " + ServerTheme.formatBytes(file.sizeBytes())
                        + "\nNgười tải lên: " + file.uploaderName() + " (#" + file.uploaderId() + ")"
                        + "\nBài viết: " + (file.postId() == null ? "Chưa gắn" : "#" + file.postId()
                        + " (" + file.postStatus() + ")")
                        + "\nTrạng thái: " + file.status()
                        + "\nĐường dẫn lưu: " + file.storagePath()
                        + "\nTồn tại trên đĩa: " + (row.onDisk() ? "Có" : "Không tìm thấy")
                        + "\nTạo lúc: " + ServerTheme.formatTime(file.createdAt()));
    }

    private void refreshTransfers() {
        FileTransferServer fileServer = fileTransferServer;
        DataTablePanel<FileTransferServer.TransferSnapshot> transfers = view.getFilePanel().transfers();
        transfers.setItems(fileServer == null ? List.of() : fileServer.getTransfers());
        if (fileServer == null) transfers.setStatus("File Server đang dừng.");
    }


    private void refreshAi() {
        refreshAiOverview();
        refreshAiGateway();
        TCPServer current = server;
        List<RequestStatistics.RequestRecord> aiRequests = new ArrayList<>();
        if (current != null) {
            for (ActionType action : new ActionType[]{ActionType.AI_RAG_QUERY, ActionType.AI_CHAT_SEND,
                    ActionType.AI_CHAT_RETRY}) {
                aiRequests.addAll(current.getRequestRouter().getStatistics().recent(action));
            }
            aiRequests.sort((a, b) -> Long.compare(b.time(), a.time()));
        }
        view.getAiPanel().requests().setItems(aiRequests);
        com.studyconnect.server.service.ai.AiChatService chat = current == null ? null
                : current.getRequestRouter().getAiChatService();
        if (chat == null) {
            view.getAiPanel().errors().setItems(List.of());
        } else {
            List<com.studyconnect.server.service.ai.AiGateway.ErrorEntry> errors =
                    new ArrayList<>(chat.gateway().snapshot().recentErrors());
            Collections.reverse(errors);
            view.getAiPanel().errors().setItems(errors);
        }
        load("ai-jobs", view.getAiPanel().jobs(), () -> SchemaFeatures.nexoraAi()
                ? new com.studyconnect.server.model.dao.AiJobDAO().recent(LIST_LIMIT) : List.of());
        load("ai-documents", view.getAiPanel().documents(), () -> aiMonitorDAO.findAiDocuments(LIST_LIMIT));
        load("ai-usage", view.getAiPanel().usage(), () -> SchemaFeatures.nexoraAi()
                ? new com.studyconnect.server.model.dao.AiJobDAO().usageByUser(java.time.LocalDate.now().minusDays(29), 500)
                : List.of());
        load("ai-services", view.getAiPanel().services(), this::aiServices);
        List<ServerLog.Entry> aiLogs = new ArrayList<>();
        for (ServerLog.Entry entry : ServerLog.getInstance().snapshot()) {
            if (entry.category() == ServerLog.Category.AI) aiLogs.add(entry);
        }
        Collections.reverse(aiLogs);
        view.getAiPanel().logs().setItems(aiLogs);
    }

    /** Phiên truyền tệp thất bại thành sự kiện bảo mật; gộp các lần lặp lại từ cùng IP trong 1 phút. */
    private volatile com.studyconnect.server.network.guard.ServerTls.Status tlsStatus;

    private static com.studyconnect.server.network.guard.ServerTls createTls(ServerConfig config) {
        String password = System.getenv(com.studyconnect.server.network.guard.ServerTls.PASSWORD_ENV);
        return com.studyconnect.server.network.guard.ServerTls.create(config.getTlsMode(),
                config.aiSetting("server.tls.keystore", "STUDYCONNECT_TLS_KEYSTORE"),
                password == null ? null : password.toCharArray());
    }

    /** Kết nối TCP bị từ chối vì vượt giới hạn theo IP (gộp tối đa một sự kiện mỗi phút cho mỗi IP). */
    private void recordConnectionRejected(String ip, String reason) {
        var decision = transferEventThrottle.check("CONNECTION_LIMITED|" + ip);
        if (!decision.record()) return;
        auditService.securityEvent("CONNECTION_LIMITED", AuditService.SEVERITY_MEDIUM, null, null, ip,
                com.studyconnect.server.security.SecurityEventThrottle.withSuppressed("TCP: " + reason,
                        decision.suppressed()));
    }

    private void recordTransferFailure(FileTransferServer.TransferSnapshot transfer) {
        // Lỗi do đang bảo trì là chủ ý của quản trị viên, không phải dấu hiệu tấn công.
        if (com.studyconnect.server.backup.MaintenanceMode.getDefault().enabled()) return;
        boolean upload = transfer.upload();
        // Không gửi thao tác nào: kết nối bị đóng ngay (quét cổng) hoặc bị từ chối vì đã đủ phiên truyền tệp.
        boolean noOperation = "--".equals(transfer.operation());
        if (!upload && !noOperation) return;
        boolean poolFull = noOperation && transfer.error() != null && transfer.error().startsWith("Từ chối");
        String type = upload ? "UPLOAD_REJECTED" : poolFull ? "FILE_CONNECTION_REJECTED" : "FILE_CONNECTION_ABORTED";
        String key = type + "|" + transfer.remoteHost() + "|" + transfer.userId();
        var decision = transferEventThrottle.check(key);
        if (!decision.record()) return;
        String detail = (upload ? transfer.operation() + ": " : "") + valueOr(transfer.error(), "Không rõ lý do")
                + (transfer.fileName() == null ? "" : " • tệp " + shortName(transfer.fileName()))
                + (transfer.totalBytes() > 0 ? " • " + transfer.totalBytes() + " byte" : "");
        auditService.securityEvent(type, poolFull ? AuditService.SEVERITY_MEDIUM : AuditService.SEVERITY_LOW,
                transfer.userId(), null, transfer.remoteHost(),
                com.studyconnect.server.security.SecurityEventThrottle.withSuppressed(detail, decision.suppressed()));
    }

    private static String shortName(String name) {
        return name.length() <= 80 ? name : name.substring(0, 77) + "...";
    }

    /**
     * Tổng quan Nexora AI (§24): chỉ số liệu đo được. Yêu cầu đọc từ ai_jobs (bền qua khởi động lại), hàng đợi và
     * trạng thái dịch vụ của lần chạy hiện tại, chỉ mục từ ai_document_index, nội dung học tập từ bảng V14.
     */
    private Map<String, String> aiOverviewValues(TCPServer current, FileTransferServer fileServer) {
        Map<String, String> values = new LinkedHashMap<>();
        com.studyconnect.server.service.ai.AiChatService chat = current == null ? null
                : current.getRequestRouter().getAiChatService();
        if (chat != null) {
            var settings = chat.settings();
            var health = chat.health();
            var capabilities = health == null ? null : health.capabilities();
            String model = capabilities != null && capabilities.model() != null ? capabilities.model() : settings.chatModel();
            values.put("Model đang dùng", model == null || model.isBlank() ? "Chưa cấu hình NEXORA_CHAT_MODEL"
                    : model + (capabilities == null || capabilities.modelInstalled() == null ? ""
                    : capabilities.modelInstalled() ? " (đã cài trong Ollama)" : " (chưa có trong Ollama)"));
            if (health != null) {
                health.statuses().values().forEach(status -> values.put("Dịch vụ " + status.service().label(),
                        !status.configured() ? "Chưa cấu hình địa chỉ kiểm tra"
                                : status.up() == null ? "Chưa kiểm tra"
                                : status.up() ? "Hoạt động (" + status.latencyMs() + " ms, kiểm tra lúc "
                                + ServerTheme.formatTime(status.checkedAt()) + ")" : "Không hoạt động"
                                + (status.detail() == null ? "" : " — " + status.detail())));
            }
            var snapshot = chat.gateway().snapshot();
            values.put("Hàng đợi hiện tại: đang xử lý / chờ", snapshot.running() + " / "
                    + (snapshot.queuedInteractive() + snapshot.queuedLearning() + snapshot.queuedBackground()));
            values.put("Hạn mức mỗi người dùng", settings.dailyRequestsPerUser() + " yêu cầu/ngày (hỏi đáp và học tập),"
                    + " tối đa " + settings.maxPendingPerUser() + " yêu cầu chờ cùng lúc");
        } else {
            values.put("Nexora AI", current == null ? "TCP Server đang dừng"
                    : "Chưa bật (database chưa chạy V13 hoặc không kết nối được)");
        }
        try {
            if (SchemaFeatures.nexoraAi()) {
                var store = new com.studyconnect.server.model.dao.AiJobDAO();
                long now = System.currentTimeMillis();
                values.put("Yêu cầu 24 giờ qua", jobTotals(store.summarySince(now - 86_400_000L)));
                values.put("Yêu cầu 7 ngày qua", jobTotals(store.summarySince(now - 7 * 86_400_000L)));
                values.put("Theo loại (7 ngày)", jobKinds(store.summarySince(now - 7 * 86_400_000L)));
                var index = store.indexSummary();
                values.put("Tài liệu đã lập chỉ mục / đang xử lý / lỗi", index.indexed() + " / "
                        + (index.pending() + index.indexing()) + " / " + index.failed());
                values.put("Trang đã OCR (theo kết quả workflow)", String.valueOf(index.ocrPages()));
            } else {
                values.put("Số liệu yêu cầu AI", "Chưa có (database chưa áp dụng V13)");
            }
            if (SchemaFeatures.aiLearning()) {
                var totals = new com.studyconnect.server.model.dao.InsightDAO().learningTotals();
                values.put("Đã tạo: tóm tắt / đề trắc nghiệm (câu) / bộ thẻ (thẻ)", totals.summaries() + " / "
                        + totals.quizzes() + " (" + totals.quizQuestions() + ") / " + totals.decks() + " ("
                        + totals.cards() + ")");
                values.put("Bài trắc nghiệm đã nộp / lượt ôn thẻ", totals.quizAttempts() + " / " + totals.cardReviews());
            }
        } catch (SQLException exception) {
            values.put("Số liệu database", "Không đọc được (" + DatabaseConnection.rootMessage(exception) + ")");
        }
        var insight = current == null ? null : current.getRequestRouter().getInsightService();
        if (insight != null) {
            values.put("Gợi ý kiểm duyệt (NEXORA_MODERATION_URL)", insight.settings().moderationConfigured()
                    ? stripQuery(insight.settings().moderationUrl()) : "Chưa cấu hình");
            values.put("Phân tích bảo mật (NEXORA_SECURITY_URL)", insight.settings().securityConfigured()
                    ? stripQuery(insight.settings().securityUrl()) : "Chưa cấu hình (chỉ có phát hiện theo luật)");
        }
        values.put("AI HTTP nội bộ", aiHttpServer != null ? "Đang chạy tại " + aiHttpAddress()
                : "Không chạy (" + valueOr(aiHttpError, "chưa khởi động") + ")");
        values.put("Khóa nội bộ STUDYCONNECT_AI_INTERNAL_SECRET",
                isConfigured("STUDYCONNECT_AI_INTERNAL_SECRET") ? "Đã cấu hình" : "Chưa cấu hình");
        values.put("Địa chỉ Nexora RAG cũ (n8n)", ragAddress());
        RequestStatistics.ActionSummary summary = null;
        if (current != null) {
            for (RequestStatistics.ActionSummary item : current.getRequestRouter().getStatistics().summaries()) {
                if (item.action() == ActionType.AI_RAG_QUERY) summary = item;
            }
        }
        if (summary != null) {
            values.put("Yêu cầu RAG cũ (lần chạy hiện tại)", summary.total() + " (lỗi: " + summary.failed() + ", TB "
                    + summary.averageMillis() + " ms)");
        }
        long aiUploads = 0;
        if (fileServer != null) {
            for (FileTransferServer.TransferSnapshot transfer : fileServer.getTransfers()) {
                if ("UPLOAD_AI_ATTACHMENT".equals(transfer.operation())) aiUploads++;
            }
        }
        values.put("Tệp gửi AI qua File Server (lần chạy hiện tại)", fileServer == null ? "File Server đang dừng"
                : String.valueOf(aiUploads));
        values.put("Token sử dụng / chi phí", "Không hỗ trợ (Server không nhận số liệu này từ n8n)");
        return values;
    }

    private static String jobTotals(List<com.studyconnect.server.model.dao.AiJobStore.JobSummary> rows) {
        int completed = 0;
        int failed = 0;
        int cancelled = 0;
        int waiting = 0;
        long weighted = 0;
        for (var row : rows) {
            completed += row.completed();
            failed += row.failed();
            cancelled += row.cancelled();
            waiting += row.queued() + row.running();
            weighted += row.averageLatencyMs() * row.completed();
        }
        int total = completed + failed + cancelled + waiting;
        if (total == 0) return "Chưa có yêu cầu";
        return total + " (thành công " + completed + ", lỗi " + failed + ", hủy " + cancelled + ", chưa xong " + waiting
                + ")" + (completed == 0 ? "" : " • xử lý TB " + (weighted / completed) + " ms");
    }

    private static String jobKinds(List<com.studyconnect.server.model.dao.AiJobStore.JobSummary> rows) {
        if (rows.isEmpty()) return "Chưa có yêu cầu";
        StringBuilder text = new StringBuilder();
        for (var row : rows) {
            int total = row.completed() + row.failed() + row.cancelled() + row.queued() + row.running();
            if (text.length() > 0) text.append(" • ");
            text.append(com.studyconnect.server.view.AiMonitorPanel.kindLabel(row.kind())).append(' ').append(total);
            if (row.failed() > 0) text.append(" (lỗi ").append(row.failed()).append(')');
        }
        return text.toString();
    }

    private void refreshAiOverview() {
        if (!loading.add("ai-overview")) return;
        TCPServer current = server;
        FileTransferServer fileServer = fileTransferServer;
        new SwingWorker<Map<String, String>, Void>() {
            @Override
            protected Map<String, String> doInBackground() {
                return aiOverviewValues(current, fileServer);
            }

            @Override
            protected void done() {
                loading.remove("ai-overview");
                try {
                    view.getAiPanel().overview().setValues(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.getAiPanel().overview().setNote("Không thể đọc trạng thái AI: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    /** Hàng đợi, circuit, khả năng model và tình trạng chỉ mục: chỉ số liệu đo được, không ước lượng. */
    private void refreshAiGateway() {
        if (!loading.add("ai-gateway")) return;
        TCPServer current = server;
        new SwingWorker<Map<String, String>, Void>() {
            @Override
            protected Map<String, String> doInBackground() {
                Map<String, String> values = new LinkedHashMap<>();
                com.studyconnect.server.service.ai.AiChatService chat = current == null ? null
                        : current.getRequestRouter().getAiChatService();
                if (chat == null) {
                    values.put("Hội thoại Nexora AI", current == null ? "TCP Server đang dừng"
                            : "Chưa bật (database chưa chạy V13 hoặc không kết nối được)");
                    return values;
                }
                var settings = chat.settings();
                values.put("Workflow hỏi đáp (NEXORA_CHAT_URL)", settings.chatConfigured()
                        ? stripQuery(settings.chatUrl()) : "Chưa cấu hình");
                values.put("Workflow nạp tài liệu (NEXORA_INGEST_URL)", settings.ingestConfigured()
                        ? stripQuery(settings.ingestUrl()) : "Chưa cấu hình");
                var learning = current.getRequestRouter().getLearningService();
                if (learning != null) {
                    var learningSettings = learning.generator().settings();
                    values.put("Workflow tóm tắt (NEXORA_SUMMARY_URL)", learningSettings.summaryConfigured()
                            ? stripQuery(learningSettings.summaryUrl()) : "Chưa cấu hình");
                    values.put("Workflow trắc nghiệm (NEXORA_QUIZ_URL)", learningSettings.quizConfigured()
                            ? stripQuery(learningSettings.quizUrl()) : "Chưa cấu hình");
                    values.put("Workflow thẻ ghi nhớ (NEXORA_FLASHCARD_URL)", learningSettings.flashcardConfigured()
                            ? stripQuery(learningSettings.flashcardUrl()) : "Chưa cấu hình");
                    values.put("Workflow gợi ý tài liệu (NEXORA_RECOMMEND_URL)", learningSettings.recommendConfigured()
                            ? stripQuery(learningSettings.recommendUrl()) : "Chưa cấu hình (chỉ gợi ý theo thống kê)");
                }
                var snapshot = chat.gateway().snapshot();
                values.put("Yêu cầu đã nhận / hoàn tất / lỗi / hủy / từ chối",
                        snapshot.submitted() + " / " + snapshot.completed() + " / " + snapshot.failed() + " / "
                                + snapshot.cancelled() + " / " + snapshot.rejected());
                values.put("Đang xử lý / chờ (hỏi đáp) / chờ (học tập) / chờ (nền)", snapshot.running() + " / "
                        + snapshot.queuedInteractive() + " / " + snapshot.queuedLearning() + " / "
                        + snapshot.queuedBackground());
                values.put("Thời gian xử lý trung bình / gần nhất", snapshot.completed() == 0 ? "Chưa có dữ liệu"
                        : snapshot.averageLatencyMs() + " ms / " + snapshot.lastLatencyMs() + " ms");
                snapshot.circuits().forEach((target, state) -> {
                    long wait = snapshot.retryAfterMillis().getOrDefault(target, 0L);
                    values.put("Circuit " + target, switch (state) {
                        case CLOSED -> "Bình thường";
                        case HALF_OPEN -> "Đang thử lại";
                        case OPEN -> "Tạm ngắt, thử lại sau " + Math.max(1, wait / 1000) + " giây";
                    });
                });
                var health = chat.health();
                if (health != null) {
                    var capabilities = health.capabilities();
                    values.put("Model trả lời", valueOr(capabilities.model(), "Chưa cấu hình NEXORA_CHAT_MODEL")
                            + (capabilities.modelInstalled() == null ? "" : capabilities.modelInstalled()
                            ? " (đã cài)" : " (chưa có trong Ollama)"));
                    values.put("Đọc ảnh trực tiếp (Vision)", yesNoUnknown(capabilities.vision()));
                    values.put("OCR", capabilities.ocr() == null ? "Chưa kiểm tra được"
                            : capabilities.ocr() ? "Có (" + String.join(", ", capabilities.ocrLanguages()) + ")" : "Không");
                    values.put("Đọc DOC/XLS/PPT (LibreOffice)", yesNoUnknown(capabilities.legacyOffice()));
                }
                try {
                    if (SchemaFeatures.nexoraAi()) {
                        var index = new com.studyconnect.server.model.dao.AiJobDAO().indexSummary();
                        values.put("Tài liệu đã lập chỉ mục / đang chờ / lỗi / đã gỡ", index.indexed() + " / "
                                + (index.pending() + index.indexing()) + " / " + index.failed() + " / " + index.removed());
                        values.put("Số đoạn trong Qdrant (theo kết quả workflow) / trang OCR",
                                index.chunks() + " / " + index.ocrPages());
                    }
                } catch (SQLException exception) {
                    values.put("Lập chỉ mục tài liệu", "Không đọc được (" + DatabaseConnection.rootMessage(exception) + ")");
                }
                return values;
            }

            @Override
            protected void done() {
                loading.remove("ai-gateway");
                try {
                    view.getAiPanel().gateway().setValues(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.getAiPanel().gateway().setNote("Không thể đọc hàng đợi AI: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private static String yesNoUnknown(Boolean value) {
        return value == null ? "Chưa kiểm tra được" : value ? "Có" : "Không";
    }

    private static String stripQuery(String url) {
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }

    private void reindexFromJob(com.studyconnect.server.model.dao.AiJobStore.Job job) {
        TCPServer current = server;
        var indexing = current == null ? null : current.getRequestRouter().getAiIndexingService();
        if (indexing == null || !indexing.configured()) {
            view.showError("Chưa cấu hình workflow nạp tài liệu (NEXORA_INGEST_URL).");
            return;
        }
        if (!"document".equals(job.targetType()) || job.targetId() == null) {
            view.showError("Hãy chọn một yêu cầu lập chỉ mục tài liệu.");
            return;
        }
        long documentId = job.targetId();
        runPrivileged("Không lập chỉ mục lại được", Permission.AI_MONITOR, (access, actor) -> {
            try {
                indexing.reindex(documentId);
            } catch (Exception exception) {
                auditService.record(actor, "AI_DOCUMENT_REINDEX", "DOCUMENT", documentId, AuditService.RESULT_FAILED,
                        rootMessage(exception));
                throw exception;
            }
            auditService.success(actor, "AI_DOCUMENT_REINDEX", "DOCUMENT", documentId, "Lập chỉ mục lại cho Nexora AI");
            adminLog("Yêu cầu lập chỉ mục lại tài liệu #" + documentId);
        }, this::refreshAi);
    }

    private void backfillIndex() {
        TCPServer current = server;
        var indexing = current == null ? null : current.getRequestRouter().getAiIndexingService();
        if (indexing == null || !indexing.configured()) {
            view.showError("Chưa cấu hình workflow nạp tài liệu (NEXORA_INGEST_URL).");
            return;
        }
        if (JOptionPane.showConfirmDialog(view, "Đưa mọi tài liệu đang hiển thị chưa có chỉ mục (hoặc lần trước lỗi) "
                        + "vào hàng đợi nạp Qdrant? Việc này chạy nền và có thể tốn nhiều thời gian trên máy AI.",
                "Nạp tài liệu vào Nexora AI", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE)
                != JOptionPane.OK_OPTION) {
            return;
        }
        runPrivileged("Không nạp được tài liệu", Permission.AI_MONITOR, (access, actor) -> {
            int count;
            try {
                count = indexing.backfill();
            } catch (Exception exception) {
                auditService.record(actor, "AI_INDEX_BACKFILL", "AI", null, AuditService.RESULT_FAILED,
                        rootMessage(exception));
                throw exception;
            }
            auditService.success(actor, "AI_INDEX_BACKFILL", "AI", null, "Đưa " + count + " tài liệu vào hàng đợi");
            adminLog("Đưa " + count + " tài liệu vào hàng đợi lập chỉ mục Nexora AI");
        }, this::refreshAi);
    }

    private List<ServiceStatusDTO> aiServices() {
        List<ServiceStatusDTO> services = new ArrayList<>();
        TCPServer running = server;
        var chat = running == null ? null : running.getRequestRouter().getAiChatService();
        if (chat != null && chat.health() != null) {
            chat.health().checkNow();
            chat.health().statuses().values().forEach(status -> services.add(new ServiceStatusDTO(
                    status.service().label(), Boolean.TRUE.equals(status.up()),
                    !status.configured() ? "Chưa cấu hình địa chỉ kiểm tra"
                            : status.up() == null ? "Chưa kiểm tra"
                            : (status.up() ? "Phản hồi sau " + status.latencyMs() + " ms" : "Lỗi")
                            + (status.detail() == null ? "" : " — " + status.detail()))));
        }
        services.add(new ServiceStatusDTO("AI HTTP nội bộ (" + aiHttpAddress() + ")", aiHttpServer != null,
                aiHttpServer != null ? "Nhận yêu cầu xác thực phiên từ n8n" : valueOr(aiHttpError, "Không chạy")));
        TCPServer current = server;
        services.add(new ServiceStatusDTO("TCP Server (AI_RAG_QUERY)", current != null && current.isRunning(),
                current != null && current.isRunning() ? "Nhận câu hỏi AI từ Client" : "Đã dừng"));
        FileTransferServer fileServer = fileTransferServer;
        services.add(new ServiceStatusDTO("File Server (tải tài liệu AI)", fileServer != null && fileServer.isRunning(),
                fileServer != null && fileServer.isRunning() ? "Cổng " + fileServer.getPort() : "Đã dừng"));
        String address = ragAddress();
        try {
            URI uri = URI.create(ServerConfig.current().getAiRagUrl());
            int port = uri.getPort() > 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(uri.getHost(), port), 1500);
                services.add(new ServiceStatusDTO("Nexora RAG (n8n)", true, "Mở được kết nối tới " + address));
            }
        } catch (IOException | IllegalArgumentException exception) {
            services.add(new ServiceStatusDTO("Nexora RAG (n8n)", false,
                    "Không kết nối được tới " + address + ": " + exception.getMessage()));
        }
        String databaseError = DatabaseConnection.check(ServerConfig.current());
        services.add(new ServiceStatusDTO("MySQL", databaseError == null,
                databaseError == null ? DatabaseConnection.describe() : databaseError));
        return services;
    }


    private static String ragAddress() {
        ServerConfig config = ServerConfig.current();
        String url = config.getAiRagUrl();
        int query = url.indexOf('?');
        return (query < 0 ? url : url.substring(0, query)) + (config.isAiRagUrlDefault() ? " (mặc định)" : "");
    }

    private String aiHttpAddress() {
        InternalAiHttpServer ai = aiHttpServer;
        if (ai != null) return ai.describeAddress();
        ServerConfig config = ServerConfig.current();
        return config.getAiHttpBindHost() + ":" + config.getAiHttpPort();
    }

    private static boolean isConfigured(String name) {
        String value = System.getenv(name);
        return value != null && !value.isBlank();
    }


    private void refreshLogs() {
        logsChanged.set(false);
        List<ServerLog.Entry> entries = ServerLog.getInstance().snapshot();
        Collections.reverse(entries);
        view.getLogPanel().entries().setItems(entries);
        ServerConfig config = ServerConfig.current();
        view.getLogPanel().setStorageInfo("Bộ nhớ giữ tối đa " + config.getLogMemoryEntries() + " dòng  •  File: "
                + ServerLog.getInstance().getCurrentFile() + " (xoay vòng khi đạt " + config.getLogFileMaxKb()
                + " KB, giữ " + config.getLogFileCount() + " file cũ)");
    }


    private void exportLogs() {
        List<ServerLog.Entry> rows = new ArrayList<>(view.getLogPanel().entries().getVisibleItems());
        if (rows.isEmpty()) {
            view.showInfo("Không có dòng nhật ký nào để xuất.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("studyconnect-server-log.txt"));
        if (chooser.showSaveDialog(view) != JFileChooser.APPROVE_OPTION) return;
        Path target = chooser.getSelectedFile().toPath();
        Collections.reverse(rows);
        runAdmin("Không thể xuất nhật ký", () -> {
            ServerLog.export(rows, target);
            adminLog("Đã xuất " + rows.size() + " dòng nhật ký ra " + target);
        }, null);
    }

    private void clearLogMemory() {
        if (!view.confirm("Xóa nhật ký trong bộ nhớ?\nFile nhật ký trên đĩa vẫn được giữ nguyên.")) return;
        ServerLog.getInstance().clearMemory();
        adminLog("Đã xóa nhật ký trong bộ nhớ");
        refreshLogs();
    }


    private void saveSettings() {
        SettingsPanel panel = view.getSettingsPanel();
        ServerConfig updated = ServerConfig.current().copy();
        panel.applyTo(updated);
        try {
            updated.validate();
        } catch (IllegalArgumentException exception) {
            panel.setStatus(exception.getMessage(), true);
            return;
        }
        boolean running = server != null;
        panel.setBusy(true);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                updated.save();
                applyRuntimeSettings(updated);
                adminLog("Đã lưu cấu hình Server");
                return null;
            }

            @Override
            protected void done() {
                panel.setBusy(false);
                try {
                    get();
                    panel.setConfig(ServerConfig.current());
                    panel.setStatus("Đã lưu. Database, phiên đăng nhập và nhật ký áp dụng ngay"
                            + (running ? "; cổng mạng, thread pool, timeout và lưu trữ áp dụng khi khởi động lại Server."
                            : "."), false);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    panel.setStatus("Không thể lưu cấu hình: " + rootMessage(exception), true);
                }
            }
        }.execute();
    }

    private void reloadSettings() {
        SettingsPanel panel = view.getSettingsPanel();
        panel.setBusy(true);
        new SwingWorker<ServerConfig, Void>() {
            @Override
            protected ServerConfig doInBackground() {
                ServerConfig config = ServerConfig.reload();
                applyRuntimeSettings(config);
                return config;
            }

            @Override
            protected void done() {
                panel.setBusy(false);
                try {
                    panel.setConfig(get());
                    panel.setStatus("Đã tải lại cấu hình từ file.", false);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    panel.setStatus("Không thể tải lại cấu hình: " + rootMessage(exception), true);
                }
            }
        }.execute();
    }

    private void testDatabase() {
        SettingsPanel panel = view.getSettingsPanel();
        ServerConfig candidate = ServerConfig.current().copy();
        panel.applyTo(candidate);
        panel.setBusy(true);
        panel.setStatus("Đang kiểm tra kết nối database...", false);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return DatabaseConnection.check(candidate);
            }

            @Override
            protected void done() {
                panel.setBusy(false);
                try {
                    String error = get();
                    panel.setStatus(error == null ? "Kết nối database thành công (chưa lưu cấu hình)."
                            : "Kết nối database thất bại: " + error, error != null);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    panel.setStatus("Kết nối database thất bại: " + rootMessage(exception), true);
                }
            }
        }.execute();
    }


    public static void applyRuntimeSettings(ServerConfig config) {
        DatabaseConnection.configure(config);
        SessionManager.getInstance().setTimeoutMinutes(config.getSessionTimeoutMinutes());
        ServerLog.getInstance().configure(config);
    }


    private interface AdminAction {
        void run() throws Exception;
    }


    // ===================== Đăng nhập quản trị và phân quyền trên GUI Server =====================

    @FunctionalInterface
    private interface PrivilegedAction {
        void run(UserAccess access, AuditService.Actor actor) throws Exception;
    }

    private void initializeAdminAccess() {
        view.setPageGuard(this::guardPage);
        PAGE_PERMISSIONS.forEach((page, permissions) -> view.setMenuHint(page,
                "Cần đăng nhập quản trị với quyền " + names(permissions)));
        view.addAdminButtonListener(event -> {
            if (adminSession == null) {
                promptAdminLogin(null, null);
            } else if (view.confirm("Đăng xuất quản trị khỏi GUI Server?")) {
                endAdminSession(false);
            }
        });
        updateAdminIdentity();
    }

    /** Chạy trên EDT khi bấm menu: chỉ dùng quyền đã biết, việc kiểm tra thật nằm ở refreshPage và từng thao tác. */
    private boolean guardPage(String page) {
        Set<Permission> needed = PAGE_PERMISSIONS.get(page);
        if (needed == null) return true;
        AdminSession session = adminSession;
        if (session != null && session.expired()) {
            endAdminSession(true);
            return false;
        }
        if (session == null) {
            promptAdminLogin(page, null);
            return false;
        }
        if (!hasAny(session.lastKnownAccess(), needed)) {
            view.showError("Tài khoản " + session.username() + " không có quyền mở trang này (cần "
                    + names(needed) + ").");
            return false;
        }
        return true;
    }

    private boolean canView(String page) {
        Set<Permission> needed = PAGE_PERMISSIONS.get(page);
        if (needed == null) return true;
        AdminSession session = adminSession;
        return session != null && !session.expired() && hasAny(session.lastKnownAccess(), needed);
    }

    private static boolean hasAny(UserAccess access, Set<Permission> permissions) {
        if (access == null) return false;
        for (Permission permission : permissions) {
            if (access.has(permission)) return true;
        }
        return false;
    }

    private static String names(Set<Permission> permissions) {
        List<String> names = new ArrayList<>();
        for (Permission permission : Permission.values()) {
            if (permissions.contains(permission)) names.add(permission.name());
        }
        return String.join(" hoặc ", names);
    }

    private void promptAdminLogin(String targetPage, String error) {
        if (loginInProgress) return;
        loginInProgress = true;
        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() {
                try {
                    return !adminConsole.hasActiveSuperAdmin();
                } catch (SQLException | RuntimeException exception) {
                    return false;
                }
            }

            @Override
            protected void done() {
                boolean offerBootstrap = false;
                try {
                    offerBootstrap = get();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ignored) {
                    // Không đọc được trạng thái SUPER_ADMIN: chỉ hiện đăng nhập thường.
                }
                showLoginDialog(targetPage, error, offerBootstrap);
            }
        }.execute();
    }

    private void showLoginDialog(String targetPage, String error, boolean offerBootstrap) {
        AdminLoginDialog.Credentials credentials = AdminLoginDialog.show(view, "Đăng nhập quản trị",
                "Trang này cần tài khoản StudyConnect có quyền quản trị.\n"
                        + "Mọi thao tác quản trị được ghi vào nhật ký kiểm toán.", error, offerBootstrap);
        if (credentials == null) {
            loginInProgress = false;
            return;
        }
        if (credentials.bootstrap()) {
            startBootstrap(targetPage, credentials);
            return;
        }
        new SwingWorker<AdminConsoleService.LoginResult, Void>() {
            @Override
            protected AdminConsoleService.LoginResult doInBackground() throws Exception {
                return adminConsole.login(credentials.account(), credentials.password());
            }

            @Override
            protected void done() {
                try {
                    AdminConsoleService.LoginResult result = get();
                    if (result.ok()) {
                        beginAdminSession(result.session(), targetPage);
                    } else {
                        showLoginDialog(targetPage, result.message(), offerBootstrap);
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    loginInProgress = false;
                } catch (ExecutionException exception) {
                    showLoginDialog(targetPage, "Không thể đăng nhập: " + rootMessage(exception), offerBootstrap);
                }
            }
        }.execute();
    }

    /** Gán SUPER_ADMIN đầu tiên: xác minh mật khẩu của chính tài khoản đó, rồi người vận hành xác nhận. */
    private void startBootstrap(String targetPage, AdminLoginDialog.Credentials credentials) {
        if (credentials.account().isEmpty() || credentials.password().length == 0) {
            java.util.Arrays.fill(credentials.password(), '\0');
            showLoginDialog(targetPage, "Nhập tài khoản và mật khẩu của tài khoản sẽ trở thành SUPER_ADMIN, "
                    + "rồi bấm lại \"Thiết lập SUPER_ADMIN đầu tiên\".", true);
            return;
        }
        new SwingWorker<AdminConsoleService.BootstrapCandidate, Void>() {
            @Override
            protected AdminConsoleService.BootstrapCandidate doInBackground() throws Exception {
                return adminConsole.verifyBootstrapAccount(credentials.account(), credentials.password());
            }

            @Override
            protected void done() {
                AdminConsoleService.BootstrapCandidate candidate;
                try {
                    candidate = get();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    loginInProgress = false;
                    return;
                } catch (ExecutionException exception) {
                    boolean stillOffer = !(exception.getCause() instanceof IllegalStateException);
                    showLoginDialog(targetPage, rootMessage(exception), stillOffer);
                    return;
                }
                if (!view.confirm("Gán vai trò SUPER_ADMIN (toàn quyền hệ thống) cho tài khoản \""
                        + candidate.username() + "\" (#" + candidate.userId() + ")?\n\n"
                        + "Chỉ làm được khi hệ thống chưa có SUPER_ADMIN đang hoạt động.\n"
                        + "Thao tác được ghi vào nhật ký kiểm toán với người vận hành: " + operatorName())) {
                    loginInProgress = false;
                    return;
                }
                new SwingWorker<AdminConsoleService.LoginResult, Void>() {
                    @Override
                    protected AdminConsoleService.LoginResult doInBackground() throws Exception {
                        return adminConsole.completeBootstrap(candidate, operatorName());
                    }

                    @Override
                    protected void done() {
                        try {
                            AdminConsoleService.LoginResult result = get();
                            adminLog("Đã gán SUPER_ADMIN đầu tiên cho " + candidate.username());
                            beginAdminSession(result.session(), targetPage);
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            loginInProgress = false;
                        } catch (ExecutionException exception) {
                            loginInProgress = false;
                            view.showError("Không thể thiết lập SUPER_ADMIN: " + rootMessage(exception));
                        }
                    }
                }.execute();
            }
        }.execute();
    }

    private static String operatorName() {
        return "os:" + System.getProperty("user.name", "unknown");
    }

    private void beginAdminSession(AdminSession session, String targetPage) {
        adminSession = session;
        loginInProgress = false;
        updateAdminIdentity();
        adminLog("Đăng nhập quản trị: " + session.username());
        if (targetPage != null) view.openPage(targetPage);
    }

    private void endAdminSession(boolean expired) {
        AdminSession session = adminSession;
        if (session == null) return;
        adminSession = null;
        updateAdminIdentity();
        adminLog((expired ? "Hết hạn phiên quản trị: " : "Đăng xuất quản trị: ") + session.username());
        runAdmin("Không thể ghi nhật ký đăng xuất", () -> adminConsole.logout(session, expired), null);
        if (PAGE_PERMISSIONS.containsKey(currentPage)) view.openPage(ServerFrame.DASHBOARD_PAGE);
        if (expired) view.showInfo("Phiên quản trị đã hết hạn sau 30 phút không thao tác. Vui lòng đăng nhập lại.");
    }

    private void updateAdminIdentity() {
        AdminSession session = adminSession;
        if (session == null) {
            view.setAdminIdentity("Người vận hành  •  chưa đăng nhập quản trị", false);
            return;
        }
        UserAccess access = session.lastKnownAccess();
        String roles = access == null || access.roles().isEmpty() ? "--" : String.join(", ", access.roles());
        view.setAdminIdentity(session.username() + "  •  " + roles, true);
    }

    /** Lỗi phiên (hết hạn, bị khóa, mất quyền quản trị) thì đăng xuất; thiếu một quyền cụ thể chỉ báo lỗi. */
    private void handleAdminFailure(Throwable cause) {
        if (cause instanceof PermissionDeniedException) {
            updateAdminIdentity();
            view.showError(cause.getMessage());
        } else if (cause instanceof SecurityException) {
            boolean expired = adminSession != null && adminSession.expired();
            if (!expired) view.showError(cause.getMessage());
            endAdminSession(expired);
        } else {
            view.showError("Không thể kiểm tra quyền quản trị: " + rootMessage(cause));
        }
    }

    /** Kiểm tra lại phiên và quyền ở database (luồng nền) rồi mới chạy thao tác. */
    private void runPrivileged(String errorTitle, Permission permission, PrivilegedAction action, Runnable afterwards) {
        AdminSession session = adminSession;
        if (session == null || session.expired()) {
            if (session != null) endAdminSession(true);
            else promptAdminLogin(null, null);
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                UserAccess access = adminConsole.require(session, permission);
                action.run(access, session.actor());
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause();
                    if (cause instanceof SecurityException && !(cause instanceof PermissionDeniedException)
                            && adminSession == session && isSessionProblem(cause)) {
                        handleAdminFailure(cause);
                    } else {
                        view.showError(errorTitle + ": " + rootMessage(exception));
                    }
                }
                updateAdminIdentity();
                if (afterwards != null) afterwards.run();
            }
        }.execute();
    }

    private static boolean isSessionProblem(Throwable cause) {
        String message = cause.getMessage();
        return message != null && (message.startsWith("Phiên quản trị") || message.startsWith("Tài khoản quản trị")
                || message.startsWith("Tài khoản không còn quyền quản trị") || message.startsWith("Cần đăng nhập"));
    }

    /** Thao tác quản trị có ghi kiểm toán: SUCCESS khi xong, FAILED khi lỗi (DENIED do require ghi). */
    private void runAudited(String errorTitle, Permission permission, String auditAction, String targetType,
                            Object targetId, String detail, AdminAction action, Runnable afterwards) {
        runPrivileged(errorTitle, permission, (access, actor) -> {
            try {
                action.run();
            } catch (Exception exception) {
                auditService.record(actor, auditAction, targetType, targetId, AuditService.RESULT_FAILED,
                        rootMessage(exception));
                throw exception;
            }
            auditService.success(actor, auditAction, targetType, targetId, detail);
        }, afterwards);
    }

    // ===== Kiểm duyệt =====

    /** Dịch vụ kiểm duyệt của Server đang chạy (phát sự kiện tới Client), hoặc bản ngoại tuyến khi Server dừng. */
    private ModerationService moderation() {
        TCPServer current = server;
        if (current != null && current.isRunning()) {
            ModerationService live = current.getRequestRouter().getModerationService();
            if (live != null) return live;
        }
        return offlineModeration();
    }

    private boolean serverRunning() {
        TCPServer current = server;
        return current != null && current.isRunning();
    }

    /**
     * Server đang dừng: vẫn đổi trạng thái, ghi lịch sử và lưu thông báo vào database
     * (người dùng thấy khi đăng nhập lại), chỉ không đẩy sự kiện thời gian thực.
     */
    private ModerationService offlineModeration() {
        DocumentService documents = offlineDocumentService();
        NotificationService notifications = new NotificationService(new NotificationDAO(), ignored -> { });
        ModerationContentGateway gateway = new ModerationContentGateway(postDAO, commentDAO, documentDAO, documents,
                userDAO, (type, id, status, note) -> {
            String suffix = note == null || note.isBlank() ? "" : ". Lý do: " + note.trim();
            String verb = switch (status) {
                case "VISIBLE", "ACTIVE" -> "đã được quản trị viên khôi phục";
                case "HIDDEN" -> "đã bị quản trị viên ẩn";
                default -> "đã bị quản trị viên xóa";
            };
            switch (type) {
                case ReportDTO.TARGET_POST -> {
                    PostDAO.PostOwnership previous = postService.moderatePost(id, status);
                    notifications.notifyUser(previous.authorId(), null, NotificationService.MODERATION, "POST",
                            String.valueOf(id), "Bài viết “" + previous.title() + "” " + verb + suffix);
                }
                case ReportDTO.TARGET_COMMENT -> {
                    CommentDAO.CommentOwnership previous = commentService.moderateComment(id, status);
                    notifications.notifyUser(previous.authorId(), null, NotificationService.MODERATION, "POST",
                            String.valueOf(previous.postId()), "Một bình luận của bạn " + verb + suffix);
                }
                case ReportDTO.TARGET_DOCUMENT -> documents.moderate(id, status, note);
                default -> throw new IllegalArgumentException("Loại nội dung không hợp lệ");
            }
        });
        return new ModerationService(moderationDAO, permissionService, userDAO, auditService, gateway,
                new ModerationService.Notifier() {
                    @Override
                    public void notifyUser(long userId, String referenceType, String referenceId, String content) {
                        notifications.notifyUser(userId, null, NotificationService.MODERATION, referenceType,
                                referenceId, content);
                    }

                    @Override
                    public void queueChanged() {
                    }
                }, new LegacyDocumentReports(documents, documentDAO));
    }

    /** Hỏi lý do kiểm duyệt; null = hủy. Khôi phục thì lý do không bắt buộc. */
    private String askModerationNote(boolean restoring) {
        String prompt = restoring ? "Ghi chú (không bắt buộc):"
                : "Lý do (gửi kèm thông báo cho tác giả, không bắt buộc):";
        String note = JOptionPane.showInputDialog(view, prompt, "Kiểm duyệt nội dung", JOptionPane.QUESTION_MESSAGE);
        return note == null ? null : note.trim();
    }

    private void changeContentStatus(String errorTitle, String type, long id, String status, String note,
                                     String logText) {
        boolean running = serverRunning();
        runPrivileged(errorTitle, Permission.CONTENT_MODERATE, (access, actor) -> {
            ModerationCommandDTO command = new ModerationCommandDTO();
            command.setTargetType(type);
            command.setTargetId(id);
            command.setContentStatus(status);
            command.setNote(note);
            moderation().setContentStatus(access, actor, command);
            adminLog(logText + (running ? "" : " (Server đang dừng: thông báo được lưu, không đẩy tới Client)"));
        }, () -> {
            refreshContent();
            if (ServerFrame.MODERATION_PAGE.equals(currentPage)) refreshModeration();
            if (ServerFrame.FILES_PAGE.equals(currentPage)) refreshLibrary();
        });
    }

    private void initializeModerationActions() {
        ModerationPanel panel = view.getModerationPanel();
        DataTablePanel<ReportDTO> reports = panel.reports();
        reports.addAction("Làm mới", false, false, ignored -> refreshModeration());
        reports.addAction("Chi tiết", false, true, report -> ServerTheme.showDetail(view, "Báo cáo #" + report.getId(),
                ModerationPanel.reportDetail(report)));
        reports.setDoubleClickAction(report -> ServerTheme.showDetail(view, "Báo cáo #" + report.getId(),
                ModerationPanel.reportDetail(report)));
        reports.addAction("Nhận xử lý", false, true, report -> updateReport(report, ModerationCommandDTO.CLAIM, null));
        reports.addAction("Trả về hàng chờ", false, true,
                report -> updateReport(report, ModerationCommandDTO.RELEASE, null));
        reports.addAction("Xử lý: ẩn nội dung", true, true, report -> updateReport(report,
                ModerationCommandDTO.RESOLVE, "HIDDEN"));
        reports.addAction("Xử lý: xóa nội dung", false, true, report -> updateReport(report,
                ModerationCommandDTO.RESOLVE, "DELETED"));
        reports.addAction("Đánh dấu đã xử lý", false, true,
                report -> updateReport(report, ModerationCommandDTO.RESOLVE, null));
        reports.addAction("Bỏ qua", false, true, report -> updateReport(report, ModerationCommandDTO.DISMISS, null));
        reports.addAction("Mở lại", false, true, report -> updateReport(report, ModerationCommandDTO.REOPEN, null));
        reports.addAction("Cảnh báo chủ sở hữu", false, true, report -> warnUser(report.getTargetOwnerId(),
                report.getTargetOwnerName(), report.getId()));
        reports.addAction("Hạn chế chủ sở hữu", false, true, report -> restrictUser(report.getTargetOwnerId(),
                report.getTargetOwnerName(), report.getId()));
        reports.addAction("Nexora gợi ý", false, true, this::analyzeReportWithNexora);

        DataTablePanel<com.studyconnect.common.dto.AiReviewDTO> aiReviews = panel.aiReviews();
        aiReviews.addAction("Làm mới", false, false, ignored -> refreshModeration());
        aiReviews.addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(view, "Đề xuất của Nexora",
                ModerationPanel.aiReviewDetail(row)));
        aiReviews.setDoubleClickAction(row -> ServerTheme.showDetail(view, "Đề xuất của Nexora",
                ModerationPanel.aiReviewDetail(row)));

        DataTablePanel<RestrictionDTO> restrictions = panel.restrictions();
        restrictions.addAction("Làm mới", false, false, ignored -> refreshModeration());
        restrictions.addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(view, "Hạn chế #" + row.getId(),
                ModerationPanel.restrictionDetail(row)));
        restrictions.setDoubleClickAction(row -> ServerTheme.showDetail(view, "Hạn chế #" + row.getId(),
                ModerationPanel.restrictionDetail(row)));
        restrictions.addAction("Hạn chế người dùng...", true, false, ignored -> restrictByAccount());
        restrictions.addAction("Gỡ hạn chế", false, true, this::liftRestriction);

        DataTablePanel<ModerationActionDTO> history = panel.history();
        history.addAction("Làm mới", false, false, ignored -> refreshModeration());
        history.addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(view, "Thao tác kiểm duyệt",
                ModerationPanel.actionDetail(row)));
        history.setDoubleClickAction(row -> ServerTheme.showDetail(view, "Thao tác kiểm duyệt",
                ModerationPanel.actionDetail(row)));
    }

    /** Nexora phân tích báo cáo (chỉ gợi ý). Kết quả hiện ở tab "Đề xuất của Nexora" khi workflow trả lời. */
    private void analyzeReportWithNexora(ReportDTO report) {
        var insight = insightService();
        if (insight == null) {
            view.showError("Nexora gợi ý kiểm duyệt chưa bật (TCP Server đang dừng hoặc database chưa có V15).");
            return;
        }
        String unavailable = insight.moderationUnavailableReason();
        if (unavailable != null) {
            view.showError(unavailable);
            return;
        }
        runPrivileged("Không thể yêu cầu Nexora phân tích", Permission.REPORT_HANDLE, (access, actor) -> {
            insight.analyzeReport(access, actor, report.getId());
            adminLog("Yêu cầu Nexora gợi ý cho báo cáo #" + report.getId());
            SwingUtilities.invokeLater(() -> view.showInfo("Nexora đang phân tích báo cáo #" + report.getId()
                    + ". Kết quả sẽ hiện ở tab \"Đề xuất của Nexora\"; AI chỉ gợi ý, bạn vẫn là người quyết định."));
        }, this::refreshModeration);
    }

    /** null khi TCP Server dừng, chưa dựng Nexora hoặc database chưa có V15. */
    private com.studyconnect.server.service.insight.InsightService insightService() {
        TCPServer current = server;
        if (current == null || !current.getRequestRouter().insightReady()) return null;
        return current.getRequestRouter().getInsightService();
    }

    private void refreshModeration() {
        AdminSession session = adminSession;
        UserAccess access = session == null ? null : session.lastKnownAccess();
        ModerationPanel panel = view.getModerationPanel();
        var insight = insightService();
        if (access != null && access.has(Permission.REPORT_VIEW) && insight != null) {
            load("moderation-ai", panel.aiReviews(), () -> {
                adminConsole.require(session, Permission.REPORT_VIEW);
                List<com.studyconnect.common.dto.AiReviewDTO> rows = insight.recentReviews(LIST_LIMIT);
                SwingUtilities.invokeLater(() -> panel.setAiSummary(ModerationPanel.agreementText(rows)));
                return rows;
            });
        } else {
            panel.aiReviews().setItems(List.of());
            panel.setAiSummary(null);
            panel.aiReviews().showError(access == null || !access.has(Permission.REPORT_VIEW)
                    ? "Cần quyền REPORT_VIEW để xem đề xuất của Nexora."
                    : "Chưa bật: TCP Server đang dừng hoặc database chưa áp dụng migration V15.");
        }
        if (access != null && access.has(Permission.REPORT_VIEW)) {
            load("moderation-reports", panel.reports(), () -> {
                adminConsole.require(session, Permission.REPORT_VIEW);
                ModerationService service = moderation();
                Map<Long, ReportDTO> merged = new java.util.LinkedHashMap<>();
                ModerationCommandDTO open = new ModerationCommandDTO();
                open.setPageSize(ModerationCommandDTO.MAX_PAGE_SIZE);
                service.reports(open).getReports().forEach(report -> merged.put(report.getId(), report));
                ModerationCommandDTO all = new ModerationCommandDTO();
                all.setStatus(ModerationCommandDTO.STATUS_ALL);
                all.setPageSize(ModerationCommandDTO.MAX_PAGE_SIZE);
                service.reports(all).getReports().forEach(report -> merged.putIfAbsent(report.getId(), report));
                return new ArrayList<>(merged.values());
            });
        } else {
            panel.reports().setItems(List.of());
            panel.reports().showError("Cần quyền REPORT_VIEW để xem báo cáo vi phạm.");
        }
        if (access != null && access.has(Permission.MODERATION_HISTORY_VIEW)) {
            load("moderation-restrictions", panel.restrictions(), () -> {
                adminConsole.require(session, Permission.MODERATION_HISTORY_VIEW);
                ModerationCommandDTO command = new ModerationCommandDTO();
                command.setStatus(ModerationCommandDTO.STATUS_ALL);
                command.setPageSize(ModerationCommandDTO.MAX_PAGE_SIZE);
                return moderation().restrictions(command).getRestrictions();
            });
            load("moderation-history", panel.history(), () -> {
                adminConsole.require(session, Permission.MODERATION_HISTORY_VIEW);
                ModerationCommandDTO command = new ModerationCommandDTO();
                command.setPageSize(ModerationCommandDTO.MAX_PAGE_SIZE);
                return moderation().history(command).getActions();
            });
        } else {
            for (DataTablePanel<?> table : List.of(panel.restrictions(), panel.history())) {
                table.setItems(List.of());
                table.showError("Cần quyền MODERATION_HISTORY_VIEW để xem hạn chế và lịch sử kiểm duyệt.");
            }
        }
        if (access == null) {
            panel.setSummaryText("Đăng nhập quản trị để xem số liệu kiểm duyệt.");
            return;
        }
        new SwingWorker<long[], Void>() {
            @Override
            protected long[] doInBackground() throws Exception {
                ModerationService service = moderation();
                return new long[]{service.countOpenReports(), service.countRestrictedUsers()};
            }

            @Override
            protected void done() {
                try {
                    long[] counts = get();
                    panel.setSummary(counts[0], counts[1]);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    panel.setSummaryText("Không thể tải số liệu: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private void updateReport(ReportDTO report, String operation, String contentStatus) {
        boolean open = report.isOpen();
        if (ModerationCommandDTO.REOPEN.equals(operation) ? open : !open) {
            view.showInfo(open ? "Báo cáo đang mở." : "Báo cáo này đã được đóng.");
            return;
        }
        if (contentStatus != null && ReportDTO.TARGET_USER.equals(report.getTargetType())) {
            view.showInfo("Báo cáo về tài khoản: dùng \"Cảnh báo\" hoặc \"Hạn chế chủ sở hữu\".");
            return;
        }
        String note = null;
        if (!ModerationCommandDTO.CLAIM.equals(operation) && !ModerationCommandDTO.RELEASE.equals(operation)) {
            String what = switch (operation) {
                case ModerationCommandDTO.DISMISS -> "Bỏ qua báo cáo #" + report.getId();
                case ModerationCommandDTO.REOPEN -> "Mở lại báo cáo #" + report.getId();
                default -> contentStatus == null ? "Đánh dấu báo cáo #" + report.getId() + " đã xử lý"
                        : ("HIDDEN".equals(contentStatus) ? "Ẩn " : "Xóa (mềm) ")
                        + ReportDTO.targetLabel(report.getTargetType()).toLowerCase() + " "
                        + ModerationPanel.targetText(report) + " và đóng mọi báo cáo về nội dung này";
            };
            note = JOptionPane.showInputDialog(view, what + ".\nGhi chú xử lý (không bắt buộc):", "Báo cáo vi phạm",
                    JOptionPane.QUESTION_MESSAGE);
            if (note == null) return;
        }
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setReportId(report.getId());
        command.setOperation(operation);
        command.setContentStatus(contentStatus);
        command.setNote(note == null ? null : note.trim());
        runPrivileged("Không thể cập nhật báo cáo", Permission.REPORT_HANDLE, (access, actor) ->
                adminLog("Báo cáo #" + report.getId() + ": " + moderation().updateReport(access, actor, command)),
                () -> {
                    refreshModeration();
                    if (contentStatus != null) refreshContent();
                });
    }

    private void warnUser(long userId, String name, long reportId) {
        if (userId <= 0) {
            view.showInfo("Báo cáo này không gắn với người dùng nào.");
            return;
        }
        String note = JOptionPane.showInputDialog(view, "Nội dung cảnh báo gửi tới " + valueOr(name, "#" + userId)
                + " (bắt buộc):", "Cảnh báo người dùng", JOptionPane.WARNING_MESSAGE);
        if (note == null) return;
        if (note.isBlank()) {
            view.showError("Cần nhập nội dung cảnh báo.");
            return;
        }
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setUserId(userId);
        command.setReportId(reportId);
        command.setNote(note.trim());
        runPrivileged("Không thể cảnh báo người dùng", Permission.USER_WARN, (access, actor) ->
                adminLog("Người dùng #" + userId + ": " + moderation().warnUser(access, actor, command)),
                this::refreshModeration);
    }

    private void restrictUser(long userId, String name, long reportId) {
        restrictUser(userId, name, reportId, null, this::refreshModeration);
    }

    private void restrictUser(long userId, String name, long reportId, Permission preselected, Runnable afterwards) {
        if (userId <= 0) {
            view.showInfo("Báo cáo này không gắn với người dùng nào.");
            return;
        }
        AdminSession session = adminSession;
        UserAccess known = session == null ? null : session.lastKnownAccess();
        Object[] form = ModerationPanel.askRestriction(view, valueOr(name, "--") + " (#" + userId + ")",
                known != null && known.has(Permission.USER_LOCK), preselected);
        if (form == null) return;
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setUserId(userId);
        command.setReportId(reportId);
        command.setPermission((String) form[0]);
        command.setDurationMinutes((Long) form[1]);
        command.setNote((String) form[2]);
        runPrivileged("Không thể hạn chế quyền", Permission.USER_RESTRICT, (access, actor) -> {
            long id = moderation().restrictUser(access, actor, command);
            adminLog("Hạn chế #" + id + ": người dùng #" + userId + " — " + RestrictionDTO.permissionLabel(
                    command.getPermission()) + (serverRunning() ? "" : " (Server đang dừng: áp dụng khi Server chạy)"));
        }, afterwards);
    }

    private void restrictByAccount() {
        String account = JOptionPane.showInputDialog(view, "Tên đăng nhập hoặc email của người dùng:",
                "Hạn chế quyền", JOptionPane.QUESTION_MESSAGE);
        if (account == null || account.isBlank()) return;
        new SwingWorker<UserDTO, Void>() {
            @Override
            protected UserDTO doInBackground() throws Exception {
                com.studyconnect.server.model.entity.User user = userDAO.findByUsernameOrEmail(account.trim())
                        .orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy người dùng"));
                return userDAO.findById(user.getId()).orElseThrow();
            }

            @Override
            protected void done() {
                try {
                    UserDTO user = get();
                    restrictUser(user.getId(), user.getUsername(), 0L);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.showError(rootMessage(exception));
                }
            }
        }.execute();
    }

    private void liftRestriction(RestrictionDTO row) {
        if (!RestrictionDTO.ACTIVE.equals(row.getStatus())) {
            view.showInfo("Hạn chế này không còn hiệu lực.");
            return;
        }
        String note = JOptionPane.showInputDialog(view, "Gỡ hạn chế \"" + RestrictionDTO.permissionLabel(
                row.getPermission()) + "\" của " + valueOr(row.getUserName(), "#" + row.getUserId())
                + ".\nLý do gỡ (không bắt buộc):", "Gỡ hạn chế", JOptionPane.QUESTION_MESSAGE);
        if (note == null) return;
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setRestrictionId(row.getId());
        command.setNote(note.trim());
        runPrivileged("Không thể gỡ hạn chế", Permission.USER_RESTRICT, (access, actor) ->
                adminLog("Hạn chế #" + row.getId() + ": " + moderation().liftRestriction(access, actor, command)),
                this::refreshModeration);
    }

    private void refreshRoles() {
        load("roles", view.getRolesPanel().roles(), roleService::listRoles);
        load("role-admins", view.getRolesPanel().admins(), roleService::listElevatedUsers);
    }

    private void refreshAudit() {
        AdminSession session = adminSession;
        UserAccess access = session == null ? null : session.lastKnownAccess();
        AuditPanel panel = view.getAuditPanel();
        if (access != null && access.has(Permission.AUDIT_LOG_VIEW)) {
            load("audit-logs", panel.auditLogs(), () -> {
                adminConsole.require(session, Permission.AUDIT_LOG_VIEW);
                return auditLogDAO.findRecent(LIST_LIMIT);
            });
        } else {
            panel.auditLogs().setItems(List.of());
            panel.auditLogs().showError("Cần quyền AUDIT_LOG_VIEW (mặc định chỉ SUPER_ADMIN) để xem nhật ký kiểm toán.");
        }
        if (access != null && access.has(Permission.SECURITY_VIEW)) {
            load("security-events", panel.securityEvents(), () -> {
                adminConsole.require(session, Permission.SECURITY_VIEW);
                return securityEventDAO.findRecent(LIST_LIMIT);
            });
        } else {
            panel.securityEvents().setItems(List.of());
            panel.securityEvents().showError("Cần quyền SECURITY_VIEW để xem sự kiện bảo mật.");
        }
        refreshSecurityAnalysis();
    }

    /** Phát hiện theo luật (luôn chạy được khi có V10) và danh sách báo cáo Nexora (cần V15). */
    private void refreshSecurityAnalysis() {
        AdminSession session = adminSession;
        UserAccess access = session == null ? null : session.lastKnownAccess();
        AuditPanel panel = view.getAuditPanel();
        if (access == null || !access.has(Permission.SECURITY_VIEW)) {
            for (DataTablePanel<?> table : List.of(panel.findings(), panel.securityReports())) {
                table.setItems(List.of());
                table.showError("Cần quyền SECURITY_VIEW để xem phân tích bảo mật.");
            }
            panel.setAnalysisSummary(null);
            return;
        }
        var insight = insightService();
        int hours = panel.windowHours();
        com.studyconnect.server.service.insight.SecuritySignals rules = insight == null
                ? new com.studyconnect.server.service.insight.SecuritySignals(
                        new com.studyconnect.server.model.dao.InsightDAO())
                : null;
        load("security-findings", panel.findings(), () -> {
            adminConsole.require(session, Permission.SECURITY_VIEW);
            var analysis = insight != null ? insight.analyzeSecurity(hours) : rules.analyze(hours);
            String unavailable = insight == null
                    ? "Chưa tạo được báo cáo Nexora: TCP Server đang dừng hoặc database chưa áp dụng V15."
                    : insight.securityUnavailableReason();
            SwingUtilities.invokeLater(() -> panel.setAnalysisSummary(AuditPanel.analysisSummary(analysis, unavailable)));
            return analysis.findings();
        });
        if (insight == null) {
            panel.securityReports().setItems(List.of());
            panel.securityReports().showError("Chưa bật: TCP Server đang dừng hoặc database chưa áp dụng migration V15.");
        } else {
            load("security-reports", panel.securityReports(), () -> {
                adminConsole.require(session, Permission.SECURITY_VIEW);
                return insight.securityReports(200);
            });
        }
    }

    private void requestSecurityReport() {
        var insight = insightService();
        if (insight == null) {
            view.showError("Chưa bật: TCP Server đang dừng hoặc database chưa áp dụng migration V15.");
            return;
        }
        String unavailable = insight.securityUnavailableReason();
        if (unavailable != null) {
            view.showError(unavailable);
            return;
        }
        int hours = view.getAuditPanel().windowHours();
        runPrivileged("Không thể tạo báo cáo bảo mật", Permission.SECURITY_VIEW, (access, actor) -> {
            var report = insight.requestSecurityReport(actor, hours);
            adminLog("Yêu cầu Nexora phân tích bảo mật " + hours + " giờ (báo cáo #" + report.id() + ")");
        }, this::refreshSecurityAnalysis);
    }

    private void showSecurityReport(com.studyconnect.server.model.dao.InsightStore.SecurityReport report) {
        ServerTheme.showDetail(view, "Báo cáo bảo mật #" + report.id(),
                com.studyconnect.server.service.insight.InsightService.markdown(report));
    }

    private void exportSecurityReport(com.studyconnect.server.model.dao.InsightStore.SecurityReport report) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("studyconnect-bao-cao-bao-mat-" + report.id() + ".md"));
        if (chooser.showSaveDialog(view) != JFileChooser.APPROVE_OPTION) return;
        Path chosen = chooser.getSelectedFile().toPath();
        Path target = chosen.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".md") ? chosen
                : chosen.resolveSibling(chosen.getFileName() + ".md");
        runPrivileged("Không thể xuất báo cáo", Permission.SECURITY_VIEW, (access, actor) -> {
            Files.writeString(target, com.studyconnect.server.service.insight.InsightService.markdown(report),
                    java.nio.charset.StandardCharsets.UTF_8);
            auditService.success(actor, "SECURITY_REPORT_EXPORT", "SECURITY_REPORT", report.id(),
                    "Xuất Markdown -> " + target.getFileName());
            SwingUtilities.invokeLater(() -> view.showInfo("Đã xuất báo cáo ra " + target));
        }, null);
    }

    private void manageUserRoles(long userId, String username) {
        AdminSession session = adminSession;
        if (session == null) {
            promptAdminLogin(null, null);
            return;
        }
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                adminConsole.require(session, Permission.ROLE_MANAGE);
                return new Object[]{rbacDAO.findRoleCodes(userId), roleService.listRoles()};
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void done() {
                List<String> held;
                List<RbacDAO.RoleRow> roles;
                try {
                    Object[] result = get();
                    held = (List<String>) result[0];
                    roles = (List<RbacDAO.RoleRow>) result[1];
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException exception) {
                    if (exception.getCause() instanceof SecurityException security
                            && !(security instanceof PermissionDeniedException) && isSessionProblem(security)) {
                        handleAdminFailure(security);
                    } else {
                        view.showError("Không thể tải vai trò: " + rootMessage(exception));
                    }
                    return;
                }
                showRoleChoice(userId, username, held, roles);
            }
        }.execute();
    }

    private void showRoleChoice(long userId, String username, List<String> held, List<RbacDAO.RoleRow> roles) {
        List<String> assignable = new ArrayList<>();
        for (RbacDAO.RoleRow role : roles) {
            if (role.active() && !held.contains(role.code())) assignable.add(role.code() + " — " + role.name());
        }
        String current = held.isEmpty() ? "(chưa có, đang dùng vai trò cũ của tài khoản)" : String.join(", ", held);
        Object[] options = {"Gán vai trò…", "Thu hồi vai trò…", "Đóng"};
        int choice = JOptionPane.showOptionDialog(view, "Tài khoản: " + username + " (#" + userId + ")"
                        + "\nVai trò hiện tại: " + current
                        + "\n\nGán hoặc thu hồi vai trò. Mọi thay đổi được ghi vào nhật ký kiểm toán"
                        + "\nvà Client của người này nhận quyền mới ngay lập tức.",
                "Vai trò của " + username, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options,
                options[2]);
        if (choice == 0) {
            if (assignable.isEmpty()) {
                view.showInfo("Tài khoản đã có mọi vai trò đang hoạt động.");
                return;
            }
            Object picked = JOptionPane.showInputDialog(view, "Chọn vai trò để gán cho " + username + ":",
                    "Gán vai trò", JOptionPane.QUESTION_MESSAGE, null, assignable.toArray(), assignable.get(0));
            if (picked == null) return;
            String code = picked.toString().split(" — ", 2)[0];
            if (!view.confirm("Gán vai trò " + code + " cho " + username + "?")) return;
            runPrivileged("Không thể gán vai trò", Permission.ROLE_MANAGE, (access, actor) -> {
                if (!roleService.assignRole(access, actor, userId, code)) {
                    throw new IllegalStateException("Tài khoản đã có vai trò này.");
                }
                adminLog("Gán vai trò " + code + " cho user #" + userId + " (" + username + ")");
            }, this::refreshAfterRoleChange);
        } else if (choice == 1) {
            if (held.isEmpty()) {
                view.showInfo("Tài khoản chưa có vai trò nào trong bảng phân quyền.");
                return;
            }
            Object picked = JOptionPane.showInputDialog(view, "Chọn vai trò cần thu hồi của " + username + ":",
                    "Thu hồi vai trò", JOptionPane.QUESTION_MESSAGE, null, held.toArray(), held.get(0));
            if (picked == null) return;
            String code = picked.toString();
            if (!view.confirm("Thu hồi vai trò " + code + " của " + username + "?")) return;
            runPrivileged("Không thể thu hồi vai trò", Permission.ROLE_MANAGE, (access, actor) -> {
                if (!roleService.revokeRole(access, actor, userId, code)) {
                    throw new IllegalStateException("Tài khoản không có vai trò này.");
                }
                adminLog("Thu hồi vai trò " + code + " của user #" + userId + " (" + username + ")");
            }, this::refreshAfterRoleChange);
        }
    }

    private void refreshAfterRoleChange() {
        if (ServerFrame.USERS_PAGE.equals(currentPage)) refreshUsers();
        if (ServerFrame.ROLES_PAGE.equals(currentPage)) refreshRoles();
    }

    private void editRole(RbacDAO.RoleRow existing) {
        AdminSession session = adminSession;
        UserAccess access = session == null ? null : session.lastKnownAccess();
        if (access == null || !access.has(Permission.PERMISSION_MANAGE)) {
            view.showError("Cần quyền PERMISSION_MANAGE (mặc định chỉ SUPER_ADMIN) để tạo hoặc sửa vai trò.");
            return;
        }
        Set<Permission> grantable = access.isSuperAdmin()
                ? java.util.EnumSet.allOf(Permission.class) : access.permissions();
        int maxRank = access.isSuperAdmin() ? 99 : access.maxRank() - 1;
        if (maxRank < 1) {
            view.showError("Cấp vai trò của bạn không đủ để tạo vai trò mới.");
            return;
        }
        RoleEditorDialog.Result result = RoleEditorDialog.show(view, existing, grantable, maxRank);
        if (result == null) return;
        if (existing == null) {
            runPrivileged("Không thể tạo vai trò", Permission.PERMISSION_MANAGE, (current, actor) -> {
                roleService.createRole(current, actor, result.code(), result.name(), result.description(),
                        result.rankLevel(), result.permissions());
                adminLog("Tạo vai trò " + result.code());
            }, this::refreshRoles);
        } else {
            runPrivileged("Không thể sửa vai trò", Permission.PERMISSION_MANAGE, (current, actor) -> {
                roleService.updateRole(current, actor, existing.code(), result.name(), result.description(),
                        result.rankLevel(), result.active(), result.permissions());
                adminLog("Sửa vai trò " + existing.code());
            }, this::refreshRoles);
        }
    }

    private void runAdmin(String errorTitle, AdminAction action, Runnable afterwards) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                action.run();
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    view.showError(errorTitle + ": " + rootMessage(exception));
                }
                if (afterwards != null) afterwards.run();
            }
        }.execute();
    }


    private <T> void load(String key, DataTablePanel<T> table, Callable<List<T>> loader) {
        if (!loading.add(key)) return;
        table.setLoading(true);
        new SwingWorker<List<T>, Void>() {
            @Override
            protected List<T> doInBackground() throws Exception {
                return loader.call();
            }

            @Override
            protected void done() {
                loading.remove(key);
                try {
                    table.setItems(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    table.setItems(List.of());
                    table.showError("Không thể tải dữ liệu: " + rootMessage(exception));
                }
            }
        }.execute();
    }

    private static void adminLog(String message) {
        ServerLog.getInstance().log(ServerLog.Category.ADMIN, "[ADMIN] " + message);
    }

    private static void serverLog(String message) {
        ServerLog.getInstance().log(ServerLog.Category.SERVER, message);
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }


    private String resolveLocalIp() {
        String bindHost = ServerConfig.current().getBindHost();
        if (!"0.0.0.0".equals(bindHost) && !"::".equals(bindHost)) return bindHost;
        String virtualCandidate = null;
        try {
            for (java.net.NetworkInterface network
                    : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback() || network.isVirtual()) continue;
                String name = (network.getDisplayName() + " " + network.getName()).toLowerCase(java.util.Locale.ROOT);
                boolean virtual = name.contains("virtualbox") || name.contains("vmware")
                        || name.contains("hyper-v") || name.contains("vethernet") || name.contains("wsl");
                for (InetAddress address : java.util.Collections.list(network.getInetAddresses())) {
                    if (!(address instanceof java.net.Inet4Address) || !address.isSiteLocalAddress()) continue;
                    if (!virtual) return address.getHostAddress();
                    if (virtualCandidate == null) virtualCandidate = address.getHostAddress();
                }
            }
        } catch (Exception exception) {
        }
        if (virtualCandidate != null) return virtualCandidate;
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception exception) {
            return "127.0.0.1";
        }
    }

    private SystemMetrics systemMetrics() {
        java.lang.management.OperatingSystemMXBean bean =
                ManagementFactory.getOperatingSystemMXBean();
        if (bean instanceof com.sun.management.OperatingSystemMXBean os) {
            double cpu = os.getCpuLoad();
            long total = os.getTotalMemorySize();
            long used = total - os.getFreeMemorySize();
            return new SystemMetrics(
                    cpu < 0 ? 0 : (int) Math.round(cpu * 100),
                    Math.max(0, used),
                    Math.max(0, total)
            );
        }
        Runtime runtime = Runtime.getRuntime();
        long total = runtime.totalMemory();
        return new SystemMetrics(0, total - runtime.freeMemory(), total);
    }

    private String rootMessage(Throwable throwable) {
        return DatabaseConnection.rootMessage(throwable);
    }


    @Override
    public void onLog(String message) {
        ServerLog.getInstance().log(message);
    }

    @Override
    public void onStatusChanged(boolean running) {
        SwingUtilities.invokeLater(() -> {
            if (running) refreshDashboard();
            else handleTcpStopped();
        });
    }


    private void handleTcpStopped() {
        TCPServer current = server;
        if (current == null || current.isRunning()) {
            refreshDashboard();
            return;
        }
        if (transitioning) {
            tcpStoppedWhileStarting = true;
            return;
        }
        tcpStoppedWhileStarting = false;
        view.showError("TCP Server đã dừng (xem Nhật ký hệ thống). Các dịch vụ còn lại sẽ được dừng.");
        stopServer(null);
    }

    @Override
    public void onClientCountChanged(int clientCount) {
        SwingUtilities.invokeLater(() -> {
            view.setClientCount(clientCount);
            if (ServerFrame.DASHBOARD_PAGE.equals(currentPage)) refreshDashboard();
            if (ServerFrame.USERS_PAGE.equals(currentPage)) refreshUsers();
        });
    }

    @Override
    public void onPostCreated(PostDTO post) {
        SwingUtilities.invokeLater(() -> {
            if (ServerFrame.DASHBOARD_PAGE.equals(currentPage)) refreshDashboard();
            if (ServerFrame.CONTENT_PAGE.equals(currentPage)) refreshContent();
        });
    }

    private record SystemMetrics(
            int cpuPercent,
            long usedMemory,
            long totalMemory
    ) {
    }
}
