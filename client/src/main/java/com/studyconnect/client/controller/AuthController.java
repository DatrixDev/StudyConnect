package com.studyconnect.client.controller;

import com.formdev.flatlaf.json.Json;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.ConnectionMonitor;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.*;
import com.studyconnect.client.view.auth.LoginFrame;
import com.studyconnect.client.view.auth.RegisterFrame;
import com.studyconnect.client.view.main.MainFrame;
import com.studyconnect.client.view.component.CommentDialog;
import com.studyconnect.client.view.message.MessagesPanel;
import com.studyconnect.client.view.study.StudyGroupsPanel;
import com.studyconnect.client.view.document.ContributionPanel;
import com.studyconnect.client.view.document.DocumentLibraryPanel;
import com.studyconnect.client.view.document.DocumentsPage;
import com.studyconnect.client.view.document.LeaderboardPanel;
import com.studyconnect.client.view.component.ReportDialog;
import com.studyconnect.client.view.moderation.ModeratorCenterPanel;
import com.studyconnect.client.view.learning.LearningPage;
import com.studyconnect.common.dto.*;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public class AuthController {

    private final AuthService authService;
    private final PostService postService;
    private final CommentService commentService;
    private final TCPClient tcpClient;
    private final FileTransferClient fileTransferClient;

    private LoginFrame loginFrame;
    private RegisterFrame registerFrame;

    private MainFrame mainFrame;
    private MainController mainController;
    private MessageController messageController;
    private CallController activeCallController;
    private GroupCallController activeGroupCallController;
    private StudyGroupController activeStudyGroupController;
    private DocumentLibraryController activeDocumentController;
    private DocumentLibraryController activeGroupDocumentController;
    private DocumentStatsController activeDocumentStatsController;
    private ModerationController activeModerationController;
    private NexoraController activeNexoraController;
    private LearningController activeLearningController;
    private ModerationClientService moderationService;
    private ConnectionMonitor connectionMonitor;
    private static final String DISCONNECTED_TITLE = " — Mất kết nối, đang kết nối lại...";
    /** Server chờ n8n tối đa 60 giây (mặc định, cấu hình ai.rag.timeout.seconds) cộng thời gian xếp hàng. */
    private static final long AI_REQUEST_TIMEOUT_SECONDS = 120;

    public AuthController(
            AuthService authService,
            PostService postService,
            CommentService commentService,
            TCPClient tcpClient,
            FileTransferClient fileTransferClient
    ) {
        if (authService == null) {
            throw new IllegalArgumentException(
                    "AuthService không được null"
            );
        }

        if (postService == null) {
            throw new IllegalArgumentException(
                    "PostService không được null"
            );
        }

        if (commentService == null) {
            throw new IllegalArgumentException(
                    "CommentService không được null"
            );
        }

        if (tcpClient == null) {
            throw new IllegalArgumentException(
                    "TCPClient không được null"
            );
        }

        if (fileTransferClient == null) {
            throw new IllegalArgumentException("FileTransferClient không được null");
        }

        this.authService = authService;
        this.postService = postService;
        this.commentService = commentService;
        this.tcpClient = tcpClient;
        this.fileTransferClient = fileTransferClient;
    }

    public void showLogin() {
        if (registerFrame != null) {
            registerFrame.dispose();
            registerFrame = null;
        }

        loginFrame = new LoginFrame();

        loginFrame.addLoginListener(
                event -> handleLogin()
        );

        loginFrame.addRegisterListener(
                event -> showRegister()
        );

        loginFrame.setVisible(true);
    }

    private void showRegister() {
        if (loginFrame != null) {
            loginFrame.dispose();
            loginFrame = null;
        }

        registerFrame = new RegisterFrame();

        registerFrame.addRegisterListener(
                event -> handleRegister()
        );

        registerFrame.addLoginListener(
                event -> showLogin()
        );

        registerFrame.setVisible(true);
    }

    private void handleLogin() {
        String account = loginFrame.getAccount();
        String password = loginFrame.getPasswordText();

        if (account.isBlank() || password.isBlank()) {
            loginFrame.showError(
                    "Vui lòng nhập đầy đủ tài khoản và mật khẩu."
            );
            return;
        }

        loginFrame.setLoading(true);

        SwingWorker<Response<AuthResponseDTO>, Void> worker =
                new SwingWorker<>() {

                    @Override
                    protected Response<AuthResponseDTO> doInBackground()
                            throws Exception {
                        if (!tcpClient.isConnected()) tcpClient.connect();
                        LoginDTO loginDTO =
                                new LoginDTO(account, password);

                        return authService.login(loginDTO);
                    }

                    @Override
                    protected void done() {
                        loginFrame.setLoading(false);

                        try {
                            Response<AuthResponseDTO> response =
                                    get();

                            if (response == null) {
                                loginFrame.showError(
                                        "Server không trả về phản hồi."
                                );
                                return;
                            }

                            if (!response.isSuccess()) {
                                loginFrame.showError(
                                        response.getMessage()
                                );
                                return;
                            }

                            AuthResponseDTO authResponseDTO =
                                    response.getData();

                            if (authResponseDTO == null) {
                                loginFrame.showError(
                                        "Server không trả về "
                                                + "thông tin đăng nhập."
                                );
                                return;
                            }

                            String token =
                                    authResponseDTO.getToken();

                            if (token == null
                                    || token.isBlank()) {
                                loginFrame.showError(
                                        "Server không trả về "
                                                + "token đăng nhập."
                                );
                                return;
                            }

                            
                            CurrentUser.setSession(
                                    authResponseDTO
                            );

                            
                            postService.setAuthToken(token);
                            commentService.setAuthToken(token);

                            openMainFrame();

                        } catch (Exception exception) {
                            loginFrame.showError(
                                    "Không thể kết nối đến Server: "
                                            + getCauseMessage(exception)
                            );
                        }
                    }
                };

        worker.execute();
    }

    private void handleRegister() {
        String fullName = registerFrame.getFullName();
        String username = registerFrame.getUsername();
        String email = registerFrame.getEmail();
        String password = registerFrame.getPasswordText();
        String confirmPassword =
                registerFrame.getConfirmPassword();

        if (fullName.isBlank()
                || username.isBlank()
                || email.isBlank()
                || password.isBlank()
                || confirmPassword.isBlank()) {

            registerFrame.showError(
                    "Vui lòng nhập đầy đủ thông tin."
            );
            return;
        }

        if (!email.matches(
                "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
        )) {
            registerFrame.showError(
                    "Email không đúng định dạng."
            );
            return;
        }

        if (!password.equals(confirmPassword)) {
            registerFrame.showError(
                    "Mật khẩu xác nhận không khớp."
            );
            return;
        }

        if (password.length() < 6) {
            registerFrame.showError(
                    "Mật khẩu phải có ít nhất 6 ký tự."
            );
            return;
        }

        if (!registerFrame.isTermsAccepted()) {
            registerFrame.showError(
                    "Vui lòng chấp nhận điều khoản sử dụng."
            );
            return;
        }

        registerFrame.setLoading(true);

        SwingWorker<Response<AuthResponseDTO>, Void> worker =
                new SwingWorker<>() {

                    @Override
                    protected Response<AuthResponseDTO> doInBackground()
                            throws Exception {
                        if (!tcpClient.isConnected()) tcpClient.connect();
                        RegisterDTO registerDTO =
                                new RegisterDTO(
                                        username,
                                        password,
                                        fullName,
                                        email
                                );

                        return authService.register(
                                registerDTO
                        );
                    }

                    @Override
                    protected void done() {
                        registerFrame.setLoading(false);

                        try {
                            Response<AuthResponseDTO> response =
                                    get();

                            if (response == null) {
                                registerFrame.showError(
                                        "Server không trả về phản hồi."
                                );
                                return;
                            }

                            if (!response.isSuccess()) {
                                registerFrame.showError(
                                        response.getMessage()
                                );
                                return;
                            }

                            registerFrame.showSuccess(
                                    "Đăng ký thành công. "
                                            + "Bạn có thể đăng nhập!"
                            );

                            showLogin();

                        } catch (Exception exception) {
                            registerFrame.showError(
                                    "Không thể kết nối đến Server: "
                                            + getCauseMessage(exception)
                            );
                        }
                    }
                };

        worker.execute();
    }

    private void openMainFrame() {
        if (loginFrame != null) {
            loginFrame.dispose();
            loginFrame = null;
        }

        mainFrame = new MainFrame(fileTransferClient);
        mainFrame.setNexoraAiPdfUploader(
                file -> CompletableFuture.supplyAsync(() -> {
                    try {
                        return fileTransferClient.uploadAiPdf(
                                file,
                                CurrentUser.getToken()
                        );
                    } catch (IOException e) {
                        throw new CompletionException(e);
                    }
                })
        );
        mainFrame.setNexoraQuestionSender((conversationId,
                                           question,
                                           attachmentId,
                                           sourceType) ->
                CompletableFuture.supplyAsync(()-> {

                    try {
                        System.out.println("[NEXORA][CLIENT] Sending question length=" + question.length());
                        JsonObject body = new JsonObject();
                        body.addProperty("question",question);
                        if(attachmentId != null && attachmentId > 0) {
                            body.addProperty("attachmentId",attachmentId);
                        }
                        if (sourceType != null) {
                            body.addProperty("sourceType", sourceType);
                        }
                        Request<String> request = new Request<>(ActionType.AI_RAG_QUERY,CurrentUser.getToken(),body.toString());
                        // Server xử lý câu hỏi AI ở luồng nền và chờ n8n tối đa 60 giây (mặc định) cộng thời gian xếp hàng.
                        Response<String> response = tcpClient.sendRequest(request, AI_REQUEST_TIMEOUT_SECONDS);
                         System.out.println("[NEXORA][CLIENT] TCP response success=" + response.isSuccess());

                        if (!response.isSuccess())
                            throw new IllegalStateException(response.getMessage());

                        return JsonParser.parseString(response.getData())
                                .getAsJsonObject().get("answer").getAsString();

                    } catch (Exception exception) {
                        System.err.println("[NEXORA][CLIENT] ERROR "
                                + exception.getClass().getSimpleName() + ": " + exception.getMessage());

                        return "Không thể nhận phản hồi AI: " + exception.getMessage();
                    }
                }).thenAccept(answer -> mainFrame.showNexoraReply(conversationId, answer)));

        mainController = new MainController(
                mainFrame,
                postService,
                commentService,
                tcpClient,
                fileTransferClient
        );

        UserDTO currentUser = CurrentUser.getUser();
        if (currentUser == null || currentUser.getId() <= 0) {
            throw new IllegalStateException("Không tìm thấy người dùng đang đăng nhập");
        }
        MessagesPanel messagesPanel = new MessagesPanel(currentUser.getId());
        MessageService messageService = new MessageService(
                tcpClient,
                CurrentUser.getToken(),
                currentUser
        );
        messageController = new MessageController(
                mainFrame,
                messagesPanel,
                messageService,
                tcpClient,
                currentUser.getId()
        );

        CallService callService = new CallService(
                tcpClient,CurrentUser.getToken()
        );

        CallController callController  = new CallController(
                mainFrame,callService,tcpClient,currentUser.getId()
        );
        activeCallController = callController;
        messagesPanel.setCallHistoryListener(() -> callController.showCallHistory(mainFrame));
        mainController.setLogoutHandler(this::logout);

        messageController.setCallController(callController);
        GroupCallController groupCallController = new GroupCallController(mainFrame, callService, tcpClient,
                currentUser.getId(), currentUser.getFullName() == null || currentUser.getFullName().isBlank()
                        ? currentUser.getUsername() : currentUser.getFullName(), callController::isBusy);
        messageController.setGroupCallController(groupCallController);
        activeGroupCallController = groupCallController;
        mainFrame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                callController.close();
                groupCallController.close();
                StudyGroupController studyGroups = activeStudyGroupController;
                if (studyGroups != null) studyGroups.close();
                closeDocumentControllers();
                closeModerationController();
                closeNexoraController();
            }

            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                callController.close();
                groupCallController.close();
                StudyGroupController studyGroups = activeStudyGroupController;
                if (studyGroups != null) studyGroups.close();
                closeDocumentControllers();
                closeModerationController();
                closeNexoraController();
            }
        });
        messagesPanel.setUnreadCountListener(mainFrame::setMessageUnreadCount);
        mainFrame.setMessagesPanel(messagesPanel);
        mainFrame.setMessagesPageListener(messageController::loadConversations);
        messageController.loadConversations();


        StudyGroupsPanel studyGroupsPanel = new StudyGroupsPanel(currentUser.getId());
        MessageController chatController = messageController;
        MainFrame frame = mainFrame;
        StudyGroupController studyGroupController = new StudyGroupController(mainFrame, studyGroupsPanel,
                new StudyGroupClientService(tcpClient, CurrentUser.getToken()), messageService, tcpClient,
                currentUser.getId(), chatGroupId -> {
                    frame.showMessagesPage();
                    chatController.openGroupById(chatGroupId);
                });
        activeStudyGroupController = studyGroupController;
        mainFrame.setStudyGroupsPanel(studyGroupsPanel);
        mainFrame.setStudyGroupsPageListener(studyGroupController::onPageShown);


        DocumentClientService documentService =
                new DocumentClientService(tcpClient, fileTransferClient, CurrentUser.getToken());
        DocumentLibraryPanel documentsPanel = new DocumentLibraryPanel(false);
        activeDocumentController = new DocumentLibraryController(mainFrame, documentsPanel, documentService,
                new StudyGroupClientService(tcpClient, CurrentUser.getToken()), tcpClient);
        DocumentsPage documentsPage = new DocumentsPage(documentsPanel, new ContributionPanel(), new LeaderboardPanel());
        DocumentLibraryController libraryController = activeDocumentController;
        activeDocumentStatsController = new DocumentStatsController(documentsPage, documentService, tcpClient,
                libraryController::onPageShown);
        mainFrame.setDocumentsPanel(documentsPage);
        mainFrame.setDocumentsPageListener(activeDocumentStatsController::onPageShown);
        DocumentLibraryPanel groupDocumentsPanel = new DocumentLibraryPanel(true);
        DocumentLibraryController groupDocumentController = new DocumentLibraryController(mainFrame,
                groupDocumentsPanel, documentService, null, tcpClient);
        activeGroupDocumentController = groupDocumentController;
        studyGroupsPanel.getDocumentsTabHost().removeAll();
        studyGroupsPanel.getDocumentsTabHost().add(groupDocumentsPanel, java.awt.BorderLayout.CENTER);
        studyGroupsPanel.setDocumentsTabVisible(documentService.isAvailable());
        studyGroupsPanel.setSelectionListener(groupDocumentController::setStudyGroup);

        moderationService = new ModerationClientService(tcpClient, CurrentUser::getToken);
        ReportDialog.install(moderationService);
        ModeratorCenterPanel moderationPanel = new ModeratorCenterPanel();
        activeModerationController = new ModerationController(mainFrame, moderationPanel, moderationService,
                tcpClient, mainFrame::setModerationQueueCount);
        mainFrame.setModerationPanel(moderationPanel);
        mainFrame.setModerationPageListener(activeModerationController::onPageShown);
        updateModerationAccess();
        mainFrame.refreshRestrictionBanner();

        // Server có lịch sử Nexora AI (giao thức v3, đã chạy V13): dùng lịch sử lưu ở Server;
        // Server cũ: giữ luồng hỏi đáp cũ ở trên.
        NexoraClientService nexoraService = new NexoraClientService(tcpClient, fileTransferClient, CurrentUser.getToken());
        NexoraController nexora = new NexoraController(mainFrame.getNexoraPanel(), nexoraService, tcpClient);
        if (nexora.start()) {
            activeNexoraController = nexora;
            mainFrame.setNexoraPageListener(nexora::onPageShown);
            documentsPanel.setAskNexoraHandler(mainFrame::openNexoraWithLibraryDocument);
            groupDocumentsPanel.setAskNexoraHandler(mainFrame::openNexoraWithLibraryDocument);
        } else {
            nexora.close();
        }

        // Học tập với Nexora (giao thức v3, database đã chạy V14): menu chỉ hiện khi Server bật tính năng.
        LearningPage learningPage = new LearningPage();
        LearningController learning = new LearningController(mainFrame, learningPage,
                new LearningClientService(tcpClient, fileTransferClient, CurrentUser.getToken()), documentService,
                activeNexoraController == null ? null : nexoraService, tcpClient);
        if (learning.start()) {
            activeLearningController = learning;
            mainFrame.setLearningPage(learningPage);
            mainFrame.setLearningPageListener(learning::onPageShown);
            mainFrame.setLearningMenuVisible(true);
            java.util.function.BiConsumer<DocumentDTO, String> learnFromDocument = (document, kind) ->
                    mainFrame.openLearning(kind, new LearningSourceDTO(LearningCommandDTO.SOURCE_DOCUMENT,
                            document.getId(), document.getTitle()));
            documentsPanel.setLearnHandler(learnFromDocument);
            groupDocumentsPanel.setLearnHandler(learnFromDocument);
            if (activeNexoraController != null) {
                mainFrame.getNexoraPanel().setLearningHandler((conversation, kind) -> mainFrame.openLearning(kind,
                        new LearningSourceDTO(LearningCommandDTO.SOURCE_CONVERSATION, conversation.getId(),
                                conversation.getTitle())));
            }
        } else {
            learning.close();
        }

        mainFrame.setVisible(true);
        startSessionServices();

        mainFrame.setFeedLoading(true);

        mainController.loadAllPosts(posts -> {
            mainFrame.displayPosts(posts);
        });

        mainFrame.addCategoryListener(subject -> {
            mainFrame.setFeedLoading(true);

            mainController.loadPostsBySubject(
                    subject,
                    mainFrame::displayPosts
            );
        });

        mainFrame.addCreatePostListener(event -> {
            CreatePostDTO createPostDTO = mainFrame.getCreatePostData();

            if (createPostDTO == null) {
                return;
            }

            mainFrame.setCreatePostLoading(true);

            mainController.createPostWithAttachments(
                    createPostDTO,
                    mainFrame.getSelectedAttachments(),

                    createdPost -> {
                        mainFrame.clearPostInput();
                        mainFrame.addOrUpdatePost(createdPost);
                        mainFrame.showSuccess("Đăng bài thành công");
                    },

                    mainFrame::showError,

                    () -> mainFrame.setCreatePostLoading(false)
            );
        });

        mainFrame.setCommentListener(this::openComments);
    }



    private void closeNexoraController() {
        NexoraController nexora = activeNexoraController;
        activeNexoraController = null;
        if (nexora != null) nexora.close();
        LearningController learning = activeLearningController;
        activeLearningController = null;
        if (learning != null) learning.close();
    }

    private void closeModerationController() {
        ModerationController moderation = activeModerationController;
        activeModerationController = null;
        moderationService = null;
        ReportDialog.install(null);
        if (moderation != null) moderation.close();
    }

    /** Hiện/ẩn Moderator Center theo quyền hiện tại; lấy số báo cáo đang mở cho huy hiệu. */
    private void updateModerationAccess() {
        if (mainFrame == null) return;
        ModerationController moderation = activeModerationController;
        boolean visible = moderation != null && ModerationController.canOpen(moderationService);
        mainFrame.setModerationMenuVisible(visible);
        if (visible) {
            moderation.onPermissionsChanged();
            moderation.loadQueueCount();
        } else {
            mainFrame.setModerationQueueCount(0);
        }
    }

    private void closeDocumentControllers() {
        DocumentLibraryController library = activeDocumentController;
        DocumentLibraryController groupLibrary = activeGroupDocumentController;
        DocumentStatsController stats = activeDocumentStatsController;
        activeDocumentController = null;
        activeGroupDocumentController = null;
        activeDocumentStatsController = null;
        if (library != null) library.close();
        if (groupLibrary != null) groupLibrary.close();
        if (stats != null) stats.close();
    }

    private void startSessionServices() {
        tcpClient.addServerEventListener(ServerEventType.PERMISSIONS_CHANGED, event -> {
            AccessDTO access = event.getData() == null || event.getData().isBlank()
                    ? null : JsonUtils.fromJson(event.getData(), AccessDTO.class);
            if (access != null) SwingUtilities.invokeLater(() -> applyPermissionsChanged(access));
        });
        tcpClient.addServerEventListener(ServerEventType.SESSION_REVOKED, event -> {
            String reason = event.getData() == null || event.getData().isBlank()
                    ? null : JsonUtils.fromJson(event.getData(), String.class);
            SwingUtilities.invokeLater(() -> endSession(
                    reason == null || reason.isBlank() ? "Phiên đăng nhập đã bị thu hồi." : reason));
        });
        connectionMonitor = new ConnectionMonitor(tcpClient, CurrentUser::getToken,
                new ConnectionMonitor.Listener() {
                    @Override
                    public void onDisconnected() {
                        SwingUtilities.invokeLater(() -> setConnectionTitle(false));
                    }

                    @Override
                    public void onReconnected(AuthResponseDTO session) {
                        SwingUtilities.invokeLater(() -> {
                            if (mainFrame == null) return;
                            if (session != null && session.getUser() != null) {
                                CurrentUser.setSession(session);
                                postService.setAuthToken(session.getToken());
                                commentService.setAuthToken(session.getToken());
                            }
                            setConnectionTitle(true);
                            mainController.reloadAfterReconnect();
                            messageController.resyncAfterReconnect();
                        });
                    }

                    @Override
                    public void onSessionExpired(String message) {
                        SwingUtilities.invokeLater(() -> endSession(message));
                    }
                });
        connectionMonitor.start();
    }

    private void setConnectionTitle(boolean connected) {
        if (mainFrame == null) return;
        String title = mainFrame.getTitle().replace(DISCONNECTED_TITLE, "");
        mainFrame.setTitle(connected ? title : title + DISCONNECTED_TITLE);
    }

    
    private void logout() {
        String token = CurrentUser.getToken();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                try {
                    if (tcpClient.isConnected()) tcpClient.sendRequest(new Request<>(ActionType.LOGOUT, token, ""));
                } catch (IOException | RuntimeException exception) {
                    System.err.println("Không gửi được yêu cầu đăng xuất: " + exception.getMessage());
                }
                return null;
            }

            @Override
            protected void done() {
                endSession(null);
            }
        }.execute();
    }

    
    /** Server báo quyền thay đổi (gán/thu hồi vai trò, sửa vai trò): cập nhật giao diện ngay. */
    private void applyPermissionsChanged(AccessDTO access) {
        if (mainFrame == null || !CurrentUser.isLoggedIn()) return;
        if (access.getUserId() > 0 && access.getUserId() != CurrentUser.getUserId()) return;
        boolean couldModerate = CurrentUser.canModerateContent();
        CurrentUser.setAccess(access);
        if (couldModerate != CurrentUser.canModerateContent()) mainFrame.refreshPostPermissions();
        mainFrame.refreshCurrentUser();
        mainFrame.refreshRestrictionBanner();
        updateModerationAccess();
        String reason = access.getReason() == null || access.getReason().isBlank()
                ? "Quyền của tài khoản đã được cập nhật." : access.getReason();
        JOptionPane pane = new JOptionPane(reason + "\nVai trò hiện tại: " + CurrentUser.rolesText(),
                JOptionPane.INFORMATION_MESSAGE);
        JDialog dialog = pane.createDialog(mainFrame, "Quyền đã thay đổi");
        dialog.setModal(false);
        dialog.setVisible(true);
    }

    private void endSession(String message) {
        if (mainFrame == null) return;
        if (connectionMonitor != null) {
            connectionMonitor.close();
            connectionMonitor = null;
        }
        tcpClient.removeAllServerEventListeners();
        if (activeGroupCallController != null) {
            activeGroupCallController.close();
            activeGroupCallController = null;
        }
        if (activeStudyGroupController != null) {
            activeStudyGroupController.close();
            activeStudyGroupController = null;
        }
        closeDocumentControllers();
        closeModerationController();
        closeNexoraController();
        if (activeCallController != null) {
            activeCallController.close();
            activeCallController = null;
        }
        MainFrame closingFrame = mainFrame;
        mainFrame = null;
        mainController = null;
        messageController = null;
        closingFrame.dispose();
        CurrentUser.setSession(null);
        showLogin();
        if (message != null && loginFrame != null) loginFrame.showError(message);
    }

    private void openComments(PostDTO post) {
        if (post == null || post.getId() <= 0) {
            mainFrame.showError("Không thể mở bình luận của bài viết này.");
            return;
        }

        String postTitle = post.getTitle() == null
                || post.getTitle().isBlank()
                ? "Bài viết"
                : post.getTitle().trim();

        CommentDialog dialog = new CommentDialog(
                mainFrame,
                postTitle
        );

        mainController.setActiveCommentDialog(post.getId(), dialog);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                mainController.clearActiveCommentDialog(dialog);
            }

            @Override
            public void windowClosed(WindowEvent event) {
                mainController.clearActiveCommentDialog(dialog);
            }
        });

        dialog.addSendListener(
                event -> submitComment(dialog, post.getId())
        );

        reloadComments(dialog, post.getId());
        dialog.setVisible(true);
    }

    private void submitComment(
            CommentDialog dialog,
            long postId
    ) {
        String content = dialog.getCommentContent();

        if (content.isBlank()) {
            dialog.showError(
                    "Vui lòng nhập nội dung bình luận"
            );
            return;
        }

        dialog.setLoading(true);
        dialog.showStatus("Đang gửi bình luận...");

        CreateCommentDTO createCommentDTO =
                new CreateCommentDTO(
                        postId,
                        content,
                        dialog.getReplyParentId()
                );

        mainController.createComment(
                createCommentDTO,
                createdComment -> {
                    if (dialog.isDisplayable()) {
                        dialog.setLoading(false);
                        dialog.clearInput();
                        dialog.clearReplyTarget();
                        dialog.addOrUpdateComment(createdComment);
                        reloadComments(dialog, postId);
                    }
                },
                message -> {
                    if (dialog.isDisplayable()) {
                        dialog.setLoading(false);
                        dialog.showError(message);
                    }
                }
        );
    }

    private void reloadComments(
            CommentDialog dialog,
            long postId
    ) {
        dialog.showStatus("Đang tải bình luận...");

        mainController.loadComments(
                postId,
                comments -> {
                    if (!dialog.isDisplayable()) {
                        return;
                    }

                    dialog.displayComments(comments);
                    mainFrame.updatePostCommentCount(
                            postId,
                            comments.size()
                    );
                    dialog.showStatus(
                            comments.isEmpty()
                                    ? "Chưa có bình luận."
                                    : comments.size() + " bình luận"
                    );
                },
                message -> {
                    if (dialog.isDisplayable()) {
                        dialog.showError(message);
                    }
                }
        );
    }

    private String getCauseMessage(Exception exception) {
        Throwable cause = exception;

        while (cause.getCause() != null
                && cause.getCause() != cause) {
            cause = cause.getCause();
        }

        String message = cause.getMessage();

        if (message == null || message.isBlank()) {
            return cause.getClass().getSimpleName();
        }

        return message;
    }
}
