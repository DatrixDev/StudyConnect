package com.studyconnect.server.view;

import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Bảng dữ liệu dùng chung của GUI Server (spec §38): tìm kiếm, bộ lọc, sắp xếp trên toàn bộ dòng đã lọc, phân trang,
 * làm mới, xem chi tiết (nhấp đúp hoặc Enter), menu chuột phải và trạng thái đang tải / trống / lỗi thống nhất.
 */
public class DataTablePanel<T> extends JPanel {
    private static final String ALL = "Tất cả";
    private static final String CARD_TABLE = "table";
    private static final String CARD_STATE = "state";
    public static final int DEFAULT_PAGE_SIZE = 100;

    private final JTextField searchField = new JTextField();
    private final JPanel filterArea = new JPanel(new WrapLayout(FlowLayout.LEFT, 8, 2));
    private final Map<String, FilterGroup<T>> filterGroups = new LinkedHashMap<>();
    private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final List<JButton> selectionButtons = new ArrayList<>();
    private final JLabel statusLabel = new JLabel(" ");
    private final JLabel pageLabel = new JLabel(" ");
    private final JButton previousPage = ServerTheme.secondaryButton("‹ Trước");
    private final JButton nextPage = ServerTheme.secondaryButton("Sau ›");
    private final CardLayout centerCards = new CardLayout();
    private final JPanel center = new JPanel(centerCards);
    private final StateView stateView = new StateView();
    private final DefaultTableModel model;
    private final JTable table;
    private final Function<T, Object[]> rowMapper;
    private final Function<T, String> searchText;
    private final List<T> items = new ArrayList<>();
    /** Dòng đã qua tìm kiếm và bộ lọc, theo thứ tự sắp xếp hiện tại (mọi trang). */
    private final List<T> visible = new ArrayList<>();
    /** Dòng của trang đang hiển thị (trùng thứ tự với model của bảng). */
    private final List<T> pageItems = new ArrayList<>();
    private final Collator collator = Collator.getInstance(Locale.forLanguageTag("vi"));
    private String emptyText = "Chưa có dữ liệu.";
    private Consumer<T> doubleClickAction;
    private final RowMenu<T> rowMenu;
    private Runnable retryAction;
    private int pageSize = DEFAULT_PAGE_SIZE;
    private int page;
    private int sortColumn = -1;
    private SortOrder sortOrder = SortOrder.UNSORTED;
    private boolean loading;
    private String errorText;

    public DataTablePanel(String[] columns, Function<T, Object[]> rowMapper,
                          Function<T, String> searchText, String searchHint) {
        this.rowMapper = Objects.requireNonNull(rowMapper);
        this.searchText = searchText;
        this.model = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int column) {
                for (int row = 0; row < getRowCount(); row++) {
                    Object value = getValueAt(row, column);
                    if (value instanceof Icon) return Icon.class;
                    if (value != null) return value instanceof Number ? value.getClass() : Object.class;
                }
                return Object.class;
            }
        };
        this.table = new JTable(model);

        setLayout(new BorderLayout(0, 10));
        setBackground(ServerTheme.BACKGROUND);
        setBorder(new EmptyBorder(8, 4, 8, 4));

        JPanel toolbar = ServerTheme.card(new BorderLayout(10, 0));
        filterArea.setOpaque(false);
        if (searchText != null) {
            searchField.putClientProperty("JTextField.placeholderText", searchHint);
            searchField.putClientProperty("JTextField.showClearButton", true);
            searchField.setPreferredSize(new Dimension(260, 36));
            searchField.getAccessibleContext().setAccessibleName("Tìm kiếm");
            filterArea.add(searchField);
        }
        actions.setOpaque(false);
        toolbar.add(filterArea, BorderLayout.CENTER);
        toolbar.add(actions, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);

        ServerTheme.configureTable(table);
        table.setRowSorter(new PageSorter());
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        center.setOpaque(false);
        JScrollPane scroll = new JScrollPane(table);
        center.add(scroll, CARD_TABLE);
        JPanel stateHost = ServerTheme.card(new BorderLayout());
        stateHost.add(stateView, BorderLayout.CENTER);
        center.add(stateHost, CARD_STATE);
        add(center, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(10, 0));
        footer.setOpaque(false);
        statusLabel.setFont(ServerTheme.font(Font.PLAIN, 12));
        statusLabel.setForeground(ServerTheme.MUTED);
        pageLabel.setFont(ServerTheme.font(Font.PLAIN, 12));
        pageLabel.setForeground(ServerTheme.MUTED);
        JPanel pager = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        pager.setOpaque(false);
        pager.add(pageLabel);
        pager.add(previousPage);
        pager.add(nextPage);
        previousPage.addActionListener(event -> showPage(page - 1));
        nextPage.addActionListener(event -> showPage(page + 1));
        footer.add(statusLabel, BorderLayout.CENTER);
        footer.add(pager, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { applyFilters(); }
            public void removeUpdate(DocumentEvent event) { applyFilters(); }
            public void changedUpdate(DocumentEvent event) { applyFilters(); }
        });
        table.getSelectionModel().addListSelectionListener(event -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                T selected = getSelected();
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event) && selected != null
                        && doubleClickAction != null) {
                    doubleClickAction.accept(selected);
                }
            }

        });
        rowMenu = RowMenu.install(table, this::getSelected, () -> doubleClickAction);
        render();
    }

    public void addFilter(String name, Predicate<T> predicate) {
        addFilter("", name, predicate);
    }

    
    public void addFilter(String group, String name, Predicate<T> predicate) {
        FilterGroup<T> filterGroup = filterGroups.computeIfAbsent(group, ignored -> {
            FilterGroup<T> created = new FilterGroup<>(group.isEmpty() ? ALL : group);
            created.box.addActionListener(event -> applyFilters());
            filterArea.add(created.box);
            return created;
        });
        filterGroup.options.put(name, predicate);
        filterGroup.box.addItem(name);
    }

    /**
     * Thêm nút thao tác. Thao tác cần dòng được chọn cũng xuất hiện trong menu chuột phải; nút "Làm mới…" được dùng làm
     * thao tác "Thử lại" khi tải lỗi.
     */
    public JButton addAction(String text, boolean primary, boolean needsSelection, Consumer<T> action) {
        JButton button = primary ? ServerTheme.primaryButton(text) : ServerTheme.secondaryButton(text);
        button.addActionListener(event -> action.accept(getSelected()));
        if (needsSelection) {
            selectionButtons.add(button);
            button.setEnabled(false);
            rowMenu.addEntry(text, action, button);
        } else if (retryAction == null && text.startsWith("Làm mới")) {
            retryAction = button::doClick;
        }
        actions.add(button);
        return button;
    }

    /** Thao tác chạy khi bấm "Thử lại" sau lỗi tải (mặc định là nút "Làm mới" nếu có). */
    public void setRetryAction(Runnable action) {
        retryAction = action;
        updateView();
    }

    /** Thêm điều khiển (ví dụ ô chọn khoảng thời gian) vào thanh công cụ, cạnh ô tìm kiếm và bộ lọc. */
    public void addToolbarComponent(JComponent component) {
        filterArea.add(component);
    }

    /** Gọi khi dòng được chọn thay đổi (null khi bỏ chọn). */
    public void addSelectionListener(Consumer<T> listener) {
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) listener.accept(getSelected());
        });
    }

    public void setDoubleClickAction(Consumer<T> action) {
        doubleClickAction = action;
    }

    public void setEmptyText(String text) {
        emptyText = text;
        updateView();
    }

    public void setColumnWidths(int... widths) {
        for (int index = 0; index < widths.length && index < table.getColumnCount(); index++) {
            table.getColumnModel().getColumn(index).setPreferredWidth(widths[index]);
        }
    }

    /** Dựng lại các dòng của trang hiện tại (ví dụ khi ảnh đại diện tải xong), giữ dòng đang chọn. */
    public void refreshRows() {
        Object key = selectedKey();
        render();
        restoreSelection(key);
    }

    /** Số dòng mỗi trang (10–1000). */
    public void setPageSize(int size) {
        pageSize = Math.max(10, Math.min(1000, size));
        page = 0;
        render();
    }

    public void setItems(List<T> newItems) {
        Object selectedKey = selectedKey();
        items.clear();
        if (newItems != null) items.addAll(newItems);
        loading = false;
        errorText = null;
        statusLabel.setForeground(ServerTheme.MUTED);
        applyFilters(false);
        restoreSelection(selectedKey);
    }

    public List<T> getItems() {
        return new ArrayList<>(items);
    }

    /** Mọi dòng khớp tìm kiếm và bộ lọc (mọi trang), theo thứ tự sắp xếp hiện tại. */
    public List<T> getVisibleItems() {
        return new ArrayList<>(visible);
    }

    /** Tên cột, dùng khi xuất CSV. */
    public List<String> columnNames() {
        List<String> names = new ArrayList<>();
        for (int column = 0; column < model.getColumnCount(); column++) names.add(model.getColumnName(column));
        return names;
    }

    /** Giá trị các dòng khớp tìm kiếm và bộ lọc (mọi trang), theo thứ tự sắp xếp trên bảng; dùng khi xuất CSV. */
    public List<Object[]> visibleRowValues() {
        List<Object[]> rows = new ArrayList<>();
        for (T item : visible) rows.add(rowMapper.apply(item));
        return rows;
    }

    public T getSelected() {
        int row = table.getSelectedRow();
        if (row < 0) return null;
        int modelRow = table.convertRowIndexToModel(row);
        return modelRow >= 0 && modelRow < pageItems.size() ? pageItems.get(modelRow) : null;
    }

    public void setLoading(boolean value) {
        loading = value;
        if (value) {
            errorText = null;
            statusLabel.setForeground(ServerTheme.MUTED);
            statusLabel.setText("Đang tải dữ liệu...");
        }
        updateView();
    }

    /** Lỗi tải: khi chưa có dữ liệu thì hiện ở giữa bảng kèm "Thử lại"; nếu đã có, giữ dữ liệu cũ và báo ở chân bảng. */
    public void showError(String message) {
        loading = false;
        errorText = message == null || message.isBlank() ? "Không thể tải dữ liệu." : message;
        statusLabel.setForeground(ServerTheme.DANGER);
        statusLabel.setText("Lỗi: " + errorText);
        updateView();
    }

    public void setStatus(String message) {
        statusLabel.setForeground(ServerTheme.MUTED);
        statusLabel.setText(message);
    }

    /** Trạng thái đang hiển thị ở giữa bảng (null khi đang hiện bảng). Dùng cho test. */
    StateView.Kind centerState() {
        return center.getComponent(0).isVisible() ? null : stateView.kind();
    }

    /** Menu chuột phải cho dòng đang chọn (null khi không có mục nào). Dùng cho test. */
    JPopupMenu rowMenu() {
        return rowMenu.populate() ? rowMenu : null;
    }

    JTable table() {
        return table;
    }

    int currentPage() {
        return page;
    }

    int pageCount() {
        return Math.max(1, (visible.size() + pageSize - 1) / pageSize);
    }

    private void applyFilters() {
        applyFilters(true);
    }

    private void applyFilters(boolean resetPage) {
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        visible.clear();
        for (T item : items) {
            if (!matchesFilters(item)) continue;
            if (!query.isEmpty() && searchText != null) {
                String text = searchText.apply(item);
                if (text == null || !text.toLowerCase(Locale.ROOT).contains(query)) continue;
            }
            visible.add(item);
        }
        sortVisible();
        if (resetPage) page = 0;
        render();
    }

    private boolean matchesFilters(T item) {
        for (FilterGroup<T> group : filterGroups.values()) {
            Predicate<T> predicate = group.options.get(String.valueOf(group.box.getSelectedItem()));
            if (predicate != null && !predicate.test(item)) return false;
        }
        return true;
    }

    private void sortVisible() {
        if (sortColumn < 0 || sortOrder == SortOrder.UNSORTED) return;
        int column = sortColumn;
        Comparator<T> comparator = (left, right) -> compareValues(value(left, column), value(right, column));
        visible.sort(sortOrder == SortOrder.DESCENDING ? comparator.reversed() : comparator);
    }

    private Object value(T item, int column) {
        Object[] row = rowMapper.apply(item);
        return row != null && column < row.length ? row[column] : null;
    }

    private int compareValues(Object left, Object right) {
        if (left == null || right == null) return left == null ? (right == null ? 0 : -1) : 1;
        if (left instanceof Number a && right instanceof Number b) return Double.compare(a.doubleValue(), b.doubleValue());
        return collator.compare(String.valueOf(left), String.valueOf(right));
    }

    private void showPage(int requested) {
        page = Math.max(0, Math.min(requested, pageCount() - 1));
        render();
    }

    private void render() {
        page = Math.max(0, Math.min(page, pageCount() - 1));
        pageItems.clear();
        int from = page * pageSize;
        int to = Math.min(visible.size(), from + pageSize);
        if (from < to) pageItems.addAll(visible.subList(from, to));
        model.setRowCount(0);
        for (T item : pageItems) model.addRow(rowMapper.apply(item));
        if (errorText == null && !loading) {
            if (items.isEmpty()) {
                statusLabel.setText(emptyText);
            } else {
                statusLabel.setText("Hiển thị " + visible.size() + " / " + items.size() + " dòng");
            }
        }
        boolean paged = visible.size() > pageSize;
        pageLabel.setText(paged ? "Trang " + (page + 1) + " / " + pageCount() : " ");
        previousPage.setVisible(paged);
        nextPage.setVisible(paged);
        previousPage.setEnabled(page > 0);
        nextPage.setEnabled(page < pageCount() - 1);
        updateView();
        updateButtons();
    }

    private void updateView() {
        boolean showState;
        if (!items.isEmpty() && !visible.isEmpty()) {
            showState = false;
        } else if (errorText != null && items.isEmpty()) {
            showState = true;
            stateView.showError(errorText, retryAction);
        } else if (loading && items.isEmpty()) {
            showState = true;
            stateView.showLoading("Đang tải dữ liệu...");
        } else if (items.isEmpty()) {
            showState = true;
            stateView.showEmpty(stripPeriod(emptyText), null);
        } else {
            showState = true;
            stateView.showEmpty("Không có dòng nào khớp", "Thử từ khóa khác hoặc bỏ bớt bộ lọc.",
                    "Xóa tìm kiếm và bộ lọc", this::clearFilters);
        }
        centerCards.show(center, showState ? CARD_STATE : CARD_TABLE);
    }

    private void clearFilters() {
        for (FilterGroup<T> group : filterGroups.values()) {
            if (group.box.getItemCount() > 0) group.box.setSelectedIndex(0);
        }
        searchField.setText("");
        applyFilters();
    }

    private static String stripPeriod(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        return trimmed.endsWith(".") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private Object selectedKey() {
        int row = table.getSelectedRow();
        return row < 0 ? null : model.getValueAt(table.convertRowIndexToModel(row), 0);
    }

    private void restoreSelection(Object key) {
        if (key == null) return;
        for (int row = 0; row < model.getRowCount(); row++) {
            if (key.equals(model.getValueAt(row, 0))) {
                int viewRow = table.convertRowIndexToView(row);
                if (viewRow >= 0) table.setRowSelectionInterval(viewRow, viewRow);
                return;
            }
        }
    }

    private void updateButtons() {
        boolean selected = getSelected() != null;
        for (JButton button : selectionButtons) button.setEnabled(selected);
    }

    /**
     * Sắp xếp theo cột trên toàn bộ dòng đã lọc rồi mới chia trang. Bộ sắp xếp này chỉ báo khóa sắp xếp cho tiêu đề bảng
     * (mũi tên); thứ tự thật do {@link #sortVisible()} tính, nên chỉ số dòng của bảng trùng với {@link #pageItems}.
     */
    private final class PageSorter extends RowSorter<TableModel> {
        @Override
        public TableModel getModel() {
            return model;
        }

        @Override
        public void toggleSortOrder(int column) {
            if (column == sortColumn) {
                sortOrder = switch (sortOrder) {
                    case ASCENDING -> SortOrder.DESCENDING;
                    case DESCENDING -> SortOrder.UNSORTED;
                    default -> SortOrder.ASCENDING;
                };
            } else {
                sortColumn = column;
                sortOrder = SortOrder.ASCENDING;
            }
            Object key = selectedKey();
            applyFilters(true);
            restoreSelection(key);
            fireSortOrderChanged();
        }

        @Override
        public int convertRowIndexToModel(int index) {
            return index;
        }

        @Override
        public int convertRowIndexToView(int index) {
            return index;
        }

        @Override
        public void setSortKeys(List<? extends SortKey> keys) {
            if (keys == null || keys.isEmpty()) {
                sortColumn = -1;
                sortOrder = SortOrder.UNSORTED;
            } else {
                sortColumn = keys.get(0).getColumn();
                sortOrder = keys.get(0).getSortOrder();
            }
            applyFilters(true);
            fireSortOrderChanged();
        }

        @Override
        public List<? extends SortKey> getSortKeys() {
            return sortColumn < 0 || sortOrder == SortOrder.UNSORTED ? List.of()
                    : List.of(new SortKey(sortColumn, sortOrder));
        }

        @Override
        public int getViewRowCount() {
            return model.getRowCount();
        }

        @Override
        public int getModelRowCount() {
            return model.getRowCount();
        }

        @Override
        public void modelStructureChanged() {
        }

        @Override
        public void allRowsChanged() {
        }

        @Override
        public void rowsInserted(int firstRow, int endRow) {
        }

        @Override
        public void rowsDeleted(int firstRow, int endRow) {
        }

        @Override
        public void rowsUpdated(int firstRow, int endRow) {
        }

        @Override
        public void rowsUpdated(int firstRow, int endRow, int column) {
        }
    }

    private static final class FilterGroup<T> {
        private final JComboBox<String> box = new JComboBox<>();
        private final Map<String, Predicate<T>> options = new LinkedHashMap<>();

        private FilterGroup(String allLabel) {
            box.addItem(allLabel);
        }
    }
}
