package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static java.util.UUID.randomUUID;

/**
 * Trang Nexora AI.
 *
 * <p>Có hai chế độ: với Server hỗ trợ {@code AI_CONVERSATIONS}, lịch sử hội thoại được lưu và tải từ Server
 * ({@link #enableServerHistory(ServerActions)}); với Server cũ, panel giữ luồng hỏi đáp cũ và lịch sử chỉ nằm
 * trong phiên làm việc này.
 */
public class AiAsianPanel extends JPanel {
    private static final Color BG = MainTheme.BACKGROUND;
    private static final Color TINT = MainTheme.MINT;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    static final String LEGACY_NOTICE = "Bản xem trước - Chưa lưu vào MySQL";
    static final String SERVER_NOTICE = "Lịch sử trò chuyện được lưu trên Server";

    private final List<DraftConversation> drafts = new ArrayList<>();
    private final JPanel historyList = new JPanel();
    /** Trạng thái trống của danh sách lịch sử (cột hẹp nên thu gọn chữ). */
    private final StateView historyState = new StateView();
    private final JPanel chatCard = new JPanel(new CardLayout());
    private final JTextField search = new JTextField();
    private final JLabel chatTitle = new JLabel("NEXORA AI");
    private final JLabel chatSubtitle = new JLabel(" ");
    private final JLabel notice = new JLabel(LEGACY_NOTICE);

    private final AiChatPanel chatPanel = new AiChatPanel(this::sendDraft);
    private final AiWelcomePanel welcomePanel = new AiWelcomePanel(chatPanel::setPrompt);

    private DraftConversation active;
    private PostAttachmentDTO selectedDocument;
    /** Nguồn đang chọn cho cuộc hội thoại mới ở chế độ lưu trên Server (bài viết hoặc thư viện). */
    private ContextSource selectedSource;

    /** Chế độ lịch sử lưu ở Server. */
    private ServerActions serverActions;
    private java.util.function.BiConsumer<AiConversationDTO, String> learningHandler;
    /** Trạng thái hàng đợi mới nhất của từng câu trả lời đang chờ (theo sự kiện AI_JOB_UPDATED). */
    private final Map<Long, String> jobProgress = new HashMap<>();
    /** Mã các job đã có sự kiện kết thúc (giữ {@link #FINISHED_JOBS_KEPT} mã gần nhất), để nhận ra phản hồi chờ đến muộn. */
    private final Set<Long> finishedJobs = new LinkedHashSet<>();
    private static final int FINISHED_JOBS_KEPT = 200;
    private final AiMessageView.Actions messageActions = new AiMessageView.Actions() {
        @Override
        public void cancel(AiMessageDTO message) {
            if (serverActions != null) serverActions.cancel(message);
        }

        @Override
        public void retry(AiMessageDTO message) {
            if (serverActions != null) serverActions.retry(message);
        }

        @Override
        public String progress(AiMessageDTO message) {
            return jobProgress.get(message.getId());
        }
    };
    private final List<AiConversationDTO> conversations = new ArrayList<>();
    private AiConversationDTO activeServer;
    private final Timer searchDebounce = new Timer(300, event -> {
        if (serverActions != null) serverActions.search(search.getText().trim());
    });

    @FunctionalInterface
    public interface AiPdfUploader {
        CompletableFuture<Long> upload(File file);
    }

    public interface QuestionSender {
        void send(String conversationId, String question, Long attachmentId, String sourceType);
    }

    /** Thao tác trên lịch sử lưu ở Server; controller thực hiện ở luồng nền rồi gọi lại panel. */
    public interface ServerActions extends AiMessageView.Actions {
        void search(String query);

        void open(long conversationId);

        void rename(long conversationId, String title);

        void delete(long conversationId);

        void send(Long conversationId, String question, File file, ContextSource source);
    }

    /**
     * Nguồn tài liệu gắn với câu hỏi đầu tiên của cuộc hội thoại mới: tệp đính kèm bài viết
     * ({@code post_attachment}) hoặc tài liệu thư viện ({@code document}). Server kiểm tra lại quyền xem.
     */
    public record ContextSource(String type, long id, String name) {
        public static ContextSource of(PostAttachmentDTO attachment) {
            return new ContextSource(AiCommandDTO.SOURCE_POST_ATTACHMENT,
                    attachment.getId(), attachment.getOriginalName());
        }
    }

    private QuestionSender questionSender;
    private AiPdfUploader aiPdfUploader;

    public void setAiPdfUploader(AiPdfUploader uploader) {
        this.aiPdfUploader = uploader;
    }

    public void setQuestionSender(QuestionSender sender) {
        this.questionSender = sender;
    }

    public AiAsianPanel() {
        setLayout(new BorderLayout());
        setBackground(BG);
        setBorder(new EmptyBorder(8, 12, 12, 12));
        searchDebounce.setRepeats(false);
        createUi();
        showWelcome();
    }

    private void createUi() {
        MainTheme.RoundedPanel sidebar = new MainTheme.RoundedPanel(18);
        sidebar.setLayout(new BorderLayout(0, 12));
        sidebar.setBackground(MainTheme.SURFACE);
        sidebar.setPreferredSize(new Dimension(285, 0));
        sidebar.setBorder(new EmptyBorder(15, 13, 15, 13));

        JButton newChat = actionButton("Chat mới", true);
        newChat.setIcon(MainTheme.svgIcon(MainTheme.IconType.EDIT, 20, MainTheme.ON_PRIMARY));
        newChat.setIconTextGap(10);
        newChat.setAlignmentX(Component.LEFT_ALIGNMENT);
        newChat.addActionListener(e -> newChat());

        JPanel sidebarTop = vertical();
        sidebarTop.add(newChat);
        sidebarTop.add(Box.createVerticalStrut(14));

        search.setFont(MainTheme.font(Font.PLAIN, 13));
        search.setAlignmentX(Component.LEFT_ALIGNMENT);
        search.setPreferredSize(new Dimension(200, 46));
        search.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        search.putClientProperty("JTextField.placeholderText", "Tìm cuộc trò chuyện...");
        search.putClientProperty("JTextField.leadingIcon",
                MainTheme.svgIcon(MainTheme.IconType.SEARCH, 18, MainTheme.MUTED));
        search.putClientProperty("JTextField.showClearButton", true);
        search.putClientProperty("FlatLaf.style", "arc: 22; focusWidth: 1; innerFocusWidth: 0");
        sidebarTop.add(search);
        sidebarTop.add(Box.createVerticalStrut(18));

        JLabel history = new JLabel("Lịch sử trò chuyện");
        history.setFont(MainTheme.font(Font.BOLD, 15));
        history.setForeground(MainTheme.NAVY);
        sidebarTop.add(history);
        sidebar.add(sidebarTop, BorderLayout.NORTH);

        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                searchChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                searchChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                searchChanged();
            }
        });
        historyList.setLayout(new BoxLayout(historyList, BoxLayout.Y_AXIS));
        historyList.setBackground(MainTheme.SURFACE);
        historyState.setTextWidth(180);
        historyState.setAlignmentX(Component.LEFT_ALIGNMENT);

        JScrollPane historyScroll = new JScrollPane(historyList);
        historyScroll.setBorder(null);
        historyScroll.getViewport().setBackground(MainTheme.SURFACE);
        historyScroll.getVerticalScrollBar().setUnitIncrement(16);
        sidebar.add(historyScroll, BorderLayout.CENTER);

        notice.setFont(MainTheme.font(Font.PLAIN, 11));
        notice.setForeground(MainTheme.MUTED);
        sidebar.add(notice, BorderLayout.SOUTH);

        MainTheme.RoundedPanel right = new MainTheme.RoundedPanel(18);
        right.setLayout(new BorderLayout());
        right.setBackground(MainTheme.SURFACE);
        right.setBorder(new EmptyBorder(4, 4, 4, 4));

        JPanel chatHeader = new JPanel(new BorderLayout(12, 0));
        chatHeader.setBackground(MainTheme.SURFACE);
        JLabel logo = new JLabel(MainTheme.svgIcon(MainTheme.IconType.GRADUATION_CAP, 36, MainTheme.TEAL));

        JPanel titleGroup = new JPanel();
        titleGroup.setOpaque(false);
        titleGroup.setLayout(new BoxLayout(titleGroup, BoxLayout.Y_AXIS));
        JPanel titleLine = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        titleLine.setOpaque(false);
        titleLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        chatTitle.setFont(MainTheme.font(Font.BOLD, 24));
        chatTitle.setForeground(MainTheme.NAVY);
        JLabel beta = new JLabel("BETA");
        beta.setFont(MainTheme.font(Font.BOLD, 12));
        beta.setForeground(MainTheme.TEAL_DARK);
        titleLine.add(chatTitle);
        titleLine.add(beta);
        titleGroup.add(titleLine);
        titleGroup.add(Box.createVerticalStrut(4));
        chatSubtitle.setFont(MainTheme.font(Font.PLAIN, 12));
        chatSubtitle.setForeground(MainTheme.MUTED);
        chatSubtitle.setBorder(new EmptyBorder(0, 10, 0, 0));
        chatSubtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleGroup.add(chatSubtitle);
        chatHeader.add(logo, BorderLayout.WEST);
        chatHeader.add(titleGroup, BorderLayout.CENTER);
        chatHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, MainTheme.DIVIDER),
                new EmptyBorder(10, 12, 10, 12)));
        right.add(chatHeader, BorderLayout.NORTH);

        chatCard.add(welcomePanel, "welcome");
        chatCard.add(chatPanel, "messages");
        right.add(chatCard, BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout(12, 0));
        body.setOpaque(false);
        JPanel sidebarWrapper = new JPanel(new BorderLayout());
        sidebarWrapper.setOpaque(false);
        sidebarWrapper.setBorder(new EmptyBorder(0, 10, 0, 0));
        sidebarWrapper.add(sidebar, BorderLayout.CENTER);
        body.add(sidebarWrapper, BorderLayout.WEST);
        body.add(right, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);

        redrawHistory();
    }

    // ---------------------------------------------------------------- chế độ lịch sử lưu ở Server

    /** Bật lịch sử lưu ở Server. Gọi trên EDT, trước khi người dùng gửi câu hỏi. */
    public void enableServerHistory(ServerActions actions) {
        serverActions = actions;
        drafts.clear();
        active = null;
        chatPanel.setSingleFile(true);
        notice.setText(SERVER_NOTICE);
        redrawHistory();
    }

    public boolean isServerMode() {
        return serverActions != null;
    }

    public void showConversations(List<AiConversationDTO> list) {
        conversations.clear();
        if (list != null) conversations.addAll(list);
        redrawHistory();
    }

    List<AiConversationDTO> getConversations() {
        return List.copyOf(conversations);
    }

    public AiConversationDTO getActiveServerConversation() {
        return activeServer;
    }

    AiChatPanel chatPanel() {
        return chatPanel;
    }

    JLabel subtitleLabel() {
        return chatSubtitle;
    }

    JLabel noticeLabel() {
        return notice;
    }

    JTextField searchField() {
        return search;
    }

    /** Hiện nội dung một cuộc hội thoại tải từ Server. */
    public void showServerConversation(AiConversationDTO conversation) {
        if (conversation == null) return;
        if (conversation.getMessages() == null) conversation.setMessages(new ArrayList<>());
        activeServer = conversation;
        selectedDocument = null;
        selectedSource = null;
        upsertConversation(conversation, false);
        renderServer(true, -1);
        redrawHistory();
    }

    /** Cập nhật từ sự kiện AI_JOB_UPDATED hoặc kết quả gửi/tạo lại/hủy. */
    public void applyJobEvent(AiJobEventDTO event) {
        if (event == null) return;
        // Phản hồi QUEUED/RUNNING có thể đến sau sự kiện kết thúc của cùng job (ví dụ job lỗi ngay khi n8n đang bị ngắt
        // mạch). Bỏ trạng thái chờ cũ đó, nếu không câu trả lời kẹt ở "đang chờ" và nút gửi bị khóa.
        boolean stale = staleProgress(event);
        if (event.getMessage() != null && event.getStatus() != null && !stale) {
            if (AiJobEventDTO.QUEUED.equals(event.getStatus()) || AiJobEventDTO.RUNNING.equals(event.getStatus())) {
                jobProgress.put(event.getMessage().getId(), event.getStatus());
            } else {
                jobProgress.remove(event.getMessage().getId());
            }
        }
        AiConversationDTO summary = event.getConversation();
        long conversationId = summary != null ? summary.getId()
                : event.getMessage() != null ? event.getMessage().getConversationId() : 0;
        if (summary != null) upsertConversation(summary, true);
        if (activeServer != null && activeServer.getId() == conversationId) {
            boolean bottom = chatPanel.isNearBottom();
            int oldValue = chatPanel.getScrollValue();
            if (summary != null) {
                activeServer.setTitle(summary.getTitle());
                activeServer.setContextName(summary.getContextName());
                activeServer.setContextType(summary.getContextType());
                activeServer.setContextId(summary.getContextId());
            }
            mergeMessage(event.getUserMessage());
            if (!stale) {
                mergeMessage(event.getMessage());
            } else if (!knownFinished(event.getMessage()) && serverActions != null) {
                // Sự kiện kết thúc đến khi cuộc hội thoại chưa mở: tải lại bản cuối từ Server thay vì hiện "đang chờ".
                serverActions.open(conversationId);
            }
            renderServer(bottom, bottom ? -1 : oldValue);
        }
        redrawHistory();
    }

    private boolean staleProgress(AiJobEventDTO event) {
        if (event.getJobId() <= 0 || event.getStatus() == null) return false;
        if (AiJobEventDTO.QUEUED.equals(event.getStatus()) || AiJobEventDTO.RUNNING.equals(event.getStatus())) {
            return finishedJobs.contains(event.getJobId());
        }
        finishedJobs.add(event.getJobId());
        if (finishedJobs.size() > FINISHED_JOBS_KEPT) {
            Iterator<Long> oldest = finishedJobs.iterator();
            oldest.next();
            oldest.remove();
        }
        return false;
    }

    private boolean knownFinished(AiMessageDTO message) {
        if (message == null || activeServer == null) return true;
        return activeServer.getMessages().stream()
                .anyMatch(known -> known.getId() == message.getId() && !known.isPending());
    }

    /** Câu hỏi đã được Server nhận: xóa ô nhập và mở cuộc hội thoại (mới tạo hoặc đang mở). */
    public void questionAccepted(AiJobEventDTO event) {
        chatPanel.clearInput();
        chatPanel.clearFiles();
        selectedDocument = null;
        selectedSource = null;
        if (event.getConversation() != null && (activeServer == null || activeServer.getId() != event.getConversation().getId())) {
            AiConversationDTO opened = event.getConversation();
            opened.setMessages(new ArrayList<>());
            activeServer = opened;
        }
        applyJobEvent(event);
        renderServer(true, -1);
    }

    /** Gửi thất bại: giữ nguyên câu hỏi để người dùng sửa và gửi lại. */
    public void questionRejected(String message) {
        updateSendState();
        showError(message);
    }

    public void conversationRemoved(long conversationId) {
        conversations.removeIf(conversation -> conversation.getId() == conversationId);
        if (activeServer != null && activeServer.getId() == conversationId) {
            activeServer = null;
            showWelcome();
        }
        redrawHistory();
    }

    public void showStatus(AiStatusDTO status) {
        if (status == null) return;
        if (status.getExtensions() != null && !status.getExtensions().isEmpty()) {
            chatPanel.setAllowedExtensions(status.getExtensions());
        }
        notice.setText(status.getDailyLimit() > 0
                ? "<html>" + SERVER_NOTICE + "<br>Hôm nay đã dùng " + status.getUsedToday() + "/" + status.getDailyLimit()
                + " lượt</html>"
                : SERVER_NOTICE);
        notice.setToolTipText(capabilities(status));
        if (AiStatusDTO.READY.equals(status.getState())) {
            chatSubtitle.setForeground(MainTheme.MUTED);
            chatSubtitle.setText(subtitleForContext());
        } else {
            chatSubtitle.setForeground(MainTheme.DANGER);
            chatSubtitle.setText(status.getMessage() == null ? "Nexora AI chưa sẵn sàng" : status.getMessage());
        }
    }

    public void showError(String message) {
        chatSubtitle.setForeground(MainTheme.DANGER);
        chatSubtitle.setText(message == null || message.isBlank() ? "Đã có lỗi xảy ra" : message);
    }

    public void clearError() {
        chatSubtitle.setForeground(MainTheme.MUTED);
        chatSubtitle.setText(subtitleForContext());
    }

    private static String capabilities(AiStatusDTO status) {
        List<String> parts = new ArrayList<>();
        if (status.getVisionAvailable() != null) {
            parts.add(status.getVisionAvailable() ? "Model đọc được ảnh (Vision)" : "Model không đọc trực tiếp ảnh");
        }
        if (status.getOcrAvailable() != null) {
            parts.add(status.getOcrAvailable() ? "Có OCR cho ảnh và tài liệu quét" : "Chưa có OCR");
        }
        if (status.getMaxAttachmentMb() > 0) parts.add("Tệp tối đa " + status.getMaxAttachmentMb() + " MB");
        return parts.isEmpty() ? null : "<html>" + String.join("<br>", parts) + "</html>";
    }

    private String subtitleForContext() {
        if (activeServer != null && activeServer.getContextName() != null) {
            return "Đang hỏi về: " + activeServer.getContextName();
        }
        if (selectedSource != null) return "Đang hỏi về: " + selectedSource.name();
        if (selectedDocument != null) return "Đang hỏi về: " + selectedDocument.getOriginalName();
        return " ";
    }

    private void upsertConversation(AiConversationDTO summary, boolean moveToTop) {
        int index = -1;
        for (int i = 0; i < conversations.size(); i++) {
            if (conversations.get(i).getId() == summary.getId()) {
                index = i;
                break;
            }
        }
        AiConversationDTO copy = new AiConversationDTO();
        copy.setId(summary.getId());
        copy.setTitle(summary.getTitle());
        copy.setMessageCount(summary.getMessageCount());
        copy.setLastPreview(summary.getLastPreview());
        copy.setContextType(summary.getContextType());
        copy.setContextId(summary.getContextId());
        copy.setContextName(summary.getContextName());
        copy.setCreatedAt(summary.getCreatedAt());
        copy.setUpdatedAt(summary.getUpdatedAt());
        if (index >= 0) {
            conversations.remove(index);
            conversations.add(moveToTop ? 0 : index, copy);
        } else {
            conversations.add(0, copy);
        }
    }

    private void mergeMessage(AiMessageDTO message) {
        if (message == null || activeServer == null) return;
        List<AiMessageDTO> messages = activeServer.getMessages();
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).getId() == message.getId()) {
                messages.set(i, message);
                return;
            }
        }
        messages.add(message);
        messages.sort((a, b) -> Long.compare(a.getId(), b.getId()));
    }

    private boolean activeHasPending() {
        return activeServer != null && activeServer.getMessages().stream().anyMatch(AiMessageDTO::isPending);
    }

    private void updateSendState() {
        chatPanel.setSendEnabled(!activeHasPending());
    }

    private void renderServer(boolean scrollBottom, int oldScrollValue) {
        if (activeServer == null) return;
        chatTitle.setText(activeServer.getContextName() == null ? "NEXORA AI"
                : "NEXORA AI - " + activeServer.getContextName());
        chatPanel.renderServerMessages(activeServer.getMessages(), messageActions, scrollBottom, oldScrollValue);
        updateSendState();
        clearError();
        ((CardLayout) chatCard.getLayout()).show(chatCard, "messages");
        chatCard.revalidate();
        chatCard.repaint();
    }

    private void sendToServer() {
        String question = chatPanel.getQuestion().trim();
        List<File> files = chatPanel.getSelectedFiles();
        if (question.isEmpty() && files.isEmpty()) return;
        if (files.size() > 1) {
            showError("Mỗi câu hỏi chỉ kèm được một tệp.");
            return;
        }
        if (activeHasPending()) {
            showError("Hãy chờ Nexora trả lời xong hoặc bấm Dừng.");
            return;
        }
        chatPanel.setSendEnabled(false);
        clearError();
        serverActions.send(activeServer == null ? null : activeServer.getId(), question,
                files.isEmpty() ? null : files.get(0), activeServer == null ? selectedSource : null);
    }

    private void searchChanged() {
        if (serverActions != null) searchDebounce.restart();
        else redrawHistory();
    }

    // ---------------------------------------------------------------- dùng chung

    private void newChat() {
        active = null;
        activeServer = null;
        selectedDocument = null;
        selectedSource = null;
        chatPanel.clearInput();
        chatPanel.clearFiles();
        chatPanel.setSendEnabled(true);
        showWelcome();
        redrawHistory();
        chatPanel.requestInputFocus();
    }

    private void showWelcome() {
        chatTitle.setText("NEXORA AI");
        chatSubtitle.setForeground(MainTheme.MUTED);
        chatSubtitle.setText(subtitleForContext());
        chatPanel.showWelcome(welcomePanel.getComposerHost());
        ((CardLayout) chatCard.getLayout()).show(chatCard, "welcome");
        chatCard.revalidate();
        chatCard.repaint();
    }

    private void sendDraft() {
        if (serverActions != null) {
            sendToServer();
            return;
        }
        String question = chatPanel.getQuestion().trim();
        List<File> files = chatPanel.getSelectedFiles();
        if (question.isEmpty() && files.isEmpty()) return;
        if (files.size() > 1) {
            JOptionPane.showMessageDialog(this, "Hiện tại vui lòng tải lên từng PDF một.");
            return;
        }
        if (active == null) {
            String title = !question.isEmpty()
                    ? (question.length() > 38 ? question.substring(0, 38) + "..." : question)
                    : files.get(0).getName();
            active = new DraftConversation(title, selectedDocument);
            drafts.add(0, active);
        }
        DraftConversation target = active;

        if (!files.isEmpty()) {
            if (aiPdfUploader == null) {
                addAssistantReply(target.localId, "Chưa cấu hình chức năng upload PDF.");
                return;
            }
            File file = files.get(0);
            chatPanel.clearFiles();
            target.messages.add(new AiChatPanel.AiEntry("Tải tài liệu: " + file.getName(), true,
                    System.currentTimeMillis()));
            showConversation(target);
            redrawHistory();
            aiPdfUploader.upload(file).whenComplete((attachmentId, error) -> SwingUtilities.invokeLater(() -> {
                if (error != null) {
                    addAssistantReply(target.localId, "Upload thất bại: " + error.getMessage());
                    return;
                }
                target.aiAttachmentId = attachmentId;
                addAssistantReply(target.localId, "Đã upload " + file.getName() + " (ID: " + attachmentId
                        + "). Chờ lập chỉ mục trước khi hỏi đáp.");
            }));
            return;
        }

        target.messages.add(new AiChatPanel.AiEntry(question, true, System.currentTimeMillis()));
        chatPanel.clearInput();
        showConversation(target);
        redrawHistory();
        if (questionSender == null) {
            addAssistantReply(target.localId, "NEXORA AI chưa được kết nối.");
            return;
        }
        Long attachmentId;
        String sourceType;
        if (target.aiAttachmentId != null) {
            attachmentId = target.aiAttachmentId;
            sourceType = "ai_attachment";
        } else {
            attachmentId = target.attachmentId;
            sourceType = attachmentId == null ? null : "post_attachment";
        }
        questionSender.send(target.localId, question, attachmentId, sourceType);
    }

    private void showConversation(DraftConversation draft) {
        renderConversation(draft, true, -1);
    }

    public String getActiveConversationLocalId() {
        return active == null ? null : active.localId;
    }

    public void addAssistantReply(String conversationLocalId, String reply) {
        if (conversationLocalId == null || reply == null || reply.isBlank()) return;
        SwingUtilities.invokeLater(() -> {
            DraftConversation target = null;
            for (DraftConversation draft : drafts) {
                if (draft.localId.equals(conversationLocalId)) {
                    target = draft;
                    break;
                }
            }
            if (target == null) return;
            boolean isVisible = target == active;
            boolean scrollBottom = isVisible && chatPanel.isNearBottom();
            int oldValue = isVisible ? chatPanel.getScrollValue() : -1;
            target.messages.add(new AiChatPanel.AiEntry(reply, false, System.currentTimeMillis()));
            if (isVisible) renderConversation(target, scrollBottom, oldValue);
            redrawHistory();
        });
    }

    private void renderConversation(DraftConversation draft, boolean scrollBottom, int oldScrollValue) {
        active = draft;
        selectedDocument = null;
        chatTitle.setText(draft.documentName == null ? "NEXORA AI" : "NEXORA AI - " + draft.documentName);
        chatPanel.renderMessages(draft.messages, scrollBottom, oldScrollValue);
        ((CardLayout) chatCard.getLayout()).show(chatCard, "messages");
        chatCard.revalidate();
        chatCard.repaint();
    }

    private void redrawHistory() {
        historyList.removeAll();
        if (serverActions != null) redrawServerHistory();
        else redrawDraftHistory();
        historyList.revalidate();
        historyList.repaint();
    }

    private void redrawServerHistory() {
        if (conversations.isEmpty()) {
            historyList.add(historyEmpty(search.getText().isBlank() ? "Chưa có cuộc trò chuyện"
                    : "Không tìm thấy cuộc trò chuyện"));
            return;
        }
        for (AiConversationDTO conversation : conversations) {
            boolean selected = activeServer != null && activeServer.getId() == conversation.getId();
            JPanel row = new JPanel(new BorderLayout(2, 0));
            row.setOpaque(false);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));

            String when = when(conversation.getUpdatedAt());
            String detail = conversation.getContextName() != null
                    ? when + " · " + conversation.getContextName() : when;
            JButton item = historyButton(conversation.getTitle(), detail, selected);
            item.setToolTipText(conversation.getLastPreview());
            item.addActionListener(e -> {
                if (activeServer == null || activeServer.getId() != conversation.getId()) {
                    serverActions.open(conversation.getId());
                }
            });
            row.add(item, BorderLayout.CENTER);

            JButton more = MainTheme.iconButton(MainTheme.IconType.MORE, 16, MainTheme.MUTED, "Tùy chọn");
            more.getAccessibleContext().setAccessibleName("Tùy chọn cho " + conversation.getTitle());
            more.addActionListener(e -> conversationMenu(conversation).show(more, 0, more.getHeight()));
            row.add(more, BorderLayout.EAST);
            historyList.add(row);
            historyList.add(Box.createVerticalStrut(4));
        }
    }

    JPopupMenu conversationMenu(AiConversationDTO conversation) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem rename = new JMenuItem("Đổi tên");
        rename.addActionListener(e -> {
            Object value = JOptionPane.showInputDialog(this, "Tên cuộc trò chuyện:", "Đổi tên",
                    JOptionPane.PLAIN_MESSAGE, null, null, conversation.getTitle());
            if (value != null && !value.toString().isBlank() && !value.toString().equals(conversation.getTitle())) {
                serverActions.rename(conversation.getId(), value.toString().trim());
            }
        });
        JMenuItem delete = new JMenuItem("Xóa");
        delete.setForeground(MainTheme.DANGER);
        delete.addActionListener(e -> {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Xóa cuộc trò chuyện \"" + conversation.getTitle() + "\"? Toàn bộ tin nhắn sẽ bị xóa và không khôi phục được.",
                    "Xóa cuộc trò chuyện", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer == JOptionPane.OK_OPTION) serverActions.delete(conversation.getId());
        });
        menu.add(rename);
        if (learningHandler != null) {
            JMenuItem cards = new JMenuItem("Tạo thẻ ghi nhớ từ cuộc trò chuyện");
            cards.addActionListener(e -> learningHandler.accept(conversation,
                    com.studyconnect.common.dto.LearningCommandDTO.KIND_FLASHCARD));
            JMenuItem quiz = new JMenuItem("Tạo đề trắc nghiệm từ cuộc trò chuyện");
            quiz.addActionListener(e -> learningHandler.accept(conversation,
                    com.studyconnect.common.dto.LearningCommandDTO.KIND_QUIZ));
            menu.add(cards);
            menu.add(quiz);
        }
        menu.add(delete);
        return menu;
    }

    /** Thêm mục tạo thẻ/đề từ cuộc trò chuyện vào menu lịch sử (null = ẩn khi Server chưa có tính năng học tập). */
    public void setLearningHandler(java.util.function.BiConsumer<AiConversationDTO, String> handler) {
        learningHandler = handler;
    }

    private void redrawDraftHistory() {
        String filter = search.getText().trim().toLowerCase(Locale.ROOT);
        if (drafts.isEmpty()) historyList.add(historyEmpty("Chưa có cuộc trò chuyện"));
        for (DraftConversation draft : drafts) {
            if (!draft.title.toLowerCase(Locale.ROOT).contains(filter)) continue;
            JButton item = historyButton(draft.title, draft.time, draft == active);
            item.addActionListener(e -> {
                showConversation(draft);
                redrawHistory();
            });
            historyList.add(item);
            historyList.add(Box.createVerticalStrut(4));
        }
    }

    /** Trạng thái trống gọn ở đầu danh sách lịch sử (không giãn hết chiều cao cột). */
    private StateView historyEmpty(String title) {
        historyState.showEmpty(title, null);
        historyState.setMaximumSize(new Dimension(Integer.MAX_VALUE, historyState.getPreferredSize().height));
        return historyState;
    }

    StateView historyState() {
        return historyState;
    }

    private static JButton historyButton(String title, String detail, boolean selected) {
        JButton item = new JButton("<html><b>" + escapeHtml(title) + "</b><br><small>" + escapeHtml(detail)
                + "</small></html>");
        item.setHorizontalAlignment(SwingConstants.LEFT);
        item.setFont(MainTheme.font(Font.PLAIN, 12));
        item.setForeground(MainTheme.NAVY);
        item.setBackground(selected ? TINT : MainTheme.SURFACE);
        item.setFocusPainted(false);
        item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        item.putClientProperty("FlatLaf.style", "arc: 30; borderWidth: 0; focusWidth: 0; innerFocusWidth: 0");
        item.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
        item.setAlignmentX(Component.LEFT_ALIGNMENT);
        return item;
    }

    private static String when(long epochMillis) {
        if (epochMillis <= 0) return "";
        LocalDateTime time = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime();
        return time.toLocalDate().equals(LocalDate.now()) ? time.format(HOUR) : time.format(DAY);
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static JPanel vertical() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    private static JButton actionButton(String caption, boolean primary) {
        JButton button = new JButton(caption);
        button.setFont(MainTheme.font(Font.BOLD, 15));
        button.setForeground(primary ? MainTheme.ON_PRIMARY : MainTheme.NAVY);
        button.setBackground(primary ? MainTheme.TEAL : MainTheme.SURFACE);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.putClientProperty("JButton.buttonType", "roundRect");
        button.putClientProperty("FlatLaf.style", "arc: 22; borderWidth: 0; focusWidth: 0");
        button.setPreferredSize(new Dimension(200, 46));
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        return button;
    }

    private static final class DraftConversation {
        Long aiAttachmentId;
        final String localId = randomUUID().toString();
        final String title;
        final String time = LocalDateTime.now().format(HOUR);
        final Long attachmentId;
        final String documentName;
        final List<AiChatPanel.AiEntry> messages = new ArrayList<>();

        DraftConversation(String title, PostAttachmentDTO attachmentDTO) {
            this.title = title;
            this.attachmentId = attachmentDTO == null ? null : attachmentDTO.getId();
            this.documentName = attachmentDTO == null ? null : attachmentDTO.getOriginalName();
        }
    }

    public void openDocumentChat(PostAttachmentDTO attachment) {
        if (attachment == null || attachment.getId() <= 0) return;
        newChat();
        selectedDocument = attachment;
        if (serverActions != null) selectedSource = ContextSource.of(attachment);
        chatTitle.setText("NEXORA AI - " + attachment.getOriginalName());
        chatSubtitle.setText(subtitleForContext());
    }

    /**
     * Cuộc hội thoại mới về một tài liệu thư viện. Chỉ có ở chế độ lưu trên Server (luồng cũ không đọc được thư viện);
     * trả về false nếu không mở được.
     */
    public boolean openLibraryDocumentChat(long documentId, String title) {
        if (serverActions == null || documentId <= 0) return false;
        newChat();
        String name = title == null || title.isBlank() ? "Tài liệu #" + documentId : title.strip();
        selectedSource = new ContextSource(AiCommandDTO.SOURCE_DOCUMENT, documentId, name);
        chatTitle.setText("NEXORA AI - " + name);
        chatSubtitle.setText(subtitleForContext());
        return true;
    }
}
