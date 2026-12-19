package com.studyconnect.client.view.document;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.LeaderboardDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

/** Bảng xếp hạng đóng góp tài liệu theo tuần, tháng hoặc toàn thời gian (Server tính và lọc). */
public class LeaderboardPanel extends JPanel {
    private static final String CARD_CONTENT = "content";
    private static final String CARD_MESSAGE = "message";

    private final List<JToggleButton> periodButtons = new ArrayList<>();
    private final JButton refreshButton = MainTheme.textButton("Làm mới", false);
    private final JLabel updated = new JLabel(" ");
    private final JLabel notice = new JLabel(" ");
    private final CardLayout cards = new CardLayout();
    private final JPanel host = new JPanel(cards);
    private final JLabel message = new JLabel("", SwingConstants.CENTER);
    private final RankList uploaders = new RankList("Chia sẻ nhiều tài liệu nhất", false);
    private final RankList documents = new RankList("Tài liệu được tải nhiều nhất", true);
    private final RankList downloaded = new RankList("Người chia sẻ được tải nhiều nhất", false);
    private Consumer<String> periodListener;
    private String period = LeaderboardDTO.WEEK;
    private long currentUserId;
    private LeaderboardDTO board;

    public LeaderboardPanel() {
        super(new BorderLayout(0, 12));
        setOpaque(false);
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        JPanel periods = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        periods.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        for (String value : LeaderboardDTO.periods()) {
            JToggleButton button = periodButton(LeaderboardDTO.periodLabel(value));
            button.setSelected(value.equals(period));
            button.addActionListener(event -> selectPeriod(value, true));
            group.add(button);
            periods.add(button);
            periodButtons.add(button);
        }
        styleButtons();
        updated.setFont(MainTheme.font(Font.PLAIN, 12));
        updated.setForeground(MainTheme.MUTED);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        right.add(updated);
        right.add(refreshButton);
        refreshButton.addActionListener(event -> { if (periodListener != null) periodListener.accept(period); });
        header.add(periods, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);

        JPanel lists = new JPanel(new GridLayout(1, 3, 12, 0));
        lists.setOpaque(false);
        lists.add(uploaders.card);
        lists.add(documents.card);
        lists.add(downloaded.card);
        message.setFont(MainTheme.font(Font.PLAIN, 14));
        message.setForeground(MainTheme.MUTED);
        JPanel messagePanel = new JPanel(new GridBagLayout());
        messagePanel.setOpaque(false);
        messagePanel.add(message);
        host.setOpaque(false);
        host.add(lists, CARD_CONTENT);
        host.add(messagePanel, CARD_MESSAGE);

        notice.setFont(MainTheme.font(Font.PLAIN, 12));
        notice.setForeground(MainTheme.MUTED);
        add(header, BorderLayout.NORTH);
        add(host, BorderLayout.CENTER);
        add(notice, BorderLayout.SOUTH);
        showMessage("Chưa tải bảng xếp hạng.", false);
    }

    public void setPeriodListener(Consumer<String> listener) {
        this.periodListener = listener;
    }

    public void setCurrentUserId(long userId) {
        this.currentUserId = userId;
    }

    public String getPeriod() {
        return period;
    }

    public void selectPeriod(String value, boolean notify) {
        if (!LeaderboardDTO.isPeriod(value)) return;
        period = value;
        List<String> values = LeaderboardDTO.periods();
        for (int i = 0; i < periodButtons.size(); i++) periodButtons.get(i).setSelected(values.get(i).equals(value));
        styleButtons();
        if (notify && periodListener != null) periodListener.accept(value);
    }

    private void styleButtons() {
        for (JToggleButton button : periodButtons) {
            button.setForeground(button.isSelected() ? Color.WHITE : MainTheme.TEXT);
            button.repaint();
        }
    }

    /** Nút chọn kỳ dạng viên thuốc: đang chọn tô TEAL như nút chính, còn lại viền nhạt (cùng phong cách MainTheme). */
    private static JToggleButton periodButton(String text) {
        JToggleButton button = new JToggleButton(text) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int arc = getHeight();
                if (isSelected()) {
                    g.setColor(getModel().isRollover() ? MainTheme.TEAL_DARK : MainTheme.TEAL);
                    g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                } else {
                    g.setColor(getModel().isRollover() ? MainTheme.MINT : Color.WHITE);
                    g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                    g.setColor(MainTheme.BORDER);
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                }
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        button.setFont(MainTheme.font(Font.BOLD, 13));
        button.setBorder(new EmptyBorder(7, 14, 7, 14));
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setRolloverEnabled(true);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    public void showLoading() {
        if (board == null || !period.equals(board.getPeriod())) showMessage("Đang tải bảng xếp hạng...", false);
        else updated.setText("Đang cập nhật...");
    }

    public void showError(String text) {
        board = null;
        showMessage(text == null ? "Không thể tải bảng xếp hạng." : text, true);
    }

    private void showMessage(String text, boolean error) {
        message.setText("<html><div style='text-align:center;width:420px'>" + escape(text) + "</div></html>");
        message.setForeground(error ? MainTheme.DANGER : MainTheme.MUTED);
        updated.setText(" ");
        cards.show(host, CARD_MESSAGE);
    }

    public void setBoard(LeaderboardDTO value) {
        if (value == null) {
            showError("Server không trả về bảng xếp hạng.");
            return;
        }
        board = value;
        if (value.getPeriod() != null && !value.getPeriod().equals(period)) selectPeriod(value.getPeriod(), false);
        boolean allTime = LeaderboardDTO.ALL.equals(value.getPeriod());
        uploaders.set(value.getTopUploaders(), entry -> entry.getValue() + " tài liệu", currentUserId,
                "Chưa có ai chia sẻ tài liệu công khai trong khoảng thời gian này.");
        documents.set(value.getTopDocuments(), entry -> entry.getValue() + (allTime ? " lượt tải" : " người tải"),
                currentUserId, value.isDownloadsAvailable() ? "Chưa có lượt tải nào trong khoảng thời gian này."
                        : "Server chưa lưu lượt tải theo thời gian. Hãy xem mục Toàn thời gian.");
        downloaded.set(value.getTopDownloadedUploaders(), entry -> entry.getValue() + " lượt tải", currentUserId,
                value.isDownloadsAvailable() ? "Chưa có lượt tải nào trong khoảng thời gian này."
                        : "Server chưa lưu lượt tải theo thời gian. Hãy xem mục Toàn thời gian.");
        updated.setText("Cập nhật lúc " + new SimpleDateFormat("HH:mm dd/MM").format(new Date(value.getGeneratedAt())));
        notice.setText("Chỉ tính tài liệu công khai đang hiển thị của tài khoản đang hoạt động. Tài liệu trùng nội dung "
                + "chỉ tính một lần; mỗi người tải chỉ được tính một lần cho mỗi tài liệu.");
        cards.show(host, CARD_CONTENT);
    }

    public LeaderboardDTO getBoard() {
        return board;
    }

    /** Test: các dòng đang hiển thị của một bảng (0 = người chia sẻ, 1 = tài liệu, 2 = lượt tải theo người). */
    public List<String> rows(int table) {
        RankList list = switch (table) {
            case 1 -> documents;
            case 2 -> downloaded;
            default -> uploaders;
        };
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < list.model.size(); i++) rows.add(list.describe(list.model.get(i)));
        return rows;
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static final class RankList {
        final JComponent card;
        final DefaultListModel<LeaderboardDTO.Entry> model = new DefaultListModel<>();
        /** Luôn khớp bề rộng khung nhìn để tên dài bị rút gọn thay vì đẩy cột điểm ra ngoài. */
        private final JList<LeaderboardDTO.Entry> list = new JList<>(model) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
        private final JLabel empty = new JLabel("", SwingConstants.CENTER);
        private final CardLayout layout = new CardLayout();
        private final JPanel body = new JPanel(layout);
        private final boolean documentMode;
        private java.util.function.Function<LeaderboardDTO.Entry, String> valueText = entry -> "";
        private long currentUserId;

        RankList(String title, boolean documentMode) {
            this.documentMode = documentMode;
            MainTheme.RoundedPanel panel = new MainTheme.RoundedPanel(18);
            panel.setLayout(new BorderLayout(0, 8));
            panel.setBorder(new EmptyBorder(12, 14, 14, 16));
            JLabel caption = new JLabel("<html>" + title + "</html>");
            caption.setFont(MainTheme.font(Font.BOLD, 15));
            caption.setForeground(MainTheme.TEXT);
            panel.add(caption, BorderLayout.NORTH);
            list.setCellRenderer(new Renderer());
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.getAccessibleContext().setAccessibleName(title);
            empty.setFont(MainTheme.font(Font.PLAIN, 13));
            empty.setForeground(MainTheme.MUTED);
            body.setOpaque(false);
            body.add(MainTheme.scrollPane(list), "list");
            body.add(empty, "empty");
            panel.add(body, BorderLayout.CENTER);
            card = panel;
        }

        void set(List<LeaderboardDTO.Entry> entries, java.util.function.Function<LeaderboardDTO.Entry, String> value,
                 long userId, String emptyText) {
            valueText = value;
            currentUserId = userId;
            model.clear();
            if (entries != null) for (LeaderboardDTO.Entry entry : entries) model.addElement(entry);
            empty.setText("<html><div style='text-align:center;width:220px'>" + escape(emptyText) + "</div></html>");
            layout.show(body, model.isEmpty() ? "empty" : "list");
        }

        String describe(LeaderboardDTO.Entry entry) {
            String name = documentMode ? entry.getDocumentTitle() + " — " + entry.getUserName() : entry.getUserName();
            return "#" + entry.getRank() + " " + name + (entry.getUserId() == currentUserId ? " (Bạn)" : "")
                    + ": " + valueText.apply(entry);
        }

        private final class Renderer extends JPanel implements ListCellRenderer<LeaderboardDTO.Entry> {
            private final JLabel rank = new JLabel("", SwingConstants.CENTER);
            private final JLabel name = new JLabel();
            private final JLabel sub = new JLabel();
            private final JLabel value = new JLabel();

            Renderer() {
                super(new BorderLayout(10, 0));
                setBorder(new EmptyBorder(7, 6, 7, 8));
                rank.setFont(MainTheme.font(Font.BOLD, 14));
                rank.setPreferredSize(new Dimension(32, 32));
                rank.setOpaque(true);
                name.setFont(MainTheme.font(Font.BOLD, 13));
                sub.setFont(MainTheme.font(Font.PLAIN, 12));
                sub.setForeground(MainTheme.MUTED);
                value.setFont(MainTheme.font(Font.BOLD, 13));
                value.setForeground(MainTheme.TEAL_DARK);
                JPanel text = new JPanel(new GridLayout(0, 1, 0, 1));
                text.setOpaque(false);
                text.add(name);
                text.add(sub);
                add(rank, BorderLayout.WEST);
                add(text, BorderLayout.CENTER);
                add(value, BorderLayout.EAST);
            }

            @Override
            public Component getListCellRendererComponent(JList<? extends LeaderboardDTO.Entry> source,
                                                          LeaderboardDTO.Entry entry, int index, boolean selected,
                                                          boolean focused) {
                boolean mine = entry.getUserId() == currentUserId;
                rank.setText(String.valueOf(entry.getRank()));
                rank.setBackground(entry.getRank() <= 3 ? MainTheme.TEAL : MainTheme.MINT);
                rank.setForeground(entry.getRank() <= 3 ? Color.WHITE : MainTheme.TEAL_DARK);
                if (documentMode) {
                    name.setText(entry.getDocumentTitle());
                    sub.setText((entry.getSubject() == null || entry.getSubject().isBlank() ? "" : entry.getSubject()
                            + " • ") + entry.getUserName() + (mine ? " (Bạn)" : ""));
                } else {
                    name.setText(entry.getUserName() + (mine ? " (Bạn)" : ""));
                    sub.setText(entry.getRank() <= 3 ? "Top " + entry.getRank() : " ");
                }
                name.setForeground(MainTheme.TEXT);
                value.setText(valueText.apply(entry));
                setBackground(mine ? MainTheme.MINT : selected ? new Color(240, 246, 250) : Color.WHITE);
                setOpaque(true);
                getAccessibleContext().setAccessibleName(describe(entry));
                return this;
            }
        }
    }
}
