package com.studyconnect.server.view;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;


public class DataTablePanel<T> extends JPanel {
    private static final String ALL = "Tất cả";

    private final JTextField searchField = new JTextField();
    private final JPanel filterArea = new JPanel(new WrapLayout(FlowLayout.LEFT, 8, 2));
    private final Map<String, FilterGroup<T>> filterGroups = new LinkedHashMap<>();
    private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final List<JButton> selectionButtons = new ArrayList<>();
    private final JLabel statusLabel = new JLabel(" ");
    private final DefaultTableModel model;
    private final JTable table;
    private final Function<T, Object[]> rowMapper;
    private final Function<T, String> searchText;
    private final List<T> items = new ArrayList<>();
    private final List<T> visible = new ArrayList<>();
    private String emptyText = "Chưa có dữ liệu.";
    private Consumer<T> doubleClickAction;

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
            searchField.setPreferredSize(new Dimension(260, 36));
            filterArea.add(searchField);
        }
        actions.setOpaque(false);
        toolbar.add(filterArea, BorderLayout.CENTER);
        toolbar.add(actions, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);

        ServerTheme.configureTable(table);
        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        add(new JScrollPane(table), BorderLayout.CENTER);

        statusLabel.setFont(ServerTheme.font(Font.PLAIN, 12));
        statusLabel.setForeground(ServerTheme.MUTED);
        add(statusLabel, BorderLayout.SOUTH);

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
                if (event.getClickCount() == 2 && selected != null && doubleClickAction != null) {
                    doubleClickAction.accept(selected);
                }
            }
        });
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

    
    public JButton addAction(String text, boolean primary, boolean needsSelection, Consumer<T> action) {
        JButton button = primary ? ServerTheme.primaryButton(text) : ServerTheme.secondaryButton(text);
        button.addActionListener(event -> action.accept(getSelected()));
        if (needsSelection) {
            selectionButtons.add(button);
            button.setEnabled(false);
        }
        actions.add(button);
        return button;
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
    }

    public void setColumnWidths(int... widths) {
        for (int index = 0; index < widths.length && index < table.getColumnCount(); index++) {
            table.getColumnModel().getColumn(index).setPreferredWidth(widths[index]);
        }
    }

    public void setItems(List<T> newItems) {
        Object selectedKey = selectedKey();
        items.clear();
        if (newItems != null) items.addAll(newItems);
        statusLabel.setForeground(ServerTheme.MUTED);
        applyFilters();
        restoreSelection(selectedKey);
    }

    public List<T> getItems() {
        return new ArrayList<>(items);
    }

    
    public List<T> getVisibleItems() {
        return new ArrayList<>(visible);
    }

    /** Tên cột, dùng khi xuất CSV. */
    public List<String> columnNames() {
        List<String> names = new ArrayList<>();
        for (int column = 0; column < model.getColumnCount(); column++) names.add(model.getColumnName(column));
        return names;
    }

    /** Các dòng đang hiển thị theo đúng thứ tự sắp xếp trên bảng (đã áp dụng tìm kiếm và bộ lọc). */
    public List<Object[]> visibleRowValues() {
        List<Object[]> rows = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            int modelRow = table.convertRowIndexToModel(row);
            if (modelRow >= 0 && modelRow < visible.size()) rows.add(rowMapper.apply(visible.get(modelRow)));
        }
        return rows;
    }

    public T getSelected() {
        int row = table.getSelectedRow();
        if (row < 0) return null;
        int modelRow = table.convertRowIndexToModel(row);
        return modelRow >= 0 && modelRow < visible.size() ? visible.get(modelRow) : null;
    }

    public void setLoading(boolean loading) {
        if (loading) {
            statusLabel.setForeground(ServerTheme.MUTED);
            statusLabel.setText("Đang tải dữ liệu...");
        }
    }

    public void showError(String message) {
        statusLabel.setForeground(ServerTheme.DANGER);
        statusLabel.setText(message == null ? "Không thể tải dữ liệu." : message);
    }

    public void setStatus(String message) {
        statusLabel.setForeground(ServerTheme.MUTED);
        statusLabel.setText(message);
    }

    private void applyFilters() {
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
        model.setRowCount(0);
        for (T item : visible) model.addRow(rowMapper.apply(item));
        if (items.isEmpty()) {
            statusLabel.setText(emptyText);
        } else {
            statusLabel.setText("Hiển thị " + visible.size() + " / " + items.size() + " dòng");
        }
        updateButtons();
    }

    private boolean matchesFilters(T item) {
        for (FilterGroup<T> group : filterGroups.values()) {
            Predicate<T> predicate = group.options.get(String.valueOf(group.box.getSelectedItem()));
            if (predicate != null && !predicate.test(item)) return false;
        }
        return true;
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

    private static final class FilterGroup<T> {
        private final JComboBox<String> box = new JComboBox<>();
        private final Map<String, Predicate<T>> options = new LinkedHashMap<>();

        private FilterGroup(String allLabel) {
            box.addItem(allLabel);
        }
    }
}
