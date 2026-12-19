package com.studyconnect.server.view;

import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.server.model.dao.DocumentAdminDAO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;

/** Thống kê thư viện tài liệu toàn hệ thống: số liệu tổng, biểu đồ theo thời gian, xếp hạng nhanh. */
public class DocumentStatsPanel extends JPanel {
    public enum Range {
        DAYS("14 ngày gần nhất"), WEEKS("12 tuần gần nhất"), MONTHS("12 tháng gần nhất");

        private final String label;

        Range(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record TopDocument(long id, String title, String uploader, long downloads, long views) {
    }

    public record TopUploader(long userId, String name, long documents, long usedBytes, long downloads) {
    }

    private final JLabel totalValue = value();
    private final JLabel totalDetail = detail();
    private final JLabel storedValue = value();
    private final JLabel storedDetail = detail();
    private final JLabel diskValue = value();
    private final JLabel diskDetail = detail();
    private final JLabel accessValue = value();
    private final JLabel accessDetail = detail();
    private final JLabel issuesValue = value();
    private final JLabel issuesDetail = detail();
    private final JComboBox<Range> rangeBox = new JComboBox<>(Range.values());
    private final BarChartPanel chart = new BarChartPanel();
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton refreshButton = ServerTheme.secondaryButton("Làm mới");
    private final JButton exportButton = ServerTheme.secondaryButton("Xuất CSV biểu đồ");
    private final DefaultTableModel uploadersModel = readOnly("Người dùng", "Tài liệu", "Dung lượng", "Lượt tải");
    private final DefaultTableModel documentsModel = readOnly("ID", "Tài liệu", "Người tải lên", "Lượt tải", "Lượt xem");
    private List<StatsPointDTO> points = List.of();

    public DocumentStatsPanel() {
        super(new BorderLayout(0, 12));
        setBackground(ServerTheme.BACKGROUND);
        setBorder(new EmptyBorder(8, 4, 8, 4));

        JPanel cards = new JPanel(new GridLayout(1, 5, 12, 0));
        cards.setOpaque(false);
        cards.add(card("Tài liệu", totalValue, totalDetail));
        cards.add(card("Dung lượng đang lưu", storedValue, storedDetail));
        cards.add(card("Ổ lưu trữ còn trống", diskValue, diskDetail));
        cards.add(card("Lượt tải / lượt xem", accessValue, accessDetail));
        cards.add(card("Cần chú ý", issuesValue, issuesDetail));

        JPanel chartCard = ServerTheme.card(new BorderLayout(0, 8));
        JPanel chartHeader = new JPanel(new BorderLayout(8, 0));
        chartHeader.setOpaque(false);
        JLabel chartTitle = new JLabel("Tải lên, lượt tải và lượt xem theo thời gian");
        chartTitle.setFont(ServerTheme.font(Font.BOLD, 14));
        chartTitle.setForeground(ServerTheme.TEXT);
        JPanel chartTools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        chartTools.setOpaque(false);
        chartTools.add(rangeBox);
        chartTools.add(exportButton);
        chartTools.add(refreshButton);
        chartHeader.add(chartTitle, BorderLayout.WEST);
        chartHeader.add(chartTools, BorderLayout.EAST);
        chartCard.add(chartHeader, BorderLayout.NORTH);
        chart.setEmptyText("Chưa có hoạt động trong khoảng thời gian này.");
        chartCard.add(chart, BorderLayout.CENTER);

        JPanel tops = new JPanel(new GridLayout(1, 2, 12, 0));
        tops.setOpaque(false);
        tops.add(tableCard("Người tải lên nhiều nhất", uploadersModel, 180, 70, 90, 70));
        tops.add(tableCard("Tài liệu được tải nhiều nhất", documentsModel, 50, 220, 130, 70, 70));
        tops.setPreferredSize(new Dimension(600, 230));

        // Màn hình thấp thì cuộn dọc thay vì ép biểu đồ còn vài pixel.
        ScrollContent content = new ScrollContent();
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.BOTH;
        c.weightx = 1;
        c.insets = new Insets(0, 0, 12, 0);
        c.gridy = 0;
        content.add(cards, c);
        c.gridy = 1;
        c.weighty = 1;
        chartCard.setMinimumSize(new Dimension(320, 260));
        chartCard.setPreferredSize(new Dimension(640, 280));
        content.add(chartCard, c);
        c.gridy = 2;
        c.weighty = 0.6;
        c.insets = new Insets(0, 0, 0, 0);
        tops.setMinimumSize(new Dimension(320, 200));
        content.add(tops, c);
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);

        statusLabel.setFont(ServerTheme.font(Font.PLAIN, 12));
        statusLabel.setForeground(ServerTheme.MUTED);
        add(scroll, BorderLayout.CENTER);
        add(statusLabel, BorderLayout.SOUTH);
    }

    /** Nội dung cuộn dọc: luôn khớp bề rộng khung nhìn, chỉ cuộn khi cao hơn khung nhìn. */
    private static final class ScrollContent extends JPanel implements Scrollable {
        ScrollContent() {
            super(new GridBagLayout());
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(24, visible.height - 48);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport viewport && viewport.getHeight() > getPreferredSize().height;
        }
    }

    public void setRefreshAction(Runnable action) {
        refreshButton.addActionListener(event -> action.run());
        rangeBox.addActionListener(event -> action.run());
    }

    public void setExportAction(Consumer<List<StatsPointDTO>> action) {
        exportButton.addActionListener(event -> action.accept(points));
    }

    public Range getRange() {
        return (Range) rangeBox.getSelectedItem();
    }

    public void setLoading() {
        statusLabel.setForeground(ServerTheme.MUTED);
        statusLabel.setText("Đang tải thống kê...");
    }

    public void showError(String message) {
        statusLabel.setForeground(ServerTheme.DANGER);
        statusLabel.setText(message);
    }

    public void setData(DocumentAdminDAO.Overview overview, long openReports, long usableBytes, long totalBytes,
                        long downloads30Days, boolean detailedStats, List<StatsPointDTO> timeline,
                        List<TopUploader> uploaders, List<TopDocument> documents) {
        totalValue.setText(String.valueOf(overview.total()));
        totalDetail.setText(overview.active() + " hiển thị • " + overview.hidden() + " ẩn • " + overview.deleted()
                + " đã xóa");
        storedValue.setText(ServerTheme.formatBytes(overview.storedBytes()));
        storedDetail.setText(overview.uploaders() + " người tải lên • " + overview.uploadsLast7Days()
                + " tài liệu mới trong 7 ngày");
        if (usableBytes >= 0) {
            diskValue.setText(ServerTheme.formatBytes(usableBytes));
            diskDetail.setText(totalBytes > 0 ? "trên tổng " + ServerTheme.formatBytes(totalBytes) : " ");
            diskValue.setForeground(totalBytes > 0 && usableBytes * 10 < totalBytes ? ServerTheme.DANGER
                    : ServerTheme.NAVY);
        } else {
            diskValue.setText("--");
            diskDetail.setText("Không đọc được ổ lưu trữ");
        }
        accessValue.setText(overview.downloads() + " / " + overview.views());
        accessDetail.setText(detailedStats ? downloads30Days + " lượt tải được tính trong 30 ngày"
                : "Lượt xem cần migration V12");
        issuesValue.setText(openReports + " báo cáo");
        issuesDetail.setText(overview.duplicateGroups() + " nhóm trùng (" + overview.duplicateDocuments() + " tệp)");
        points = timeline == null ? List.of() : List.copyOf(timeline);
        chart.setData(BarChartPanel.labels(points, StatsPointDTO::getLabel), List.of(
                new BarChartPanel.Series("Tải lên", ServerTheme.TEAL, BarChartPanel.values(points, StatsPointDTO::getUploads)),
                new BarChartPanel.Series("Lượt tải", ServerTheme.NAVY,
                        BarChartPanel.values(points, StatsPointDTO::getDownloads)),
                new BarChartPanel.Series("Lượt xem", ServerTheme.INFO,
                        BarChartPanel.values(points, StatsPointDTO::getViews))));
        uploadersModel.setRowCount(0);
        for (TopUploader row : uploaders) {
            uploadersModel.addRow(new Object[]{row.name() + " (#" + row.userId() + ")", row.documents(),
                    ServerTheme.formatBytes(row.usedBytes()), row.downloads()});
        }
        documentsModel.setRowCount(0);
        for (TopDocument row : documents) {
            documentsModel.addRow(new Object[]{row.id(), row.title(), row.uploader(), row.downloads(), row.views()});
        }
        statusLabel.setForeground(ServerTheme.MUTED);
        statusLabel.setText("Cập nhật lúc " + ServerTheme.formatTime(System.currentTimeMillis())
                + (detailedStats ? "" : " • Database chưa có V12: chưa có lượt xem và lượt tải theo thời gian")
                + " • Lượt tải/xem chỉ tính người khác người tải lên, mỗi người 1 lần/tài liệu/24 giờ.");
    }

    public List<StatsPointDTO> getPoints() {
        return points;
    }

    public BarChartPanel chart() {
        return chart;
    }

    private static JLabel value() {
        JLabel label = new JLabel("--");
        label.setFont(ServerTheme.font(Font.BOLD, 22));
        label.setForeground(ServerTheme.NAVY);
        return label;
    }

    private static JLabel detail() {
        JLabel label = new JLabel(" ");
        label.setFont(ServerTheme.font(Font.PLAIN, 12));
        label.setForeground(ServerTheme.MUTED);
        return label;
    }

    private static JPanel card(String title, JLabel value, JLabel detail) {
        JPanel card = ServerTheme.card(new BorderLayout(0, 4));
        JLabel caption = new JLabel(title);
        caption.setFont(ServerTheme.font(Font.PLAIN, 13));
        caption.setForeground(ServerTheme.MUTED);
        card.add(caption, BorderLayout.NORTH);
        card.add(value, BorderLayout.CENTER);
        card.add(detail, BorderLayout.SOUTH);
        return card;
    }

    private static DefaultTableModel readOnly(String... columns) {
        return new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private static JPanel tableCard(String title, DefaultTableModel model, int... widths) {
        JPanel card = ServerTheme.card(new BorderLayout(0, 8));
        JLabel caption = new JLabel(title);
        caption.setFont(ServerTheme.font(Font.BOLD, 14));
        caption.setForeground(ServerTheme.TEXT);
        JTable table = new JTable(model);
        ServerTheme.configureTable(table);
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        card.add(caption, BorderLayout.NORTH);
        card.add(ServerTheme.withEmptyState(new JScrollPane(table), table, "Chưa có dữ liệu",
                "Không có hoạt động trong khoảng thời gian đã chọn."), BorderLayout.CENTER);
        return card;
    }
}
