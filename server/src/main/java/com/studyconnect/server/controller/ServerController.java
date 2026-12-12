package com.studyconnect.server.controller;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.server.event.ServerEventListener;
import com.studyconnect.server.model.dao.AiMonitorDAO;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.model.dao.CommentDAO;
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

/**
 * Điều phối giao diện quản trị với backend. Mọi truy vấn database và thao tác mạng chạy trong SwingWorker,
 * EDT chỉ cập nhật giao diện.
 */
public class ServerController implements ServerEventListener {
    private static final int LIST_LIMIT = 1000;
    private static final int CALL_HISTORY_LIMIT = 300;
    private static final int AI_HTTP_PORT = 8081;
    private static final String DEFAULT_RAG_URL = "http://localhost:5678/webhook/studyconnect/ai/rag/query";

    private final ServerFrame view;
    private final UserDAO userDAO = new UserDAO();
    private final PostDAO postDAO = new PostDAO();
    private final CommentDAO commentDAO = new CommentDAO();
    private final MessageDAO messageDAO = new MessageDAO();
    private final FollowDAO followDAO = new FollowDAO();
    private final PostAttachmentDAO attachmentDAO = new PostAttachmentDAO();
    private final CallHistoryDAO callHistoryDAO = new CallHistoryDAO();
    private final AiMonitorDAO aiMonitorDAO = new AiMonitorDAO();
    private final AuthService authService = new AuthService();
    private final PostService postService = new PostService();
    private final CommentService commentService = new CommentService();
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
        view.getSettingsPanel().setConfig(ServerConfig.current());
        refreshDashboard();
        refreshUsers();
    }

    // ===== Sự kiện chung =====

    private void initializeEvents() {
        view.addStartListener(event -> startServer());
        view.addStopListener(event -> stopServer(null));
        view.addClearLogListener(event -> view.clearLog());
        view.addUserRefreshListener(event -> refreshUsers());
        view.addUserDetailListener(event -> showUserDetail());
        view.addUserStatusListener(event -> toggleSelectedUserStatus());
        view.addUserRoleListener(event -> toggleSelectedUserRole());
        view.getNetworkPanel().setDisconnectListener(id -> {
            TCPServer current = server;
            if (current == null) return;
            runAdmin("Không thể ngắt kết nối", () -> {
                boolean closed = current.disconnectClient(id);
                adminLog(closed ? "Đã ngắt kết nối " + id : "Kết nối đã đóng trước đó: " + id);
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
                ServerLog.getInstance().removeListener(logListener);
                stopServer(() -> {
                    ServerLog.getInstance().close();
                    view.dispose();
                    // Dịch vụ đã dừng; thoát hẳn để không còn luồng nền nào giữ tiến trình.
                    System.exit(0);
                });
            }
        });
    }

    private void refreshPage(String page) {
        switch (page) {
            case ServerFrame.DASHBOARD_PAGE -> refreshDashboard();
            case ServerFrame.NETWORK_PAGE -> refreshNetwork();
            case ServerFrame.USERS_PAGE -> {
                refreshUsers();
                refreshFollows();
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
            default -> {
            }
        }
    }

    /** Số liệu cần truy vấn database: 5 giây một lần và chỉ cho trang đang mở. */
    private void refreshPeriodic() {
        if (ServerFrame.DASHBOARD_PAGE.equals(currentPage)) refreshDashboard();
        if (ServerFrame.AI_PAGE.equals(currentPage)) refreshAiOverview();
    }

    /** Số liệu trong bộ nhớ Server: 1 giây một lần cho trang đang mở. */
    private void refreshLive() {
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
        // Người dùng - tab Theo dõi
        view.getFollowPanel().addAction("Làm mới", false, false, ignored -> refreshFollows());

        // Nội dung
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

        // Giao tiếp
        view.getCommunicationPanel().messages().addAction("Làm mới", false, false,
                ignored -> refreshMessages());
        initializeCallActions(view.getCommunicationPanel().audioCalls(), "AUDIO");
        initializeCallActions(view.getCommunicationPanel().videoCalls(), "VIDEO");

        // Tệp: chỉ xem, không có thao tác xóa tệp người dùng.
        view.getFilePanel().files().addAction("Làm mới", false, false, ignored -> refreshFiles());
        view.getFilePanel().files().addAction("Chi tiết", false, true, this::showFileDetail);
        view.getFilePanel().files().setDoubleClickAction(this::showFileDetail);

        // Nexora AI (chỉ đọc)
        view.getAiPanel().requests().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().documents().addAction("Làm mới", false, false, ignored -> refreshAi());
        view.getAiPanel().services().addAction("Kiểm tra lại", false, false, ignored -> refreshAi());
        view.getAiPanel().logs().addAction("Làm mới", false, false, ignored -> refreshAi());

        // Nhật ký
        DataTablePanel<ServerLog.Entry> logs = view.getLogPanel().entries();
        logs.addAction("Chi tiết", false, true, entry -> ServerTheme.showDetail(view, "Nhật ký",
                entry.format()));
        logs.setDoubleClickAction(entry -> ServerTheme.showDetail(view, "Nhật ký", entry.format()));
        logs.addAction("Xuất ra file", false, false, ignored -> exportLogs());
        logs.addAction("Xóa bộ nhớ", false, false, ignored -> clearLogMemory());

        // Cài đặt
        SettingsPanel settings = view.getSettingsPanel();
        settings.addSaveListener(event -> saveSettings());
        settings.addReloadListener(event -> reloadSettings());
        settings.addTestDatabaseListener(event -> testDatabase());
    }

    private void initializeCallActions(CallMonitorPanel panel, String type) {
        panel.active().addAction("Kết thúc cuộc gọi", true, true, call -> endCall(call));
        panel.history().addAction("Làm mới", false, false, ignored -> refreshCallHistory(panel, type));
    }

    // ===== Vòng đời Server =====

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
                // Đóng bản ghi cuộc gọi dang dở của lần chạy trước trước khi nhận cuộc gọi mới.
                try {
                    int closed = callHistoryDAO.closeUnfinishedCalls();
                    if (closed > 0) serverLog("Đã đóng " + closed + " bản ghi cuộc gọi dang dở từ lần chạy trước");
                } catch (SQLException exception) {
                    ServerLog.getInstance().error(ServerLog.Category.ERROR,
                            "Không thể cập nhật lịch sử cuộc gọi dang dở: " + DatabaseConnection.rootMessage(exception));
                }
                TCPServer tcpServer = new TCPServer(config, ServerController.this);
                FileTransferServer fileServer = new FileTransferServer(config);
                server = tcpServer;
                fileTransferServer = fileServer;
                startedAt = System.currentTimeMillis();
                try {
                    InternalAiHttpServer aiServer = new InternalAiHttpServer();
                    aiServer.start();
                    aiHttpServer = aiServer;
                    aiHttpError = null;
                    serverLog("AI HTTP Server đang chạy tại cổng " + AI_HTTP_PORT);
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
                    // Người dùng bấm Dừng hoặc đóng cửa sổ trong lúc đang khởi động.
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
            // Chờ bước khởi động/dừng hiện tại xong để không bỏ sót dịch vụ nào.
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
                    // Có yêu cầu dừng/đóng cửa sổ trong lúc đang dừng: dịch vụ đã dừng, chỉ chạy bước tiếp theo.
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

    // ===== 1. Tổng quan =====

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

                // -1: không đọc được database, giao diện hiển thị "--" thay vì số 0 giả.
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
                aiHttpServer != null ? "Cổng " + AI_HTTP_PORT : valueOr(aiHttpError, "Đã dừng")));
        services.add(new ServiceStatusDTO("MySQL", databaseError == null,
                databaseError == null ? DatabaseConnection.describe() : databaseError));
        return services;
    }

    private ServiceStatusDTO udpStatus(String name, UDPServer.Snapshot snapshot) {
        boolean running = snapshot != null && snapshot.running();
        return new ServiceStatusDTO(name, running, running
                ? "Cổng " + snapshot.port() + ", " + snapshot.sessions() + " phiên" : "Đã dừng");
    }

    // ===== 2. Giám sát mạng =====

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

    // ===== 3. Người dùng =====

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
        runAdmin("Không thể cập nhật trạng thái", () -> {
            if (!authService.updateAccountStatus(user.id(), nextStatus)) {
                throw new IllegalStateException("Không tìm thấy người dùng cần cập nhật.");
            }
            TCPServer current = server;
            if (locking && current != null) {
                current.revokeUser(user.id(), "Tài khoản của bạn đã bị quản trị viên khóa.");
            }
            adminLog("User #" + user.id() + " (" + user.username() + "): " + nextStatus);
        }, this::refreshUsers);
    }

    private void toggleSelectedUserRole() {
        AdminUserDTO user = view.getSelectedUser();
        if (user == null) {
            view.showError("Vui lòng chọn một người dùng.");
            return;
        }
        String nextRole = "ADMIN".equalsIgnoreCase(user.role()) ? "USER" : "ADMIN";
        if (!view.confirm("Đổi vai trò của " + user.username() + " thành " + nextRole + "?")) return;
        runAdmin("Không thể đổi vai trò", () -> {
            if (!userDAO.updateRole(user.id(), nextRole)) {
                throw new IllegalStateException("Không tìm thấy người dùng cần cập nhật.");
            }
            adminLog("User #" + user.id() + " (" + user.username() + ") đổi vai trò thành " + nextRole);
        }, this::refreshUsers);
    }

    // ===== 4. Nội dung =====

    private void refreshContent() {
        load("posts", view.getContentPanel().posts(), postDAO::findAllForAdmin);
        load("comments", view.getContentPanel().comments(), () -> commentDAO.findAllForAdmin(LIST_LIMIT));
        load("likes", view.getContentPanel().likes(), () -> postDAO.findLikesForAdmin(LIST_LIMIT));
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
        runAdmin("Không thể cập nhật bài viết", () -> {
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
        runAdmin("Không thể cập nhật bình luận", () -> {
            if (current != null && current.isRunning()) {
                current.getRequestRouter().moderateComment(comment.id(), status);
            } else {
                commentService.moderateComment(comment.id(), status);
                adminLog("Bình luận #" + comment.id() + ": " + comment.status() + " -> " + status
                        + " (Server đang dừng, không gửi thông báo tới Client)");
            }
        }, this::refreshContent);
    }

    // ===== 5. Giao tiếp =====

    private void refreshCommunication() {
        refreshMessages();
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

    /** Cuộc gọi đang diễn ra nằm trong bộ nhớ CallService nên cập nhật mỗi giây. */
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
        runAdmin("Không thể kết thúc cuộc gọi", () -> current.getRequestRouter().endCallByAdmin(call.getCallId()),
                this::refreshCommunication);
    }

    // ===== 6. Tệp =====

    private void refreshFiles() {
        load("files", view.getFilePanel().files(), () -> {
            Path uploadDirectory = Paths.get(ServerConfig.current().getUploadDirectory()).toAbsolutePath().normalize();
            List<FilePanel.FileRow> rows = new ArrayList<>();
            for (AdminFileDTO file : attachmentDAO.findAllForAdmin()) {
                rows.add(new FilePanel.FileRow(file, existsOnDisk(file.storagePath(), uploadDirectory)));
            }
            return rows;
        });
    }

    /** Cùng quy tắc tìm tệp của File Server: đường dẫn đã lưu, hoặc cùng tên trong thư mục hiện tại. */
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

    // ===== 7. Nexora AI (chỉ đọc) =====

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
                values.put("AI HTTP nội bộ", aiHttpServer != null ? "Đang chạy tại cổng " + AI_HTTP_PORT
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
        services.add(new ServiceStatusDTO("AI HTTP nội bộ (cổng " + AI_HTTP_PORT + ")", aiHttpServer != null,
                aiHttpServer != null ? "Nhận yêu cầu xác thực phiên từ n8n" : valueOr(aiHttpError, "Không chạy")));
        TCPServer current = server;
        services.add(new ServiceStatusDTO("TCP Server (AI_RAG_QUERY)", current != null && current.isRunning(),
                current != null && current.isRunning() ? "Nhận câu hỏi AI từ Client" : "Đã dừng"));
        FileTransferServer fileServer = fileTransferServer;
        services.add(new ServiceStatusDTO("File Server (tải tài liệu AI)", fileServer != null && fileServer.isRunning(),
                fileServer != null && fileServer.isRunning() ? "Cổng " + fileServer.getPort() : "Đã dừng"));
        String address = ragAddress();
        try {
            URI uri = URI.create(System.getenv().getOrDefault("NEXORA_RAG_URL", DEFAULT_RAG_URL));
            int port = uri.getPort() > 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
            try (Socket socket = new Socket()) {
                // Chỉ kiểm tra mở được cổng TCP, không gửi yêu cầu nào tới n8n.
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

    /** Địa chỉ RAG không kèm query string để tránh lộ tham số nhạy cảm. */
    private static String ragAddress() {
        String url = System.getenv().getOrDefault("NEXORA_RAG_URL", DEFAULT_RAG_URL);
        int query = url.indexOf('?');
        return (query < 0 ? url : url.substring(0, query))
                + (System.getenv("NEXORA_RAG_URL") == null ? " (mặc định)" : "");
    }

    private static boolean isConfigured(String name) {
        String value = System.getenv(name);
        return value != null && !value.isBlank();
    }

    // ===== 8. Nhật ký =====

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

    /** Xuất đúng các dòng đang hiển thị theo bộ lọc, theo thứ tự thời gian. */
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

    // ===== 9. Cài đặt =====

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

    /** Cấu hình áp dụng được khi Server đang chạy; phần mạng/thread pool cần khởi động lại. */
    public static void applyRuntimeSettings(ServerConfig config) {
        DatabaseConnection.configure(config);
        SessionManager.getInstance().setTimeoutMinutes(config.getSessionTimeoutMinutes());
        ServerLog.getInstance().configure(config);
    }

    // ===== Tiện ích =====

    private interface AdminAction {
        void run() throws Exception;
    }

    /** Chạy thao tác quản trị ngoài EDT, báo lỗi bằng hộp thoại và làm mới dữ liệu sau khi xong. */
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

    /** Tải dữ liệu cho bảng ngoài EDT; bỏ qua nếu lần tải trước của cùng bảng chưa xong. */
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

    /**
     * Địa chỉ để Client nhập: địa chỉ bind nếu Server chỉ nghe trên một địa chỉ cụ thể,
     * ngược lại là IPv4 LAN của card mạng thật (bỏ qua card ảo VirtualBox/VMware/Hyper-V).
     */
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
            // Dùng địa chỉ bên dưới.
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

    // ===== ServerEventListener (gọi từ thread mạng) =====

    @Override
    public void onLog(String message) {
        // Nhật ký chung hiển thị lại trên Tổng quan qua listener của ServerLog.
        ServerLog.getInstance().log(message);
    }

    @Override
    public void onStatusChanged(boolean running) {
        SwingUtilities.invokeLater(() -> {
            if (running) refreshDashboard();
            else handleTcpStopped();
        });
    }

    /** TCP Server tự dừng (không bind được cổng hoặc lỗi): dừng nốt File/AI để trạng thái nhất quán. */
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
