package com.studyconnect.server.controller;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.PostDTO;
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
import com.studyconnect.server.view.RoleEditorDialog;
import com.studyconnect.server.view.RolesPanel;
import com.studyconnect.server.event.ServerEventListener;
import com.studyconnect.server.model.dao.AiMonitorDAO;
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
    private final GroupCallHistoryDAO groupCallHistoryDAO = new GroupCallHistoryDAO();
    private final AuthService authService = new AuthService();
    private final PostService postService = new PostService();
    private final CommentService commentService = new CommentService();
    private final RbacDAO rbacDAO = new RbacDAO();
    private final AuditLogDAO auditLogDAO = new AuditLogDAO();
    private final SecurityEventDAO securityEventDAO = new SecurityEventDAO();
    private final PermissionService permissionService = PermissionService.getDefault();
    private final AuditService auditService = AuditService.getDefault();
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
            ServerFrame.AUDIT_PAGE, Set.of(Permission.AUDIT_LOG_VIEW, Permission.SECURITY_VIEW));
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
        DataTablePanel<DocumentDAO.AdminReportRow> reports = view.getContentPanel().reports();
        reports.addAction("Làm mới", false, false, ignored -> refreshContent());
        reports.addAction("Chi tiết", false, true, this::showReportDetail);
        reports.setDoubleClickAction(this::showReportDetail);
        reports.addAction("Ẩn tài liệu bị báo cáo", false, true,
                report -> moderateDocument(report.documentId(), report.documentTitle(), report.documentStatus(), "HIDDEN"));
        reports.addAction("Đánh dấu đã xử lý", false, true, report -> closeReport(report, false));
        reports.addAction("Bỏ qua báo cáo", false, true, report -> closeReport(report, true));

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
        view.getFilePanel().library().addAction("Làm mới", false, false, ignored -> refreshFiles());
        view.getFilePanel().library().addAction("Chi tiết", false, true, row -> showDocumentDetail(row.document()));
        view.getFilePanel().library().setDoubleClickAction(row -> showDocumentDetail(row.document()));

        view.getAiPanel().requests().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().documents().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().services().addAction("Kiểm tra lại", false, false, ignored -> refreshAi());
        view.getAiPanel().logs().addAction("Làm mới", false, false, ignored -> refreshAi());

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
                TCPServer tcpServer = new TCPServer(config, ServerController.this);
                FileTransferServer fileServer = new FileTransferServer(config);

                fileServer.setDocumentListener(change -> {
                    if (tcpServer.isRunning()) tcpServer.getRequestRouter().publishDocumentChange(change);
                });
                server = tcpServer;
                fileTransferServer = fileServer;
                startedAt = System.currentTimeMillis();
                try {
                    InternalAiHttpServer aiServer = new InternalAiHttpServer(config);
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
        load("document-reports", view.getContentPanel().reports(), () -> documentDAO.findReportsForAdmin(LIST_LIMIT));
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

    private void showReportDetail(DocumentDAO.AdminReportRow report) {
        ServerTheme.showDetail(view, "Báo cáo #" + report.id(),
                "Tài liệu: #" + report.documentId() + " " + report.documentTitle()
                        + " (" + com.studyconnect.server.view.ContentPanel.documentStatusText(report.documentStatus()) + ")"
                        + "\nNgười báo cáo: " + report.reporterName() + " (#" + report.reporterId() + ")"
                        + "\nLý do: " + com.studyconnect.common.dto.DocumentCommandDTO.reasonLabel(report.reason())
                        + "\nTrạng thái: " + com.studyconnect.server.view.ContentPanel.reportStatusText(report.status())
                        + "\nGửi lúc: " + ServerTheme.formatTime(report.createdAt())
                        + "\nĐóng lúc: " + ServerTheme.formatTime(report.resolvedAt())
                        + "\nGhi chú xử lý: " + valueOr(report.resolutionNote(), "--")
                        + "\n\nMô tả của người báo cáo:\n" + valueOr(report.detail(), "(không có)"));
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
        TCPServer current = server;
        runAudited("Không thể cập nhật tài liệu", Permission.CONTENT_MODERATE, "DOCUMENT_MODERATE", "DOCUMENT",
                documentId, currentStatus + " -> " + status, () -> {
            if (current != null && current.isRunning()) {
                current.getRequestRouter().moderateDocument(documentId, status, null);
                adminLog("Tài liệu #" + documentId + ": " + currentStatus + " -> " + status);
            } else {
                offlineDocumentService().moderate(documentId, status, null);
                adminLog("Tài liệu #" + documentId + ": " + currentStatus + " -> " + status
                        + " (Server đang dừng, không gửi thông báo tới Client)");
            }
        }, this::refreshContent);
    }

    private void closeReport(DocumentDAO.AdminReportRow report, boolean dismissed) {
        if (!"OPEN".equals(report.status())) {
            view.showInfo("Báo cáo này đã được xử lý.");
            return;
        }
        String note = JOptionPane.showInputDialog(view, (dismissed ? "Bỏ qua" : "Đánh dấu đã xử lý")
                + " báo cáo #" + report.id() + ". Ghi chú (không bắt buộc):", "Báo cáo tài liệu",
                JOptionPane.QUESTION_MESSAGE);
        if (note == null) return;
        runAudited("Không thể cập nhật báo cáo", Permission.REPORT_HANDLE, dismissed ? "REPORT_DISMISS" : "REPORT_RESOLVE",
                "DOCUMENT_REPORT", report.id(), "Tài liệu #" + report.documentId(), () -> {
            offlineDocumentService().closeReport(report.id(), dismissed, note);
            adminLog("Báo cáo tài liệu #" + report.id() + " (tài liệu #" + report.documentId() + "): "
                    + (dismissed ? "DISMISSED" : "RESOLVED"));
        }, this::refreshContent);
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
        TCPServer current = server;
        runAudited("Không thể cập nhật bài viết", Permission.CONTENT_MODERATE, "POST_MODERATE", "POST", post.id(),
                post.status() + " -> " + status, () -> {
            if (current != null && current.isRunning()) {
                current.getRequestRouter().moderatePost(post.id(), status);
            } else {
                postService.moderatePost(post.id(), status);
                adminLog("Bài viết #" + post.id() + ": " + post.status() + " -> " + status
                        + " (Server đang dừng, không gửi thông báo tới Client)");
            }
        }, this::refreshContent);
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
        TCPServer current = server;
        runAudited("Không thể cập nhật bình luận", Permission.CONTENT_MODERATE, "COMMENT_MODERATE", "COMMENT",
                comment.id(), comment.status() + " -> " + status, () -> {
            if (current != null && current.isRunning()) {
                current.getRequestRouter().moderateComment(comment.id(), status);
            } else {
                commentService.moderateComment(comment.id(), status);
                adminLog("Bình luận #" + comment.id() + ": " + comment.status() + " -> " + status
                        + " (Server đang dừng, không gửi thông báo tới Client)");
            }
        }, this::refreshContent);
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
        load("files", view.getFilePanel().files(), () -> {
            Path uploadDirectory = Paths.get(ServerConfig.current().getUploadDirectory()).toAbsolutePath().normalize();
            List<FilePanel.FileRow> rows = new ArrayList<>();
            for (AdminFileDTO file : attachmentDAO.findAllForAdmin()) {
                rows.add(new FilePanel.FileRow(file, existsOnDisk(file.storagePath(), uploadDirectory)));
            }
            return rows;
        });
        load("library-files", view.getFilePanel().library(), () -> {
            Path libraryDirectory = Paths.get(ServerConfig.current().getLibraryDirectory()).toAbsolutePath().normalize();
            List<FilePanel.LibraryRow> rows = new ArrayList<>();
            for (DocumentDAO.AdminDocumentRow document : documentDAO.findForAdmin(LIST_LIMIT)) {
                boolean onDisk;
                try {
                    onDisk = Files.isRegularFile(libraryDirectory.resolve(document.storedName()).normalize());
                } catch (InvalidPathException exception) {
                    onDisk = false;
                }
                rows.add(new FilePanel.LibraryRow(document, onDisk));
            }
            return rows;
        });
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
        TCPServer current = server;
        view.getAiPanel().requests().setItems(current == null ? List.of()
                : current.getRequestRouter().getStatistics().recent(ActionType.AI_RAG_QUERY));
        load("ai-documents", view.getAiPanel().documents(), () -> aiMonitorDAO.findAiDocuments(LIST_LIMIT));
        load("ai-services", view.getAiPanel().services(), this::aiServices);
        List<ServerLog.Entry> aiLogs = new ArrayList<>();
        for (ServerLog.Entry entry : ServerLog.getInstance().snapshot()) {
            if (entry.category() == ServerLog.Category.AI) aiLogs.add(entry);
        }
        Collections.reverse(aiLogs);
        view.getAiPanel().logs().setItems(aiLogs);
    }

    private void refreshAiOverview() {
        if (!loading.add("ai-overview")) return;
        TCPServer current = server;
        FileTransferServer fileServer = fileTransferServer;
        new SwingWorker<Map<String, String>, Void>() {
            @Override
            protected Map<String, String> doInBackground() {
                Map<String, String> values = new LinkedHashMap<>();
                values.put("AI HTTP nội bộ", aiHttpServer != null ? "Đang chạy tại " + aiHttpAddress()
                        : "Không chạy (" + valueOr(aiHttpError, "chưa khởi động") + ")");
                values.put("Địa chỉ Nexora RAG (n8n)", ragAddress());
                values.put("Khóa nội bộ STUDYCONNECT_AI_INTERNAL_SECRET",
                        isConfigured("STUDYCONNECT_AI_INTERNAL_SECRET") ? "Đã cấu hình" : "Chưa cấu hình");
                values.put("Header xác thực NEXORA_RAG_AUTH_VALUE",
                        isConfigured("NEXORA_RAG_AUTH_VALUE") ? "Đã cấu hình" : "Không dùng");
                RequestStatistics.ActionSummary summary = null;
                if (current != null) {
                    for (RequestStatistics.ActionSummary item : current.getRequestRouter().getStatistics().summaries()) {
                        if (item.action() == ActionType.AI_RAG_QUERY) summary = item;
                    }
                }
                if (summary == null) {
                    values.put("Yêu cầu AI", current == null ? "Server chưa chạy" : "Chưa có dữ liệu");
                } else {
                    values.put("Yêu cầu AI", summary.total() + " (lỗi: " + summary.failed() + ")");
                    values.put("Thời gian xử lý trung bình / lâu nhất",
                            summary.averageMillis() + " ms / " + summary.maxMillis() + " ms");
                }
                long aiUploads = 0;
                if (fileServer != null) {
                    for (FileTransferServer.TransferSnapshot transfer : fileServer.getTransfers()) {
                        if ("UPLOAD_AI_ATTACHMENT".equals(transfer.operation())) aiUploads++;
                    }
                }
                values.put("Lượt tải tài liệu AI (File Server)", fileServer == null ? "File Server đang dừng"
                        : String.valueOf(aiUploads));
                try {
                    values.put("Tài liệu PDF trong bài viết", String.valueOf(aiMonitorDAO.countPostPdfDocuments()));
                } catch (SQLException exception) {
                    values.put("Tài liệu PDF trong bài viết",
                            "Không đọc được (" + DatabaseConnection.rootMessage(exception) + ")");
                }
                values.put("Token sử dụng / chi phí", "Không hỗ trợ (Server không nhận số liệu này từ n8n)");
                return values;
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

    private List<ServiceStatusDTO> aiServices() {
        List<ServiceStatusDTO> services = new ArrayList<>();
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
