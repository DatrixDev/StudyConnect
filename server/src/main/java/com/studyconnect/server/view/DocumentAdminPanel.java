package com.studyconnect.server.view;

import com.studyconnect.common.ui.StateView;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.server.model.dao.DocumentAdminDAO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Thư viện tài liệu cho quản trị: lọc, sắp xếp và phân trang ở database (không tải toàn bộ bảng). */
public class DocumentAdminPanel extends JPanel {
    public static final int[] PAGE_SIZES = {50, 100, 200};
    private static final String[] COLUMNS = {"ID", "Tiêu đề", "Tên tệp", "Loại", "Dung lượng", "Người tải lên",
            "Chia sẻ", "Trạng thái", "Tải", "Xem", "Báo cáo", "Trùng", "Trên đĩa", "Tải lên lúc"};

    public record Row(DocumentAdminDAO.LibraryRow document, boolean onDisk) {
    }

    private final JTextField searchField = new JTextField();
    private final JComboBox<String> statusBox = new JComboBox<>(new String[]{"Mọi trạng thái", "Hiển thị", "Bị ẩn",
            "Đã xóa (mềm)"});
    private final JComboBox<String> kindBox = new JComboBox<>();
    private final JComboBox<String> visibilityBox = new JComboBox<>(new String[]{"Mọi phạm vi", "Công khai",
            "Nhóm học tập"});
    private final JComboBox<DocumentAdminDAO.Sort> sortBox = new JComboBox<>(DocumentAdminDAO.Sort.values());
    private final JCheckBox duplicatesOnly = new JCheckBox("Chỉ tài liệu trùng");
    private final JCheckBox reportedOnly = new JCheckBox("Chỉ tài liệu bị báo cáo");
    private final JLabel uploaderChip = new JLabel();
    private final JButton clearUploader = ServerTheme.secondaryButton("Bỏ lọc người dùng");
    private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final List<JButton> selectionButtons = new ArrayList<>();
    private final DefaultTableModel model = new DefaultTableModel(COLUMNS, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(model);
    private final CardLayout centerCards = new CardLayout();
    private final JPanel center = new JPanel(centerCards);
    private final StateView stateView = new StateView();
    private final RowMenu<Row> rowMenu;
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton previousButton = ServerTheme.secondaryButton("‹ Trang trước");
    private final JButton nextButton = ServerTheme.secondaryButton("Trang sau ›");
    private final JComboBox<Integer> pageSizeBox = new JComboBox<>();
    private final Timer searchTimer;
    private final List<Row> rows = new ArrayList<>();

    private Consumer<DocumentAdminDAO.Filter> queryListener;
    private Consumer<Row> doubleClickAction;
    private long uploaderId;
    private int offset;
    private long total;

    public DocumentAdminPanel() {
        super(new BorderLayout(0, 10));
        setBackground(ServerTheme.BACKGROUND);
        setBorder(new EmptyBorder(8, 4, 8, 4));
        kindBox.addItem("Mọi loại tệp");
        for (String kind : DocumentFormats.kinds()) kindBox.addItem(DocumentFormats.kindLabel(kind));
        for (int size : PAGE_SIZES) pageSizeBox.addItem(size);
        pageSizeBox.setToolTipText("Số dòng mỗi trang");
        searchTimer = new Timer(350, event -> requery(0));
        searchTimer.setRepeats(false);

        JPanel toolbar = ServerTheme.card(new BorderLayout(10, 8));
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        filters.setOpaque(false);
        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        options.setOpaque(false);
        searchField.putClientProperty("JTextField.placeholderText", "Tiêu đề, tên tệp, môn, người tải lên, SHA-256...");
        searchField.setPreferredSize(new Dimension(280, 36));
        searchField.getAccessibleContext().setAccessibleName("Tìm tài liệu");
        filters.add(searchField);
        filters.add(statusBox);
        filters.add(kindBox);
        filters.add(visibilityBox);
        filters.add(sortBox);
        duplicatesOnly.setOpaque(false);
        reportedOnly.setOpaque(false);
        options.add(duplicatesOnly);
        options.add(reportedOnly);
        uploaderChip.setForeground(ServerTheme.TEAL_DARK);
        uploaderChip.setFont(ServerTheme.font(Font.BOLD, 12));
        options.add(uploaderChip);
        options.add(clearUploader);
        uploaderChip.setVisible(false);
        clearUploader.setVisible(false);
        actions.setOpaque(false);
        toolbar.add(filters, BorderLayout.NORTH);
        toolbar.add(options, BorderLayout.CENTER);
        toolbar.add(actions, BorderLayout.SOUTH);
        add(toolbar, BorderLayout.NORTH);

        ServerTheme.configureTable(table);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        int[] widths = {50, 230, 160, 50, 80, 130, 120, 80, 45, 45, 55, 50, 60, 130};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        center.setOpaque(false);
        center.add(new JScrollPane(table), "table");
        JPanel stateHost = ServerTheme.card(new BorderLayout());
        stateHost.add(stateView, BorderLayout.CENTER);
        center.add(stateHost, "state");
        add(center, BorderLayout.CENTER);
        rowMenu = RowMenu.install(table, this::getSelected, () -> doubleClickAction);

        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);
        statusLabel.setFont(ServerTheme.font(Font.PLAIN, 12));
        statusLabel.setForeground(ServerTheme.MUTED);
        JPanel paging = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        paging.setOpaque(false);
        paging.add(new JLabel("Mỗi trang:"));
        paging.add(pageSizeBox);
        paging.add(previousButton);
        paging.add(nextButton);
        footer.add(statusLabel, BorderLayout.CENTER);
        footer.add(paging, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        });
        for (JComboBox<?> box : List.of(statusBox, kindBox, visibilityBox, sortBox, pageSizeBox)) {
            box.addActionListener(event -> requery(0));
        }
        duplicatesOnly.addActionListener(event -> requery(0));
        reportedOnly.addActionListener(event -> requery(0));
        clearUploader.addActionListener(event -> setUploaderFilter(0, null));
        previousButton.addActionListener(event -> requery(Math.max(0, offset - pageSize())));
        nextButton.addActionListener(event -> requery(offset + pageSize()));
        table.getSelectionModel().addListSelectionListener(event -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                Row selected = getSelected();
                if (event.getClickCount() == 2 && selected != null && doubleClickAction != null) {
                    doubleClickAction.accept(selected);
                }
            }
        });
        updatePaging();
    }

    public void setQueryListener(Consumer<DocumentAdminDAO.Filter> listener) {
        this.queryListener = listener;
    }

    public void setDoubleClickAction(Consumer<Row> action) {
        this.doubleClickAction = action;
    }

    public JButton addAction(String text, boolean primary, boolean needsSelection, Consumer<Row> action) {
        JButton button = primary ? ServerTheme.primaryButton(text) : ServerTheme.secondaryButton(text);
        button.addActionListener(event -> action.accept(getSelected()));
        if (needsSelection) {
            selectionButtons.add(button);
            button.setEnabled(false);
            rowMenu.addEntry(text, action, button);
        }
        actions.add(button);
        return button;
    }

    /** Lọc theo một người tải lên (mở từ tab Dung lượng & quota). */
    public void setUploaderFilter(long userId, String label) {
        uploaderId = Math.max(0, userId);
        uploaderChip.setText(uploaderId > 0 ? "Người tải lên: " + label : "");
        uploaderChip.setVisible(uploaderId > 0);
        clearUploader.setVisible(uploaderId > 0);
        requery(0);
    }

    /** Tìm theo SHA-256 (mở từ tab Tài liệu trùng lặp). */
    public void showHash(String sha256) {
        statusBox.setSelectedIndex(0);
        duplicatesOnly.setSelected(false);
        searchField.setText(sha256);
        searchTimer.stop();
        requery(0);
    }

    public void requery(int newOffset) {
        offset = Math.max(0, newOffset);
        if (queryListener != null) queryListener.accept(currentFilter());
    }

    public void refresh() {
        requery(offset);
    }

    public DocumentAdminDAO.Filter currentFilter() {
        String status = switch (statusBox.getSelectedIndex()) {
            case 1 -> "ACTIVE";
            case 2 -> "HIDDEN";
            case 3 -> "DELETED";
            default -> null;
        };
        String kind = kindBox.getSelectedIndex() <= 0 ? null : DocumentFormats.kinds().get(kindBox.getSelectedIndex() - 1);
        String visibility = switch (visibilityBox.getSelectedIndex()) {
            case 1 -> "PUBLIC";
            case 2 -> "STUDY_GROUP";
            default -> null;
        };
        String text = searchField.getText().strip();
        return new DocumentAdminDAO.Filter(text.isEmpty() ? null : text, status, kind, visibility,
                duplicatesOnly.isSelected(), reportedOnly.isSelected(), uploaderId,
                (DocumentAdminDAO.Sort) sortBox.getSelectedItem(), offset, pageSize());
    }

    private int pageSize() {
        Object value = pageSizeBox.getSelectedItem();
        return value instanceof Integer size ? size : PAGE_SIZES[0];
    }

    public void setLoading() {
        statusLabel.setForeground(ServerTheme.MUTED);
        statusLabel.setText("Đang tải dữ liệu...");
        if (rows.isEmpty()) {
            stateView.showLoading("Đang tải tài liệu...");
            showState();
        }
    }

    public void showError(String message) {
        rows.clear();
        model.setRowCount(0);
        String text = message == null ? "Không thể tải dữ liệu." : message;
        statusLabel.setForeground(ServerTheme.DANGER);
        statusLabel.setText(text);
        stateView.showError(text, () -> requery(offset));
        showState();
        updateButtons();
    }

    /** Trạng thái đang hiện ở giữa (null khi đang hiện bảng). Dùng cho test. */
    StateView.Kind centerState() {
        return center.getComponent(0).isVisible() ? null : stateView.kind();
    }

    JPopupMenu rowMenu() {
        return rowMenu.populate() ? rowMenu : null;
    }

    private void showState() {
        centerCards.show(center, "state");
    }

    public void setPage(List<Row> page, long totalRows, int pageOffset) {
        long selectedId = getSelected() == null ? -1 : getSelected().document().id();
        rows.clear();
        if (page != null) rows.addAll(page);
        total = Math.max(0, totalRows);
        offset = Math.max(0, pageOffset);
        model.setRowCount(0);
        int restore = -1;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            model.addRow(values(row));
            if (row.document().id() == selectedId) restore = i;
        }
        if (restore >= 0) table.getSelectionModel().setSelectionInterval(restore, restore);
        if (rows.isEmpty()) {
            stateView.showEmpty("Không có tài liệu nào khớp bộ lọc",
                    "Thử bỏ bớt bộ lọc. Nếu thư viện chưa từng có dữ liệu, hãy kiểm tra migration V9 đã được áp dụng.");
            showState();
        } else {
            centerCards.show(center, "table");
        }
        updatePaging();
        updateButtons();
    }

    public static Object[] values(Row row) {
        DocumentAdminDAO.LibraryRow doc = row.document();
        return new Object[]{doc.id(), doc.title(), doc.originalName(), DocumentFormats.kindLabel(doc.fileKind()),
                ServerTheme.formatBytes(doc.sizeBytes()), doc.uploaderName(), shareText(doc),
                ContentPanel.documentStatusText(doc.status()), doc.downloads(), doc.views(), doc.openReports(),
                doc.duplicates(), row.onDisk() ? "Có" : "Thiếu", ServerTheme.formatTime(doc.createdAt())};
    }

    public static String shareText(DocumentAdminDAO.LibraryRow doc) {
        return "STUDY_GROUP".equals(doc.visibility())
                ? "Nhóm: " + (doc.groupName() == null ? "--" : doc.groupName()) : "Công khai";
    }

    public static List<String> columnNames() {
        return List.of(COLUMNS);
    }

    public static String detail(DocumentAdminDAO.LibraryRow doc, DocumentAdminDAO.AccessSummary access,
                                List<DocumentAdminDAO.LibraryRow> sameHash) {
        StringBuilder text = new StringBuilder()
                .append("Tài liệu #").append(doc.id()).append(": ").append(doc.title())
                .append("\nMôn học: ").append(doc.subject())
                .append("\nTệp: ").append(doc.originalName()).append(" (").append(doc.mimeType()).append(", ")
                .append(ServerTheme.formatBytes(doc.sizeBytes())).append(")")
                .append("\nTên lưu trữ: ").append(doc.storedName())
                .append("\nSHA-256: ").append(doc.sha256())
                .append("\nNgười tải lên: ").append(doc.uploaderName()).append(" (#").append(doc.uploaderId()).append(")")
                .append("\nChia sẻ: ").append(shareText(doc))
                .append("\nTrạng thái: ").append(ContentPanel.documentStatusText(doc.status()))
                .append("\nTải lên lúc: ").append(ServerTheme.formatTime(doc.createdAt()))
                .append("\nCập nhật lúc: ").append(ServerTheme.formatTime(doc.updatedAt()))
                .append("\n\nLượt tải được tính: ").append(doc.downloads())
                .append("\nLượt xem được tính: ").append(doc.views())
                .append("\nBáo cáo đang mở: ").append(doc.openReports());
        if (access != null) {
            text.append("\nSố người đã tải (được tính): ").append(access.uniqueDownloaders())
                    .append("\nTổng số lần tải (cả lượt không được tính): ").append(access.downloadEvents())
                    .append("\nLần tải gần nhất: ").append(ServerTheme.formatTime(access.lastDownloadAt()))
                    .append("\nSố người đã xem: ").append(access.uniqueViewers());
        }
        text.append("\n\nBản trùng SHA-256 (chưa xóa): ");
        if (sameHash == null || sameHash.isEmpty()) {
            text.append("không có");
        } else {
            for (DocumentAdminDAO.LibraryRow other : sameHash) {
                text.append("\n  • #").append(other.id()).append(" ").append(other.title()).append(" — ")
                        .append(other.uploaderName()).append(", ").append(ContentPanel.documentStatusText(other.status()));
            }
        }
        text.append("\n\nLưu ý: SHA-256 chỉ dùng để phát hiện tệp trùng, không thay cho kiểm tra quyền truy cập.");
        return text.toString();
    }

    public Row getSelected() {
        int row = table.getSelectedRow();
        if (row < 0) return null;
        int modelRow = table.convertRowIndexToModel(row);
        return modelRow >= 0 && modelRow < rows.size() ? rows.get(modelRow) : null;
    }

    public List<Row> getRows() {
        return new ArrayList<>(rows);
    }

    public long getTotal() {
        return total;
    }

    /** Test: chọn dòng theo thứ tự. */
    public void selectRow(int index) {
        table.getSelectionModel().setSelectionInterval(index, index);
    }

    private void updatePaging() {
        int size = pageSize();
        long pages = Math.max(1, (total + size - 1) / size);
        long page = Math.min(pages, offset / size + 1);
        previousButton.setEnabled(offset > 0);
        nextButton.setEnabled(offset + size < total);
        statusLabel.setForeground(ServerTheme.MUTED);
        statusLabel.setText(total == 0 ? "Không có tài liệu nào khớp bộ lọc (hoặc chưa áp dụng migration V9)."
                : "Trang " + page + "/" + pages + " • " + total + " tài liệu");
    }

    private void updateButtons() {
        boolean selected = getSelected() != null;
        for (JButton button : selectionButtons) button.setEnabled(selected);
    }
}
