package com.studyconnect.client.view.document;

import com.studyconnect.client.view.component.BarChart;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.ContributionStatsDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.common.util.DocumentFormats;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/** "Đóng góp của tôi": số tài liệu đã chia sẻ, lượt tải/xem, quota và biểu đồ 12 tháng. Số liệu do Server tính. */
public class ContributionPanel extends JPanel {
    public static final Color VIEWS_COLOR = new Color(242, 153, 74);
    private static final String CARD_CONTENT = "content";
    private static final String CARD_MESSAGE = "message";

    private final CardLayout cards = new CardLayout();
    private final JPanel host = new JPanel(cards);
    private final JLabel message = new JLabel("", SwingConstants.CENTER);
    private final JButton retryButton = MainTheme.textButton("Thử lại", false);

    private final JLabel sharedValue = value();
    private final JLabel sharedDetail = detail();
    private final JLabel downloadsValue = value();
    private final JLabel downloadsDetail = detail();
    private final JLabel viewsValue = value();
    private final JLabel viewsDetail = detail();
    private final JLabel quotaValue = value();
    private final JLabel quotaDetail = detail();
    private final JProgressBar quotaBar = new JProgressBar(0, 1000);
    private final BarChart chart = new BarChart();
    private final DefaultListModel<DocumentDTO> topModel = new DefaultListModel<>();
    private final DefaultListModel<DocumentDTO> recentModel = new DefaultListModel<>();
    private final JLabel footer = new JLabel(" ");
    private Runnable refreshAction;
    private ContributionStatsDTO stats;

    public ContributionPanel() {
        super(new BorderLayout());
        setOpaque(false);
        message.setFont(MainTheme.font(Font.PLAIN, 14));
        message.setForeground(MainTheme.MUTED);
        JPanel messagePanel = new JPanel(new GridBagLayout());
        messagePanel.setOpaque(false);
        JPanel messageBox = new JPanel(new BorderLayout(0, 10));
        messageBox.setOpaque(false);
        messageBox.add(message, BorderLayout.CENTER);
        JPanel retryRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        retryRow.setOpaque(false);
        retryRow.add(retryButton);
        messageBox.add(retryRow, BorderLayout.SOUTH);
        messagePanel.add(messageBox);
        retryButton.addActionListener(event -> { if (refreshAction != null) refreshAction.run(); });

        host.setOpaque(false);
        host.add(createContent(), CARD_CONTENT);
        host.add(messagePanel, CARD_MESSAGE);
        add(host, BorderLayout.CENTER);
        showMessage("Chưa tải thống kê.", false);
    }

    public void setRefreshAction(Runnable action) {
        this.refreshAction = action;
    }

    private JComponent createContent() {
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);

        JPanel cardsRow = new JPanel(new GridLayout(1, 4, 12, 0));
        cardsRow.setOpaque(false);
        cardsRow.add(card("Tài liệu đang chia sẻ", sharedValue, sharedDetail, null));
        cardsRow.add(card("Lượt tải", downloadsValue, downloadsDetail, null));
        cardsRow.add(card("Lượt xem", viewsValue, viewsDetail, null));
        quotaBar.setStringPainted(false);
        quotaBar.setPreferredSize(new Dimension(120, 6));
        quotaBar.setForeground(MainTheme.TEAL);
        quotaBar.getAccessibleContext().setAccessibleName("Dung lượng đã dùng");
        cardsRow.add(card("Dung lượng thư viện", quotaValue, quotaDetail, quotaBar));

        MainTheme.RoundedPanel chartCard = new MainTheme.RoundedPanel(18);
        chartCard.setLayout(new BorderLayout(0, 8));
        chartCard.setBorder(new EmptyBorder(12, 14, 14, 16));
        chartCard.add(caption("Hoạt động 12 tháng gần nhất"), BorderLayout.NORTH);
        chart.setEmptyText("Chưa có hoạt động nào trong 12 tháng qua.");
        chartCard.add(chart, BorderLayout.CENTER);

        JPanel lists = new JPanel(new GridLayout(1, 2, 12, 0));
        lists.setOpaque(false);
        lists.add(listCard("Tài liệu được tải nhiều nhất", topModel, "Chưa có tài liệu nào."));
        lists.add(listCard("Lịch sử đóng góp", recentModel, "Bạn chưa tải tài liệu nào lên."));
        lists.setPreferredSize(new Dimension(600, 230));

        // Cửa sổ thấp thì cuộn dọc thay vì ép biểu đồ còn vài pixel.
        ScrollContent column = new ScrollContent();
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.BOTH;
        c.weightx = 1;
        c.insets = new Insets(0, 0, 12, 0);
        c.gridy = 0;
        column.add(cardsRow, c);
        c.gridy = 1;
        c.weighty = 1;
        chartCard.setMinimumSize(new Dimension(320, 250));
        chartCard.setPreferredSize(new Dimension(600, 270));
        column.add(chartCard, c);
        c.gridy = 2;
        c.weighty = 0.6;
        c.insets = new Insets(0, 0, 0, 0);
        lists.setMinimumSize(new Dimension(320, 200));
        column.add(lists, c);
        JScrollPane scroll = MainTheme.scrollPane(column);

        footer.setFont(MainTheme.font(Font.PLAIN, 12));
        footer.setForeground(MainTheme.MUTED);
        footer.setBorder(new EmptyBorder(8, 0, 0, 0));
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        return content;
    }

    /** Khớp bề rộng khung nhìn; chỉ cuộn dọc khi nội dung cao hơn khung nhìn. */
    private static final class ScrollContent extends JPanel implements Scrollable {
        ScrollContent() {
            super(new GridBagLayout());
            setOpaque(false);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(18, visible.height - 36);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport viewport && viewport.getHeight() > getPreferredSize().height;
        }
    }

    public void showLoading() {
        if (stats == null) showMessage("Đang tải thống kê đóng góp...", false);
        else footer.setText("Đang cập nhật...");
    }

    public void showError(String text) {
        if (stats == null) {
            showMessage(text == null ? "Không thể tải thống kê." : text, true);
        } else {
            footer.setForeground(MainTheme.DANGER);
            footer.setText(text);
        }
    }

    private void showMessage(String text, boolean error) {
        message.setText("<html><div style='text-align:center;width:420px'>" + escape(text) + "</div></html>");
        message.setForeground(error ? MainTheme.DANGER : MainTheme.MUTED);
        retryButton.setVisible(error);
        cards.show(host, CARD_MESSAGE);
    }

    public void setStats(ContributionStatsDTO value) {
        if (value == null) {
            showError("Server không trả về thống kê.");
            return;
        }
        stats = value;
        sharedValue.setText(String.valueOf(value.getActiveDocuments()));
        sharedDetail.setText(value.getHiddenDocuments() + " bị ẩn • " + value.getDeletedDocuments() + " đã xóa");
        downloadsValue.setText(String.valueOf(value.getTotalDownloads()));
        downloadsDetail.setText(value.isDetailedStats() ? value.getDownloadsLast30Days() + " trong 30 ngày qua"
                : "Server chưa lưu lượt tải theo ngày");
        viewsValue.setText(value.isDetailedStats() ? String.valueOf(value.getTotalViews()) : "--");
        viewsDetail.setText(value.isDetailedStats() ? value.getViewsLast30Days() + " trong 30 ngày qua"
                : "Server chưa bật đếm lượt xem");
        long quota = value.getQuotaBytes();
        quotaValue.setText(DocumentFormats.formatSize(value.getUsedBytes()) + (quota > 0
                ? " / " + DocumentFormats.formatSize(quota) : ""));
        int permille = quota > 0 ? (int) Math.min(1000, value.getUsedBytes() * 1000 / quota) : 0;
        quotaBar.setValue(permille);
        quotaBar.setForeground(permille >= 900 ? MainTheme.DANGER : MainTheme.TEAL);
        quotaBar.getAccessibleContext().setAccessibleDescription(permille / 10 + "%");
        quotaDetail.setText("Tải lên trong 24 giờ: " + value.getUploadsLast24Hours() + "/" + value.getDailyUploadLimit()
                + (value.getMaxFileBytes() > 0 ? " • Tối đa " + DocumentFormats.formatSize(value.getMaxFileBytes())
                + "/tệp" : ""));

        List<StatsPointDTO> points = value.getTimeline() == null ? List.of() : value.getTimeline();
        chart.setData(BarChart.labels(points, StatsPointDTO::getLabel), value.isDetailedStats()
                ? List.of(new BarChart.Series("Tài liệu tải lên", MainTheme.TEAL,
                        BarChart.values(points, StatsPointDTO::getUploads)),
                new BarChart.Series("Lượt tải", MainTheme.NAVY, BarChart.values(points, StatsPointDTO::getDownloads)),
                new BarChart.Series("Lượt xem", VIEWS_COLOR, BarChart.values(points, StatsPointDTO::getViews)))
                : List.of(new BarChart.Series("Tài liệu tải lên", MainTheme.TEAL,
                BarChart.values(points, StatsPointDTO::getUploads))));
        fill(topModel, value.getTopDocuments());
        fill(recentModel, value.getRecentDocuments());
        footer.setForeground(MainTheme.MUTED);
        footer.setText("Cập nhật lúc " + new SimpleDateFormat("HH:mm dd/MM/yyyy").format(new Date(value.getGeneratedAt()))
                + " • Lượt tải/xem chỉ tính người khác, mỗi người 1 lần/tài liệu trong 24 giờ.");
        cards.show(host, CARD_CONTENT);
    }

    public ContributionStatsDTO getStats() {
        return stats;
    }

    public BarChart chart() {
        return chart;
    }

    /** Test: giá trị đang hiển thị trên các thẻ. */
    public List<String> cardValues() {
        return List.of(sharedValue.getText(), downloadsValue.getText(), viewsValue.getText(), quotaValue.getText());
    }

    public String messageText() {
        return message.getText();
    }

    private static void fill(DefaultListModel<DocumentDTO> model, List<DocumentDTO> documents) {
        model.clear();
        if (documents != null) for (DocumentDTO document : documents) model.addElement(document);
    }

    private static JLabel value() {
        JLabel label = new JLabel("--");
        label.setFont(MainTheme.font(Font.BOLD, 22));
        label.setForeground(MainTheme.NAVY);
        return label;
    }

    private static JLabel detail() {
        JLabel label = new JLabel(" ");
        label.setFont(MainTheme.font(Font.PLAIN, 12));
        label.setForeground(MainTheme.MUTED);
        return label;
    }

    private static JLabel caption(String text) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.BOLD, 15));
        label.setForeground(MainTheme.TEXT);
        return label;
    }

    private static JComponent card(String title, JLabel value, JLabel detail, JComponent extra) {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(18);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(12, 14, 14, 16));
        JLabel caption = new JLabel(title);
        caption.setFont(MainTheme.font(Font.PLAIN, 13));
        caption.setForeground(MainTheme.MUTED);
        for (JComponent component : new JComponent[]{caption, value, detail}) {
            component.setAlignmentX(Component.LEFT_ALIGNMENT);
            // Cho nhãn giãn hết bề rộng thẻ: BoxLayout giữ đúng bề rộng ưu tiên dễ làm cụt chữ cuối.
            component.setMaximumSize(new Dimension(Integer.MAX_VALUE, component.getPreferredSize().height));
        }
        card.add(caption);
        card.add(Box.createVerticalStrut(4));
        card.add(value);
        if (extra != null) {
            extra.setAlignmentX(Component.LEFT_ALIGNMENT);
            extra.setMaximumSize(new Dimension(Integer.MAX_VALUE, 6));
            card.add(Box.createVerticalStrut(6));
            card.add(extra);
        }
        card.add(Box.createVerticalStrut(4));
        card.add(detail);
        return card;
    }

    private static JComponent listCard(String title, DefaultListModel<DocumentDTO> model, String emptyText) {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(18);
        card.setLayout(new BorderLayout(0, 8));
        card.setBorder(new EmptyBorder(12, 14, 14, 16));
        card.add(caption(title), BorderLayout.NORTH);
        JList<DocumentDTO> list = new JList<>(model) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
        list.setCellRenderer(new DocumentRenderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName(title);
        JLabel empty = new JLabel(emptyText, SwingConstants.CENTER);
        empty.setFont(MainTheme.font(Font.PLAIN, 13));
        empty.setForeground(MainTheme.MUTED);
        CardLayout layout = new CardLayout();
        JPanel body = new JPanel(layout);
        body.setOpaque(false);
        body.add(MainTheme.scrollPane(list), "list");
        body.add(empty, "empty");
        Runnable update = () -> layout.show(body, model.isEmpty() ? "empty" : "list");
        model.addListDataListener(new javax.swing.event.ListDataListener() {
            @Override public void intervalAdded(javax.swing.event.ListDataEvent event) { update.run(); }
            @Override public void intervalRemoved(javax.swing.event.ListDataEvent event) { update.run(); }
            @Override public void contentsChanged(javax.swing.event.ListDataEvent event) { update.run(); }
        });
        update.run();
        card.add(body, BorderLayout.CENTER);
        return card;
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static final class DocumentRenderer extends JPanel implements ListCellRenderer<DocumentDTO> {
        private final JLabel title = new JLabel();
        private final JLabel meta = new JLabel();

        DocumentRenderer() {
            super(new BorderLayout(0, 2));
            setBorder(new EmptyBorder(7, 8, 7, 8));
            title.setFont(MainTheme.font(Font.BOLD, 13));
            meta.setFont(MainTheme.font(Font.PLAIN, 12));
            meta.setForeground(MainTheme.MUTED);
            add(title, BorderLayout.NORTH);
            add(meta, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends DocumentDTO> list, DocumentDTO document,
                                                      int index, boolean selected, boolean focused) {
            title.setText(document.getTitle());
            title.setForeground(MainTheme.TEXT);
            StringBuilder text = new StringBuilder();
            if (document.getSubject() != null && !document.getSubject().isBlank()) {
                text.append(document.getSubject()).append(" • ");
            }
            text.append(document.getDownloadCount()).append(" lượt tải");
            if (document.getViewCount() > 0) text.append(" • ").append(document.getViewCount()).append(" lượt xem");
            text.append(" • ").append(new SimpleDateFormat("dd/MM/yyyy").format(new Date(document.getCreatedAt())));
            if (document.isHidden()) text.append(" • Đang bị ẩn");
            meta.setText(text.toString());
            setBackground(selected ? MainTheme.MINT : Color.WHITE);
            setOpaque(true);
            getAccessibleContext().setAccessibleName(document.getTitle() + ", " + text);
            return this;
        }
    }
}
