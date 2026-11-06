package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.client.view.message.MessageBubble;
import com.studyconnect.common.dto.MessageDTO;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.geom.Path2D;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AiAsianPanel extends JPanel {
    private static final Color BG = MainTheme.BACKGROUND;
    private static final Color TINT = MainTheme.MINT;
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private final List<DraftConversation> drafts = new ArrayList<>();
    private JPanel historyList = new JPanel();
    private final MainTheme.VerticalPanel messagesList =
            new MainTheme.VerticalPanel();
    private JPanel chatCard = new JPanel(new CardLayout());

    private final JTextField search = new JTextField();
    private final JTextArea input = new JTextArea(3, 25);

    private final JLabel chatTitle = new JLabel("NEXORA AI");
    private final JScrollPane messagesScroll;

    private final JButton sendButton = new JButton("Gửi");
    private final JPanel welcomeComposerHost = new JPanel(new BorderLayout());
    private final JPanel conversationComposerHost = new JPanel(new BorderLayout());
    private JPanel composerPanel;

    private final List<File> selectedFiles = new ArrayList<>();
    private final JLabel selectedFileLabel = new JLabel();

    private DraftConversation active;

    public AiAsianPanel() {
        setLayout(new BorderLayout());
        setBackground(BG);
        setBorder(new EmptyBorder(8, 12, 12, 12));

        messagesScroll = MainTheme.scrollPane(messagesList);

        messagesScroll.getViewport().setOpaque(true);
        messagesScroll.getViewport().setBackground(Color.WHITE);
        messagesScroll.getVerticalScrollBar().setUnitIncrement(18);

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

        right.add(chatHeader, BorderLayout.NORTH);

        welcomeComposerHost.setOpaque(false);
        conversationComposerHost.setOpaque(false);

        JPanel welcome = makeWelcome();


        messagesList.setBackground(Color.WHITE);
        messagesList.setOpaque(true);
        messagesList.setBorder(new EmptyBorder(18, 20, 20, 20));

        chatCard.add(welcome, "welcome");
        chatCard.add(messagesScroll, "messages");

        right.add(chatCard, BorderLayout.CENTER);

        composerPanel = makeComposer();

        right.add(conversationComposerHost, BorderLayout.SOUTH);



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

    private JPanel makeWelcome() {
        JPanel outer = new WavePanel();
        outer.setLayout(new GridBagLayout());

        JPanel inner = vertical();
        inner.setOpaque(false);
        inner.setBorder(new EmptyBorder(20, 20, 20, 20));
        inner.setPreferredSize(new Dimension(790, 610));

        JLabel orb = new JLabel(new AiOrbIcon(126));
        orb.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel hello = new JLabel(
                "Xin chào! Mình là NEXORA AI",
                SwingConstants.CENTER
        );
        hello.setFont(MainTheme.font(Font.BOLD, 29));
        hello.setForeground(MainTheme.NAVY);
        hello.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel subtitle = new JLabel(
                "Hôm nay bạn muốn hỏi gì về bài viết, tài liệu hay nhóm học tập?",
                SwingConstants.CENTER
        );
        subtitle.setFont(MainTheme.font(Font.PLAIN, 15));
        subtitle.setForeground(MainTheme.MUTED);
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);

        welcomeComposerHost.setAlignmentX(Component.CENTER_ALIGNMENT);
        welcomeComposerHost.setPreferredSize(new Dimension(750, 145));
        welcomeComposerHost.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 145)
        );

        JPanel cards = new JPanel(new GridLayout(1, 3, 14, 0));
        cards.setOpaque(false);
        cards.setAlignmentX(Component.CENTER_ALIGNMENT);
        cards.setPreferredSize(new Dimension(750, 175));
        cards.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 175)
        );
        cards.add(featureCard(
                "Tóm tắt tài liệu",
                "Rút gọn nội dung chính, ý quan trọng và kết luận.",
                MainTheme.IconType.DOCUMENT,
                "Tóm tắt nội dung tài liệu"
        ));

        cards.add(featureCard(
                "Hỏi theo ngữ cảnh",
                "Đặt câu hỏi dựa trên tài liệu và bài viết đang học.",
                MainTheme.IconType.CHAT,
                "Giải thích nội dung bài viết"
        ));

        cards.add(featureCard(
                "Kiểm tra kiến thức",
                "Tạo câu hỏi ôn tập và trắc nghiệm.",
                MainTheme.IconType.DOCUMENT,
                "Tạo câu hỏi ôn tập"
        ));

        inner.add(orb);
        inner.add(Box.createVerticalStrut(10));
        inner.add(hello);
        inner.add(Box.createVerticalStrut(8));
        inner.add(subtitle);
        inner.add(Box.createVerticalStrut(24));
        inner.add(welcomeComposerHost);
        inner.add(Box.createVerticalStrut(22));
        inner.add(cards);

        outer.add(inner);

        return outer;
    }
    private JPanel featureCard(
            String title,
            String description,
            MainTheme.IconType icon,
            String prompt
    ) {
        MainTheme.RoundedPanel card =
                new MainTheme.RoundedPanel(18);

        card.setLayout(new BorderLayout());
        card.setFill(Color.WHITE);
        card.setBorder(new EmptyBorder(16, 18, 16, 18));

        card.setCursor(
                Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        );

        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(
                new BoxLayout(content, BoxLayout.Y_AXIS)
        );

        MainTheme.RoundedPanel iconBox =
                new MainTheme.RoundedPanel(14);

        iconBox.setFill(MainTheme.MINT);
        iconBox.setLayout(new GridBagLayout());

        iconBox.setPreferredSize(new Dimension(44, 44));
        iconBox.setMaximumSize(new Dimension(44, 44));
        iconBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel iconLabel = new JLabel(
                MainTheme.svgIcon(icon, 25, MainTheme.TEAL)
        );

        iconBox.add(iconLabel);

        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(MainTheme.font(Font.BOLD, 16));
        titleLabel.setForeground(MainTheme.NAVY);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Mô tả tự xuống dòng
        JTextArea descriptionArea = new JTextArea(description);

        descriptionArea.setFont(MainTheme.font(Font.PLAIN, 13));
        descriptionArea.setForeground(MainTheme.MUTED);
        descriptionArea.setOpaque(false);
        descriptionArea.setEditable(false);
        descriptionArea.setFocusable(false);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setRows(3);
        descriptionArea.setColumns(17);
        descriptionArea.setBorder(null);

        descriptionArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        descriptionArea.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 65)
        );

        content.add(iconBox);
        content.add(Box.createVerticalStrut(10));
        content.add(titleLabel);
        content.add(Box.createVerticalStrut(7));
        content.add(descriptionArea);

        card.add(content, BorderLayout.CENTER);

        MouseAdapter click = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                input.setText(prompt);
                input.requestFocusInWindow();
            }
        };

        card.addMouseListener(click);
        content.addMouseListener(click);
        iconBox.addMouseListener(click);
        iconLabel.addMouseListener(click);
        titleLabel.addMouseListener(click);
        descriptionArea.addMouseListener(click);

        return card;
    }
    private void chooseFile(String type) {

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn tệp đính kèm");
        chooser.setMultiSelectionEnabled(true);

        if ("image".equals(type)) {
            chooser.setFileFilter(
                    new FileNameExtensionFilter(
                            "Ảnh (*.png, *.jpg, *.jpeg, *.webp)",
                            "png", "jpg", "jpeg", "webp"
                    )
            );
            chooser.setAcceptAllFileFilterUsed(false);

        } else if ("document".equals(type)) {
            chooser.setFileFilter(
                    new FileNameExtensionFilter(
                            "Tài liệu (*.pdf, *.doc, *.docx, *.txt)",
                            "pdf", "doc", "docx", "txt"
                    )
            );
            chooser.setAcceptAllFileFilterUsed(false);
        }

        int result = chooser.showOpenDialog(this);

        if (result != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File[] files = chooser.getSelectedFiles();

        for (File file : files) {
            if (file.isFile() && !selectedFiles.contains(file)) {
                selectedFiles.add(file);
            }
        }

        if (!selectedFiles.isEmpty()) {
            selectedFileLabel.setText(
                    "Đã chọn " + selectedFiles.size() + " tệp"
            );

            selectedFileLabel.setToolTipText(
                    selectedFiles.stream()
                            .map(File::getName)
                            .collect(java.util.stream.Collectors.joining(", "))
            );
        }
    }
    private JPanel makeComposer() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(new EmptyBorder(6, 12, 6, 12));

        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(20);
        card.setLayout(new BorderLayout(0, 8));
        card.setBackground(Color.WHITE);
        card.setBorder(new EmptyBorder(10, 12, 10, 12));

        input.setFont(MainTheme.font(Font.PLAIN, 14));
        input.setForeground(MainTheme.TEXT);
        input.setBackground(Color.WHITE);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        input.setRows(2);
        input.setBorder(new EmptyBorder(5, 6, 5, 6));

        input.getInputMap().put(
                KeyStroke.getKeyStroke("ENTER"), "send-ai"
        );

        input.getActionMap().put("send-ai", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                sendDraft();
            }
        });

        input.getInputMap().put(
                KeyStroke.getKeyStroke("shift ENTER"), "insert-break"
        );

        input.getActionMap().put("insert-break", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                input.replaceSelection("\n");
            }
        });

        JScrollPane scroll = new JScrollPane(input);
        scroll.setPreferredSize(new Dimension(200, 58));
        scroll.setBorder(null);
        scroll.setHorizontalScrollBarPolicy(
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        );

        card.add(scroll, BorderLayout.CENTER);

        JPanel toolbar = new JPanel(new BorderLayout());
        toolbar.setOpaque(false);

        JPanel tools = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 8, 0)
        );
        tools.setOpaque(false);

        JButton attachButton = new JButton(
                MainTheme.svgIcon(
                        MainTheme.IconType.ATTACH, 20, MainTheme.NAVY
                )
        );

        JButton imageButton = new JButton(
                MainTheme.svgIcon(
                        MainTheme.IconType.IMAGE, 20, MainTheme.TEAL
                )
        );

        JButton documentButton = new JButton(
                MainTheme.svgIcon(
                        MainTheme.IconType.DOCUMENT, 20, MainTheme.NAVY
                )
        );

        for (JButton button : new JButton[]{
                attachButton, imageButton, documentButton
        }) {
            button.setFocusPainted(false);
            button.setCursor(
                    Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            );
            button.putClientProperty(
                    "JButton.buttonType", "toolBarButton"
            );
        }

        attachButton.setToolTipText("Đính kèm tệp");
        imageButton.setToolTipText("Chọn ảnh");
        documentButton.setToolTipText("Chọn tài liệu");

        attachButton.addActionListener(e -> chooseFile("all"));
        imageButton.addActionListener(e -> chooseFile("image"));
        documentButton.addActionListener(e -> chooseFile("document"));

        tools.add(attachButton);
        tools.add(imageButton);
        tools.add(documentButton);

        selectedFileLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        selectedFileLabel.setForeground(MainTheme.MUTED);
        tools.add(selectedFileLabel);

        sendButton.setText("");
        sendButton.setIcon(MainTheme.svgIcon(
                MainTheme.IconType.SEND, 20, Color.WHITE
        ));

        sendButton.setPreferredSize(new Dimension(44, 44));
        sendButton.setBackground(MainTheme.TEAL);
        sendButton.setFocusPainted(false);
        sendButton.setCursor(
                Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        );

        sendButton.putClientProperty(
                "JButton.buttonType", "roundRect"
        );
        sendButton.putClientProperty(
                "FlatLaf.style",
                "arc: 22; borderWidth: 0; focusWidth: 0"
        );

        sendButton.setToolTipText("Gửi câu hỏi");
        sendButton.addActionListener(e -> sendDraft());

        toolbar.add(tools, BorderLayout.WEST);
        toolbar.add(sendButton, BorderLayout.EAST);

        card.add(toolbar, BorderLayout.SOUTH);
        wrapper.add(card, BorderLayout.CENTER);

        return wrapper;
    }
    private void newChat() {
        active = null;
        input.setText("");
        selectedFiles.clear();
        selectedFileLabel.setText("");
        selectedFileLabel.setToolTipText(null);
        showWelcome();
        redrawHistory();
        input.requestFocusInWindow();
    }

    private void showWelcome() {
        chatTitle.setText("NEXORA AI");

        moveComposer(welcomeComposerHost);

        ((CardLayout) chatCard.getLayout())
                .show(chatCard, "welcome");

        chatCard.revalidate();
        chatCard.repaint();
    }

    private void sendDraft() {

        String question = input.getText().trim();
        if (!selectedFiles.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Tính năng gửi tệp cho AI đang được phát triển.",
                    "NEXORA AI",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        if (question.isEmpty()) {
            return;
        }

        if (active == null) {
            String title = question.length() > 38
                    ? question.substring(0, 38) + "..."
                    : question;

            active = new DraftConversation(title);
            drafts.add(0, active);
        }

        active.messages.add(
                new AiEntry(
                        question,
                        true,
                        System.currentTimeMillis()
                )
        );
        input.setText("");

        showConversation(active);
        redrawHistory();

    }


    private void showConversation(DraftConversation draft) {
        renderConversation(draft, true, -1);
    }
    private boolean isNearBottom() {
        JScrollBar bar = messagesScroll.getVerticalScrollBar();

        return bar.getMaximum()
                - (bar.getValue() + bar.getVisibleAmount()) <= 90;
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
                    isVisible && isNearBottom();

            int oldValue = isVisible
                    ? messagesScroll.getVerticalScrollBar().getValue()
                    : -1;

            target.messages.add(
                    new AiEntry(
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

        moveComposer(conversationComposerHost);
        chatTitle.setText(draft.title);

        messagesList.removeAll();

        LocalDate previousDate = null;

        for (AiEntry entry : draft.messages) {

            LocalDate date = Instant.ofEpochMilli(entry.createdAt())
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate();

            if (!date.equals(previousDate)) {

                String dateText;

                if (date.equals(LocalDate.now())) {
                    dateText = "Hôm nay";
                } else if (date.equals(LocalDate.now().minusDays(1))) {
                    dateText = "Hôm qua";
                } else {
                    dateText = DateTimeFormatter
                            .ofPattern("dd/MM/yyyy")
                            .format(date);
                }

                JLabel separator = new JLabel(
                        dateText,
                        SwingConstants.CENTER
                );

                separator.setFont(MainTheme.font(Font.PLAIN, 11));
                separator.setForeground(MainTheme.MUTED);
                separator.setBorder(new EmptyBorder(9, 0, 9, 0));
                separator.setAlignmentX(Component.CENTER_ALIGNMENT);

                separator.setMaximumSize(
                        new Dimension(Integer.MAX_VALUE, 36)
                );

                messagesList.add(separator);
                previousDate = date;
            }

            MessageDTO message = new MessageDTO();

            message.setContent(entry.content());
            message.setCreatedAt(entry.createdAt());
            message.setSenderName(
                    entry.mine() ? "Bạn" : "NEXORA AI"
            );

            String time = HOUR.format(
                    Instant.ofEpochMilli(entry.createdAt())
                            .atZone(ZoneId.systemDefault())
            );

            MessageBubble bubble = new MessageBubble(
                    message,
                    entry.mine(),
                    time
            );

            messagesList.add(bubble);
        }

        messagesList.revalidate();
        messagesList.repaint();

        ((CardLayout) chatCard.getLayout())
                .show(chatCard, "messages");

        chatCard.revalidate();
        chatCard.repaint();

        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = messagesScroll.getVerticalScrollBar();

            if (scrollBottom) {
                bar.setValue(bar.getMaximum());
            } else if (oldScrollValue >= 0) {
                bar.setValue(oldScrollValue);
            }
        });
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

            item.putClientProperty("JButton.buttonType", "roundRect");
            item.putClientProperty("FlatLaf.style",
                    "arc: 16; borderWidth: 0; focusWidth: 0; innerFocusWidth: 0");

            item.setMaximumSize(
                    new Dimension(Integer.MAX_VALUE, 65)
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


    private void moveComposer(JPanel target) {
        Container parent = composerPanel.getParent();

        if (parent != null) {
            parent.remove(composerPanel);
            parent.revalidate();
            parent.repaint();
        }

        target.add(composerPanel, BorderLayout.CENTER);
        target.revalidate();
        target.repaint();
    }
    private static final class DraftConversation {

        final String localId = java.util.UUID.randomUUID().toString();

        final String title;

        final String time = LocalDateTime.now().format(HOUR);

        final List<AiEntry> messages = new ArrayList<>();

        DraftConversation(String title) {
            this.title = title;
        }
    }

    private record AiEntry(
            String content,
            boolean mine,
            long createdAt
    ) {
    }

    private static final class AiOrbIcon implements Icon {
        private final int size;

        AiOrbIcon(int size) {
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            int d = size - 30;
            int cx = x + size / 2;
            int cy = y + size / 2;

            for (int i = 12; i >= 1; i--) {
                g2.setColor(new Color(0, 190, 165, 5));
                g2.fillOval(
                        cx - d / 2 - i,
                        cy - d / 2 - i,
                        d + 2 * i,
                        d + 2 * i
                );
            }

            g2.setPaint(new GradientPaint(
                    cx - d / 2, cy - d / 2,
                    new Color(188, 255, 245),
                    cx + d / 2, cy + d / 2,
                    MainTheme.TEAL
            ));

            g2.fillOval(cx - d / 2, cy - d / 2, d, d);

            g2.setColor(new Color(255, 255, 255, 190));
            g2.setStroke(new BasicStroke(2f));
            g2.drawOval(cx - d / 2, cy - d / 2, d, d);

            g2.setColor(Color.WHITE);

            Path2D left = new Path2D.Double();
            left.moveTo(cx - 2, cy - 13);
            left.quadTo(cx - 16, cy - 23, cx - 24, cy - 17);
            left.lineTo(cx - 24, cy + 13);
            left.quadTo(cx - 13, cy + 8, cx - 2, cy + 17);
            left.closePath();
            g2.fill(left);

            Path2D right = new Path2D.Double();
            right.moveTo(cx + 2, cy - 13);
            right.quadTo(cx + 16, cy - 23, cx + 24, cy - 17);
            right.lineTo(cx + 24, cy + 13);
            right.quadTo(cx + 13, cy + 8, cx + 2, cy + 17);
            right.closePath();
            g2.fill(right);

            g2.dispose();
        }
    }

    private static final class WavePanel extends JPanel {

        WavePanel() {
            setBackground(Color.WHITE);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            int w = getWidth();
            int h = getHeight();

            Path2D top = new Path2D.Double();
            top.moveTo(0, 0);
            top.lineTo(w, 0);
            top.lineTo(w, 75);
            top.curveTo(
                    w * 0.75, 145,
                    w * 0.50, 10,
                    w * 0.25, 85
            );
            top.curveTo(
                    w * 0.12, 120,
                    w * 0.06, 70,
                    0, 90
            );
            top.closePath();

            g2.setPaint(new GradientPaint(
                    0, 0, new Color(244, 255, 252),
                    w, 120, new Color(165, 244, 226)
            ));
            g2.fill(top);

            Path2D bottom = new Path2D.Double();
            bottom.moveTo(0, h - 85);
            bottom.curveTo(
                    w * 0.25, h - 15,
                    w * 0.55, h + 15,
                    w, h - 90
            );
            bottom.lineTo(w, h);
            bottom.lineTo(0, h);
            bottom.closePath();

            g2.setPaint(new GradientPaint(
                    0, h - 100, new Color(237, 255, 251),
                    w, h, new Color(157, 240, 225)
            ));
            g2.fill(bottom);

            g2.dispose();
        }
    }
}
