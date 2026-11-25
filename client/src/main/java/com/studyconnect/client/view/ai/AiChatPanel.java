package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.client.view.message.MessageBubble;
import com.studyconnect.common.dto.MessageDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class AiChatPanel extends JPanel {

    private static final DateTimeFormatter HOUR =
            DateTimeFormatter.ofPattern("HH:mm");

    private final MainTheme.VerticalPanel messagesList =
            new MainTheme.VerticalPanel();
    private final JScrollPane messagesScroll =
            MainTheme.scrollPane(messagesList);

    private final JTextArea input = new JTextArea(3, 25);
    private final JButton sendButton = new JButton("Gửi");
    private final List<File> selectedFiles = new ArrayList<>();
    private final JLabel selectedFileLabel = new JLabel();

    private final JPanel conversationComposerHost =
            new JPanel(new BorderLayout());
    private final JPanel composerPanel;
    private final Runnable onSend;

    public AiChatPanel(Runnable onSend) {
        super(new BorderLayout());
        this.onSend = onSend;
        setBackground(Color.WHITE);

        messagesScroll.getViewport().setOpaque(true);
        messagesScroll.getViewport().setBackground(Color.WHITE);
        messagesScroll.getVerticalScrollBar().setUnitIncrement(18);
        messagesList.setBackground(Color.WHITE);
        messagesList.setOpaque(true);
        messagesList.setBorder(new EmptyBorder(18, 20, 20, 20));

        conversationComposerHost.setOpaque(false);
        composerPanel = makeComposer();
        add(messagesScroll, BorderLayout.CENTER);
        add(conversationComposerHost, BorderLayout.SOUTH);
    }

    public void showWelcome(JPanel target) {
        moveComposer(target);
    }

    public void showConversation() {
        moveComposer(conversationComposerHost);
    }

    public void setPrompt(String prompt) {
        input.setText(prompt);
        input.requestFocusInWindow();
    }

    public String getQuestion() {
        return input.getText().trim();
    }

    public void clearInput() {
        input.setText("");
    }

    public void requestInputFocus() {
        input.requestFocusInWindow();
    }

    public boolean hasSelectedFiles() {
        return !selectedFiles.isEmpty();
    }
    public List<File> getSelectedFiles () {
        return new ArrayList<>(selectedFiles);
    }

    public void clearFiles() {
        selectedFiles.clear();
        selectedFileLabel.setText("");
        selectedFileLabel.setToolTipText(null);
    }

    public int getScrollValue() {
        return messagesScroll.getVerticalScrollBar().getValue();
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
                onSend.run();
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
        sendButton.addActionListener(e -> onSend.run());

        toolbar.add(tools, BorderLayout.WEST);
        toolbar.add(sendButton, BorderLayout.EAST);

        card.add(toolbar, BorderLayout.SOUTH);
        wrapper.add(card, BorderLayout.CENTER);

        return wrapper;
    }

    public boolean isNearBottom() {
        JScrollBar bar = messagesScroll.getVerticalScrollBar();

        return bar.getMaximum()
                - (bar.getValue() + bar.getVisibleAmount()) <= 90;
    }

    public void renderMessages(
            List<AiEntry> entries,
            boolean scrollBottom,
            int oldScrollValue
    ) {
        showConversation();

        messagesList.removeAll();

        LocalDate previousDate = null;

        for (AiEntry entry : entries) {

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

        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = messagesScroll.getVerticalScrollBar();

            if (scrollBottom) {
                bar.setValue(bar.getMaximum());
            } else if (oldScrollValue >= 0) {
                bar.setValue(oldScrollValue);
            }
        });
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

    public record AiEntry(
            String content,
            boolean mine,
            long createdAt
    ) {
    }
}
