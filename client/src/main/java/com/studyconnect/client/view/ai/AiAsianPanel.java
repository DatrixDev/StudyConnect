package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.PostAttachmentDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

import static java.util.UUID.randomUUID;

public class AiAsianPanel extends JPanel {
    private static final Color BG = MainTheme.BACKGROUND;
    private static final Color TINT = MainTheme.MINT;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private final List<DraftConversation> drafts = new ArrayList<>();
    private JPanel historyList = new JPanel();
    private JPanel chatCard = new JPanel(new CardLayout());

    private final JTextField search = new JTextField();

    private final JLabel chatTitle = new JLabel("NEXORA AI");



    private final AiChatPanel chatPanel = new AiChatPanel(this::sendDraft);
    private final AiWelcomePanel welcomePanel = new AiWelcomePanel(chatPanel::setPrompt);

    private DraftConversation active;
    private PostAttachmentDTO selectedDocument;

    @FunctionalInterface
    public interface AiPdfUploader {
        CompletableFuture<Long> upload (File file);
    }
    public interface  QuestionSender{
        void send(
                String conversationId,
                String question,
                Long attachmentId,
                String sourceType
        );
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


        createUi();
        showWelcome();
    }

    private void createUi() {

        MainTheme.RoundedPanel sidebar = new MainTheme.RoundedPanel(18);
        sidebar.setLayout(new BorderLayout(0, 12));
        sidebar.setBackground(Color.WHITE);
        sidebar.setPreferredSize(new Dimension(285, 0));

        sidebar.setBorder(new EmptyBorder(15, 13, 15, 13));
        JButton newChat = actionButton("Chat mới", true);

        newChat.setIcon(MainTheme.svgIcon(
                MainTheme.IconType.EDIT, 20, Color.WHITE
        ));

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

        search.putClientProperty(
                "JTextField.placeholderText",
                "Tìm cuộc trò chuyện..."
        );

        search.putClientProperty(
                "JTextField.leadingIcon",
                MainTheme.svgIcon(
                        MainTheme.IconType.SEARCH,
                        18,
                        MainTheme.MUTED
                )
        );

        search.putClientProperty(
                "JTextField.showClearButton", true
        );

        search.putClientProperty(
                "FlatLaf.style",
                "arc: 22; focusWidth: 1; innerFocusWidth: 0"
        );
        sidebarTop.add(search);
        sidebarTop.add(Box.createVerticalStrut(18));

        JLabel history = new JLabel("Lịch sử trò chuyện");
        history.setFont(MainTheme.font(Font.BOLD, 15));
        history.setForeground(MainTheme.NAVY);

        sidebarTop.add(history);
        sidebar.add(sidebarTop, BorderLayout.NORTH);

        search.getDocument().addDocumentListener(
                new DocumentListener() {
                    @Override
                    public void insertUpdate(DocumentEvent e) {
                        redrawHistory();
                    }


                    @Override
                    public void removeUpdate(DocumentEvent e) {
                        redrawHistory();
                    }

                    @Override
                    public void changedUpdate(DocumentEvent e) {
                        redrawHistory();
                    }
                }
        );
        historyList.setLayout(
                new BoxLayout(historyList, BoxLayout.Y_AXIS)
        );
        historyList.setBackground(Color.WHITE);

        JScrollPane historyScroll =
                new JScrollPane(historyList);

        historyScroll.setBorder(null);
        historyScroll.getViewport().setBackground(Color.WHITE);
        historyScroll.getVerticalScrollBar().setUnitIncrement(16);

        sidebar.add(historyScroll, BorderLayout.CENTER);

        JLabel notice = new JLabel(
                "Bản xem trước - Chưa lưu vào MySQL"
        );
        notice.setFont(MainTheme.font(Font.PLAIN, 11));
        notice.setForeground(MainTheme.MUTED);

        sidebar.add(notice, BorderLayout.SOUTH);


        MainTheme.RoundedPanel right = new MainTheme.RoundedPanel(18);
        right.setLayout(new BorderLayout());
        right.setBackground(Color.WHITE);
        right.setBorder(new EmptyBorder(4, 4, 4, 4));




        JPanel chatHeader = new JPanel(new BorderLayout(12, 0));
        chatHeader.setBackground(Color.WHITE);
        chatHeader.setBorder(new EmptyBorder(10, 12, 10, 12));

        JLabel logo = new JLabel(
                MainTheme.svgIcon(
                        MainTheme.IconType.GRADUATION_CAP,
                        36,
                        MainTheme.TEAL
                )
        );

        JPanel titleGroup = new JPanel();
        titleGroup.setOpaque(false);
        titleGroup.setLayout(new BoxLayout(titleGroup, BoxLayout.Y_AXIS));

        JPanel titleLine = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 10, 0)
        );
        titleLine.setOpaque(false);

        chatTitle.setFont(MainTheme.font(Font.BOLD, 24));
        chatTitle.setForeground(MainTheme.NAVY);

        JLabel beta = new JLabel("BETA");
        beta.setFont(MainTheme.font(Font.BOLD, 12));
        beta.setForeground(MainTheme.TEAL_DARK);

        titleLine.add(chatTitle);
        titleLine.add(beta);
        titleGroup.add(titleLine);
        titleGroup.add(Box.createVerticalStrut(4));
        chatHeader.add(logo, BorderLayout.WEST);
        chatHeader.add(titleGroup, BorderLayout.CENTER);
        chatHeader.setBorder(
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(
                                0, 0, 1, 0,
                                new Color(220, 230, 235)
                        ),
                        new EmptyBorder(10, 12, 10, 12)
                )
        );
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


    private void newChat() {
        active = null;
        selectedDocument = null;

        chatPanel.clearInput();
        chatPanel.clearFiles();
        showWelcome();
        redrawHistory();
        chatPanel.requestInputFocus();
    }

    private void showWelcome() {
        chatTitle.setText("NEXORA AI");
        chatPanel.showWelcome(welcomePanel.getComposerHost());
        ((CardLayout) chatCard.getLayout()).show(chatCard, "welcome");
        chatCard.revalidate();
        chatCard.repaint();
    }


    private void sendDraft() {
        String question = chatPanel.getQuestion().trim();
        List<File> files = chatPanel.getSelectedFiles();

        if (question.isEmpty() && files.isEmpty()) {
            return;
        }

        if (files.size() > 1) {
            JOptionPane.showMessageDialog(
                    this,
                    "Hiện tại vui lòng tải lên từng PDF một."
            );
            return;
        }

        if (active == null) {
            String title;

            if (!question.isEmpty()) {
                title = question.length() > 38
                        ? question.substring(0, 38) + "..."
                        : question;
            } else {
                title = files.get(0).getName();
            }

            active = new DraftConversation(title, selectedDocument);
            drafts.add(0, active);
        }

        DraftConversation target = active;

        if (!files.isEmpty()) {
            if (aiPdfUploader == null) {
                addAssistantReply(
                        target.localId,
                        "Chưa cấu hình chức năng upload PDF."
                );
                return;
            }

            File file = files.get(0);

            // Giữ lại câu hỏi nếu người dùng nhập cùng file
            chatPanel.clearFiles();

            target.messages.add(
                    new AiChatPanel.AiEntry(
                            "Tải tài liệu: " + file.getName(),
                            true,
                            System.currentTimeMillis()
                    )
            );

            showConversation(target);
            redrawHistory();

            aiPdfUploader.upload(file).whenComplete(
                    (attachmentId, error) ->
                            SwingUtilities.invokeLater(() -> {
                                if (error != null) {
                                    addAssistantReply(
                                            target.localId,
                                            "Upload thất bại: "
                                                    + error.getMessage()
                                    );
                                    return;
                                }

                                target.aiAttachmentId = attachmentId;

                                addAssistantReply(
                                        target.localId,
                                        "Đã upload " + file.getName()
                                                + " (ID: " + attachmentId
                                                + "). Chờ lập chỉ mục "
                                                + "trước khi hỏi đáp."
                                );
                            })
            );

            return;
        }

        target.messages.add(
                new AiChatPanel.AiEntry(
                        question,
                        true,
                        System.currentTimeMillis()
                )
        );

        chatPanel.clearInput();
        showConversation(target);
        redrawHistory();

        if (questionSender == null) {
            addAssistantReply(
                    target.localId,
                    "NEXORA AI chưa được kết nối."
            );
            return;
        }

        Long attachmentId;
        String sourceType;

        if (target.aiAttachmentId != null) {
            attachmentId = target.aiAttachmentId;
            sourceType = "ai_attachment";
        } else {
            attachmentId = target.attachmentId;
            sourceType = attachmentId == null
                    ? null
                    : "post_attachment";
        }

        questionSender.send(
                target.localId,
                question,
                attachmentId,
                sourceType
        );
    }


    private void showConversation(DraftConversation draft) {
        renderConversation(draft, true, -1);
    }
    public String getActiveConversationLocalId() {
        return active == null ? null : active.localId;
    }

    public void addAssistantReply(
            String conversationLocalId,
            String reply
    ) {
        if (conversationLocalId == null
                || reply == null
                || reply.isBlank()) {
            return;
        }

        SwingUtilities.invokeLater(() -> {

            DraftConversation target = null;

            for (DraftConversation draft : drafts) {
                if (draft.localId.equals(conversationLocalId)) {
                    target = draft;
                    break;
                }
            }

            if (target == null) {
                return;
            }

            boolean isVisible = target == active;

            boolean scrollBottom =
                    isVisible && chatPanel.isNearBottom();

            int oldValue = isVisible
                    ? chatPanel.getScrollValue()
                    : -1;

            target.messages.add(
                    new AiChatPanel.AiEntry(
                            reply,
                            false,
                            System.currentTimeMillis()
                    )
            );

            if (isVisible) {
                renderConversation(
                        target,
                        scrollBottom,
                        oldValue
                );
            }

            redrawHistory();
        });
    }
    private void renderConversation(
            DraftConversation draft,
            boolean scrollBottom,
            int oldScrollValue
    ) {
        active = draft;
        selectedDocument = null;
        chatTitle.setText(
                draft.documentName == null
                        ? "NEXORA AI"
                        : "NEXORA AI - " + draft.documentName
        );
//        chatTitle.setText(draft.title);
        chatPanel.renderMessages(draft.messages, scrollBottom, oldScrollValue);
        ((CardLayout) chatCard.getLayout()).show(chatCard, "messages");
        chatCard.revalidate();
        chatCard.repaint();
    }

    private void redrawHistory() {

        historyList.removeAll();

        String filter = search.getText()
                .trim()
                .toLowerCase(Locale.ROOT);

        if (drafts.isEmpty()) {
            JLabel none = new JLabel(
                    "Chưa có cuộc trò chuyện"
            );
            none.setForeground(MainTheme.MUTED);
            none.setBorder(
                    new EmptyBorder(22, 5, 4, 5)
            );
            historyList.add(none);
        }

        for (DraftConversation draft : drafts) {

            if (!draft.title.toLowerCase(Locale.ROOT)
                    .contains(filter)) {
                continue;
            }

            JButton item = new JButton(
                    "<html><b>" +
                            escapeHtml(draft.title) +
                            "</b><br><small>" +
                            draft.time +
                            "</small></html>"
            );

            item.setHorizontalAlignment(SwingConstants.LEFT);
            item.setFont(MainTheme.font(Font.PLAIN, 12));
            item.setForeground(MainTheme.NAVY);

            item.setBackground(
                    draft == active ? TINT : Color.WHITE
            );

            item.setFocusPainted(false);
            item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

//            item.putClientProperty("JButton.buttonType", "roundRect");
            item.putClientProperty("FlatLaf.style",
                    "arc: 30; borderWidth: 0; focusWidth: 0; innerFocusWidth: 0");

            item.setMaximumSize(
                    new Dimension(Integer.MAX_VALUE, 45)
            );
            item.setAlignmentX(Component.LEFT_ALIGNMENT);

            item.addActionListener(e -> {
                showConversation(draft);
                redrawHistory();
            });

            historyList.add(item);
            historyList.add(Box.createVerticalStrut(4));
        }

        historyList.revalidate();
        historyList.repaint();
    }

    private static String escapeHtml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static JPanel vertical() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS)
        );
        return panel;
    }

    private static JButton actionButton(
            String caption,
            boolean primary
    ) {
        JButton button = new JButton(caption);

        button.setFont(MainTheme.font(Font.BOLD, 15));
        button.setForeground(
                primary ? Color.WHITE : MainTheme.NAVY
        );
        button.setBackground(
                primary ? MainTheme.TEAL : Color.WHITE
        );

        button.setFocusPainted(false);
        button.setCursor(
                Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        );

        button.putClientProperty(
                "JButton.buttonType", "roundRect"
        );

        button.putClientProperty(
                "FlatLaf.style",
                "arc: 22; borderWidth: 0; focusWidth: 0"
        );

        button.setPreferredSize(new Dimension(200, 46));
        button.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 46)
        );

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

        DraftConversation(String title,  PostAttachmentDTO attachmentDTO)
        {
            this.title = title;
            this.attachmentId = attachmentDTO == null ? null : attachmentDTO.getId();
            this.documentName = attachmentDTO == null ? null : attachmentDTO.getOriginalName();
        }
    }

    public void openDocumentChat(PostAttachmentDTO attachment) {
        if(attachment == null || attachment.getId() <=0 ) {
            return;
        }

        newChat();
        selectedDocument = attachment;

        chatTitle.setText("NEXORA AI - " + attachment.getOriginalName());

        System.out.println(
                "[NEXORA] Attached document: "
                        + attachment.getOriginalName()
                        + " | ID=" + attachment.getId()
        );
    }
}
