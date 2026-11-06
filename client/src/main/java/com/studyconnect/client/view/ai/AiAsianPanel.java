package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.sun.tools.javac.Main;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.time.LocalDateTime;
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
    private JPanel messagesList = new JPanel();
    private JPanel chatCard = new JPanel(new CardLayout());

    private final JTextField search = new JTextField();
    private final JTextArea input = new JTextArea(3, 25);

    private final JLabel chatTitle = new JLabel("AI ASIAN");
    private final JScrollPane messagesScroll;

    private final JButton sendButton = new JButton("Gửi");

    private DraftConversation active;

    public AiAsianPanel() {
        setLayout(new BorderLayout());
        setBackground(BG);
        setBorder(new EmptyBorder(8, 12, 12, 12));

        messagesScroll = new JScrollPane(messagesList);
        messagesScroll.setBorder(null);
        messagesScroll.getViewport().setBackground(Color.WHITE);

        createUi();
        showWelcome();
    }

    private void createUi() {
        JPanel header = new JPanel(new BorderLayout(12,
                0));
        header.setOpaque(false);
        header.setBorder(new EmptyBorder(8, 10, 14, 10));

        JLabel heading = new JLabel("✦  AI ASIAN");
        heading.setFont(MainTheme.font(Font.BOLD, 25));
        heading.setForeground(MainTheme.NAVY);

        JLabel subtitle = new JLabel(
                "Trợ lý học tập thông minh của StudyConnect"
        );
        subtitle.setFont(MainTheme.font(Font.PLAIN, 13));
        subtitle.setForeground(MainTheme.MUTED);

        JPanel headline = vertical();
        headline.add(heading);
        headline.add(Box.createVerticalStrut(3));
        headline.add(subtitle);

        header.add(headline, BorderLayout.WEST);

        JLabel privacy = new JLabel(
                "Lịch sử chat riêng tư (đang phát triển)"
        );

        privacy.setFont(MainTheme.font(Font.PLAIN, 12));
        privacy.setForeground(MainTheme.MUTED);

        header.add(privacy, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel sidebar = new JPanel(new BorderLayout(0, 12));
        sidebar.setBackground(Color.WHITE);
        sidebar.setPreferredSize(new Dimension(285, 0));

        sidebar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER),
                new EmptyBorder(15, 13, 15, 13)
        ));

        JButton newChat = actionButton("＋  Chat mới", true);
        newChat.addActionListener(e -> newChat());

        JPanel sidebarTop = vertical();
        sidebarTop.add(newChat);
        sidebarTop.add(Box.createVerticalStrut(14));

        search.putClientProperty(
                "JTextField.placeholderText",
                "Tìm cuộc trò chuyện..."
        );


        search.setFont(MainTheme.font(Font.PLAIN, 13));
        search.setMaximumSize(new Dimension(
                Integer.MAX_VALUE, 37
        ));

        search.setPreferredSize(new Dimension(200, 37));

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


        JPanel right = new JPanel(new BorderLayout());
        right.setBackground(Color.WHITE);
        right.setBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER)
        );

        JPanel chatHeader = new JPanel(new BorderLayout());
        chatHeader.setBackground(Color.WHITE);
        chatHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(
                        0, 0, 1, 0, MainTheme.BORDER
                ),
                new EmptyBorder(12, 18, 12, 18)
        ));

        chatTitle.setFont(MainTheme.font(Font.BOLD, 17));
        chatTitle.setForeground(MainTheme.NAVY);
        chatHeader.add(chatTitle, BorderLayout.WEST);

        JLabel beta = new JLabel("BETA");
        beta.setForeground(MainTheme.TEAL_DARK);
        beta.setFont(MainTheme.font(Font.BOLD, 12));
        chatHeader.add(beta, BorderLayout.EAST);

        right.add(chatHeader, BorderLayout.NORTH);

        JPanel welcome = makeWelcome();

        messagesList.setLayout(
                new BoxLayout(messagesList, BoxLayout.Y_AXIS)
        );
        messagesList.setBackground(Color.WHITE);
        messagesList.setBorder(
                new EmptyBorder(18, 20, 20, 20)
        );

        chatCard.add(welcome, "welcome");
        chatCard.add(messagesScroll, "messages");

        right.add(chatCard, BorderLayout.CENTER);
        right.add(makeComposer(), BorderLayout.SOUTH);
        JPanel body = new JPanel(new BorderLayout(12, 0));
        body.setOpaque(false);

        body.add(sidebar, BorderLayout.WEST);
        body.add(right, BorderLayout.CENTER);

        add(body, BorderLayout.CENTER);

        redrawHistory();
    }

    private JPanel makeWelcome() {

        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(Color.WHITE);

        JPanel inner = vertical();
        inner.setOpaque(false);
        inner.setBorder(new EmptyBorder(24, 28, 24, 28));

        JLabel symbol = new JLabel(
                "✦", SwingConstants.CENTER
        );
        symbol.setFont(MainTheme.font(Font.BOLD, 58));
        symbol.setForeground(MainTheme.TEAL);
        symbol.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel hello = new JLabel(
                "Xin chào! Mình là AI ASIAN",
                SwingConstants.CENTER
        );
        hello.setFont(MainTheme.font(Font.BOLD, 26));
        hello.setForeground(MainTheme.NAVY);
        hello.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel sub = new JLabel(
                "Bạn muốn học gì hôm nay?",
                SwingConstants.CENTER
        );
        sub.setFont(MainTheme.font(Font.PLAIN, 16));
        sub.setForeground(MainTheme.MUTED);
        sub.setAlignmentX(Component.CENTER_ALIGNMENT);

        inner.add(symbol);
        inner.add(Box.createVerticalStrut(12));
        inner.add(hello);
        inner.add(Box.createVerticalStrut(8));
        inner.add(sub);
        inner.add(Box.createVerticalStrut(30));

        JPanel suggestions = new JPanel(
                new GridLayout(1, 3, 10, 0)
        );
        suggestions.setOpaque(false);

        suggestions.add(suggestion(
                "Tóm tắt tài liệu",
                "Tóm tắt nội dung tài liệu"
        ));

        suggestions.add(suggestion(
                "Hỏi theo ngữ cảnh",
                "Giải thích nội dung bài viết"
        ));

        suggestions.add(suggestion(
                "Kiểm tra kiến thức",
                "Tạo câu hỏi ôn tập"
        ));

        suggestions.setMaximumSize(
                new Dimension(790, 92)
        );

        inner.add(suggestions);
        outer.add(inner);

        return outer;
    }

    private JButton suggestion(String text, String sample) {

        JButton button = new JButton(
                "<html><center><b>" + text +
                        "</b></center></html>"
        );

        button.setFont(MainTheme.font(Font.PLAIN, 13));
        button.setForeground(MainTheme.NAVY);
        button.setBackground(TINT);
        button.setOpaque(true);
        button.setFocusPainted(false);

        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER),
                new EmptyBorder(13, 10, 13, 10)
        ));

        button.addActionListener(e -> {
            input.setText(sample);
            input.requestFocusInWindow();
        });

        return button;
    }


    private JPanel makeComposer() {

        JPanel bottom = new JPanel(
                new BorderLayout(12, 0)
        );
        bottom.setBackground(Color.WHITE);
        bottom.setBorder(
                new EmptyBorder(14, 18, 16, 18)
        );

        input.setFont(MainTheme.font(Font.PLAIN, 14));
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        input.setBorder(
                new EmptyBorder(10, 12, 10, 12)
        );
        input.setBackground(BG);

        input.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER
                        && !e.isShiftDown()) {
                    e.consume();
                    sendDraft();
                }
            }
        });

        JScrollPane scroll = new JScrollPane(input);
        scroll.setPreferredSize(new Dimension(200, 78));
        scroll.setBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER)
        );

        bottom.add(scroll, BorderLayout.CENTER);

        sendButton.setPreferredSize(
                new Dimension(92, 45)
        );
        sendButton.setFont(
                MainTheme.font(Font.BOLD, 14)
        );
        sendButton.setForeground(Color.WHITE);
        sendButton.setBackground(MainTheme.TEAL);
        sendButton.setFocusPainted(false);
        sendButton.setBorder(
                new EmptyBorder(8, 10, 8, 10)
        );

        sendButton.addActionListener(e -> sendDraft());

        bottom.add(sendButton, BorderLayout.EAST);

        return bottom;
    }


    private void newChat() {
        active = null;
        input.setText("");
        showWelcome();
        redrawHistory();
        input.requestFocusInWindow();
    }

    private void showWelcome() {
        chatTitle.setText("AI ASIAN - Chat mới");

        ((CardLayout) chatCard.getLayout())
                .show(chatCard, "welcome");
    }

    private void sendDraft() {

        String question = input.getText().trim();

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

        active.questions.add(question);
        input.setText("");

        showConversation(active);
        redrawHistory();
    }


    private void showConversation(DraftConversation draft) {

        active = draft;
        chatTitle.setText(draft.title);

        messagesList.removeAll();

        for (String question : draft.questions) {

            JPanel line = new JPanel(
                    new FlowLayout(FlowLayout.RIGHT, 0, 4)
            );
            line.setOpaque(false);

            JTextArea user = new JTextArea(question);
            user.setFont(MainTheme.font(Font.PLAIN, 14));
            user.setForeground(MainTheme.TEXT);
            user.setBackground(TINT);
            user.setEditable(false);
            user.setLineWrap(true);
            user.setWrapStyleWord(true);

            user.setBorder(
                    new EmptyBorder(12, 15, 12, 15)
            );

            user.setColumns(
                    Math.min(46, Math.max(18, question.length()))
            );

            line.add(user);
            line.setAlignmentX(Component.LEFT_ALIGNMENT);

            messagesList.add(line);
        }

        JLabel mock = new JLabel(
                "Giao diện thử nghiệm: chưa kết nối AI ASIAN / n8n."
        );
        mock.setFont(MainTheme.font(Font.ITALIC, 12));
        mock.setForeground(MainTheme.MUTED);
        mock.setBorder(
                new EmptyBorder(15, 8, 8, 8)
        );
        mock.setAlignmentX(Component.LEFT_ALIGNMENT);

        messagesList.add(mock);

        messagesList.revalidate();
        messagesList.repaint();

        ((CardLayout) chatCard.getLayout())
                .show(chatCard, "messages");

        SwingUtilities.invokeLater(() ->
                messagesScroll.getVerticalScrollBar().setValue(
                        messagesScroll.getVerticalScrollBar()
                                .getMaximum()
                )
        );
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

            item.setOpaque(true);
            item.setFocusPainted(false);
            item.setBorder(
                    new EmptyBorder(12, 10, 12, 10)
            );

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

        button.setForeground(
                primary ? Color.WHITE : MainTheme.NAVY
        );
        button.setBackground(
                primary ? MainTheme.TEAL : Color.WHITE
        );

        button.setOpaque(true);
        button.setFocusPainted(false);
        button.setBorder(
                new EmptyBorder(12, 12, 12, 12)
        );
        button.setFont(
                MainTheme.font(Font.BOLD, 15)
        );
        button.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 45)
        );

        return button;
    }

    private static final class DraftConversation {

        final String title;

        final String time = LocalDateTime.now().format(HOUR);

        final List<String> questions = new ArrayList<>();

        DraftConversation(String title) {
            this.title = title;
        }
    }
}
