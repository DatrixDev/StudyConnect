package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.client.view.message.MessageBubble;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.util.AiFormats;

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
    /** Định dạng được chọn; mặc định là PDF (luồng cũ), Server mới gửi danh sách đầy đủ qua AI_STATUS. */
    private List<String> allowedExtensions = List.of("pdf");
    private boolean singleFile;

    public AiChatPanel(Runnable onSend) {
        super(new BorderLayout());
        this.onSend = onSend;
        setBackground(MainTheme.SURFACE);

        messagesScroll.getViewport().setOpaque(true);
        messagesScroll.getViewport().setBackground(MainTheme.SURFACE);
        messagesScroll.getVerticalScrollBar().setUnitIncrement(18);
        messagesList.setBackground(MainTheme.SURFACE);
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

    /** Định dạng tệp người dùng được chọn (theo khả năng thật của máy AI do Server báo). */
    public void setAllowedExtensions(List<String> extensions) {
        allowedExtensions = extensions == null || extensions.isEmpty() ? List.of("pdf") : List.copyOf(extensions);
    }

    List<String> getAllowedExtensions() {
        return allowedExtensions;
    }

    /** Mỗi câu hỏi chỉ kèm một tệp (lịch sử lưu ở Server). */
    public void setSingleFile(boolean singleFile) {
        this.singleFile = singleFile;
    }

    public void setSendEnabled(boolean enabled) {
        sendButton.setEnabled(enabled);
        sendButton.setToolTipText(enabled ? "Gửi câu hỏi" : "Đang chờ Nexora AI trả lời");
    }

    boolean isSendEnabled() {
        return sendButton.isEnabled();
    }

    JButton sendButton() {
        return sendButton;
    }

    void addSelectedFileForTest(File file) {
        selectedFiles.add(file);
    }

    private String[] extensionsOf(String... groups) {
        return allowedExtensions.stream().filter(extension -> {
            if (groups.length == 0) return true;
            AiFormats.Format format = AiFormats.forExtension(extension).orElse(null);
            if (format == null) return "pdf".equals(extension) && List.of(groups).contains(AiFormats.GROUP_OFFICE);
            return List.of(groups).contains(format.group());
        }).toArray(String[]::new);
    }

    private void chooseFile(String type) {

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn tệp đính kèm");
        chooser.setMultiSelectionEnabled(!singleFile);

        String[] extensions = "image".equals(type) ? extensionsOf(AiFormats.GROUP_IMAGE)
                : "document".equals(type) ? extensionsOf(AiFormats.GROUP_OFFICE, AiFormats.GROUP_LEGACY_OFFICE,
                AiFormats.GROUP_TEXT, AiFormats.GROUP_CODE)
                : extensionsOf();
        if (extensions.length == 0) {
            JOptionPane.showMessageDialog(this, "image".equals(type)
                    ? "Máy AI hiện chưa đọc được ảnh (chưa có OCR hoặc model Vision)."
                    : "Nexora AI hiện chưa nhận loại tệp này.", "Nexora AI", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String label = "image".equals(type) ? "Ảnh" : "document".equals(type) ? "Tài liệu" : "Tệp được hỗ trợ";
        chooser.setFileFilter(new FileNameExtensionFilter(label + " (" + String.join(", ", extensions) + ")",
                extensions));
        chooser.setAcceptAllFileFilterUsed(false);

        int result = chooser.showOpenDialog(this);

        if (result != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File[] files = singleFile ? new File[]{chooser.getSelectedFile()} : chooser.getSelectedFiles();
        if (singleFile) selectedFiles.clear();

        for (File file : files) {
            if (file == null) continue;
            if (file.isFile() && !selectedFiles.contains(file)) {
                selectedFiles.add(file);
            }
        }

        if (!selectedFiles.isEmpty()) {
            selectedFileLabel.setText(selectedFiles.size() == 1
                    ? "Đính kèm: " + shorten(selectedFiles.get(0).getName(), 32)
                    : "Đã chọn " + selectedFiles.size() + " tệp");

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
        card.setBackground(MainTheme.SURFACE);
        card.setBorder(new EmptyBorder(10, 12, 10, 12));

        input.setFont(MainTheme.font(Font.PLAIN, 14));
        input.setForeground(MainTheme.TEXT);
        input.setBackground(MainTheme.SURFACE);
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
                MainTheme.IconType.SEND, 20, MainTheme.ON_PRIMARY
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

    private static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    /** Hội thoại lưu ở Server: câu trả lời hiển thị Markdown an toàn, nguồn, trạng thái và các nút thao tác. */
    public void renderServerMessages(List<AiMessageDTO> messages, AiMessageView.Actions actions,
                                     boolean scrollBottom, int oldScrollValue) {
        showConversation();
        messagesList.removeAll();
        LocalDate previousDate = null;
        int latest = -1;
        for (int index = messages.size() - 1; index >= 0; index--) {
            if (!messages.get(index).isUser()) {
                if (index == messages.size() - 1) latest = index;
                break;
            }
        }
        for (int index = 0; index < messages.size(); index++) {
            AiMessageDTO message = messages.get(index);
            LocalDate date = Instant.ofEpochMilli(message.getCreatedAt()).atZone(ZoneId.systemDefault()).toLocalDate();
            if (!date.equals(previousDate)) {
                messagesList.add(dateSeparator(date));
                previousDate = date;
            }
            messagesList.add(new AiMessageView(message, index == latest, actions));
        }
        messagesList.revalidate();
        messagesList.repaint();
        SwingUtilities.invokeLater(() -> {
            messagesList.revalidate();
            JScrollBar bar = messagesScroll.getVerticalScrollBar();
            if (scrollBottom) bar.setValue(bar.getMaximum());
            else if (oldScrollValue >= 0) bar.setValue(oldScrollValue);
        });
    }

    List<AiMessageView> messageViews() {
        List<AiMessageView> views = new ArrayList<>();
        for (Component component : messagesList.getComponents()) {
            if (component instanceof AiMessageView view) views.add(view);
        }
        return views;
    }

    private static JLabel dateSeparator(LocalDate date) {
        String dateText = date.equals(LocalDate.now()) ? "Hôm nay"
                : date.equals(LocalDate.now().minusDays(1)) ? "Hôm qua"
                : DateTimeFormatter.ofPattern("dd/MM/yyyy").format(date);
        JLabel separator = new JLabel(dateText, SwingConstants.CENTER);
        separator.setFont(MainTheme.font(Font.PLAIN, 11));
        separator.setForeground(MainTheme.MUTED);
        separator.setBorder(new EmptyBorder(9, 0, 9, 0));
        separator.setAlignmentX(Component.CENTER_ALIGNMENT);
        separator.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        return separator;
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
