package com.studyconnect.server.view;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Menu chuột phải (hoặc Shift+F10 / phím Menu) và phím Enter cho bảng dữ liệu của GUI Server (spec §38): "Xem chi tiết"
 * và các thao tác trên dòng đang chọn. Mỗi mục đi theo nút tương ứng trên thanh công cụ (ẩn theo quyền thì không hiện,
 * bị vô hiệu thì mờ), nên menu không mở được thao tác mà nút không cho phép.
 */
final class RowMenu<T> extends JPopupMenu {
    static final String OPEN_DETAIL = "studyconnect.openDetail";

    private record Entry<T>(String text, Consumer<T> action, JButton button) {
    }

    private final Supplier<T> selection;
    private final Supplier<Consumer<T>> detail;
    private final List<Entry<T>> entries = new ArrayList<>();

    private RowMenu(Supplier<T> selection, Supplier<Consumer<T>> detail) {
        this.selection = selection;
        this.detail = detail;
    }

    /** Gắn menu, chọn dòng khi nhấp chuột phải và phím Enter mở chi tiết. */
    static <T> RowMenu<T> install(JTable table, Supplier<T> selection, Supplier<Consumer<T>> detail) {
        RowMenu<T> menu = new RowMenu<>(selection, detail);
        table.setComponentPopupMenu(menu);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                selectRow(table, event);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                selectRow(table, event);
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN_DETAIL);
        table.getActionMap().put(OPEN_DETAIL, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                T selected = selection.get();
                Consumer<T> action = detail.get();
                if (selected != null && action != null) action.accept(selected);
            }
        });
        return menu;
    }

    void addEntry(String text, Consumer<T> action, JButton button) {
        entries.add(new Entry<>(text, action, button));
    }

    @Override
    public void show(Component invoker, int x, int y) {
        if (populate()) super.show(invoker, x, y);
    }

    /** Dựng lại các mục theo dòng đang chọn; false khi không có gì để hiện. */
    boolean populate() {
        removeAll();
        T selected = selection.get();
        if (selected == null) return false;
        Consumer<T> open = detail.get();
        if (open != null) {
            JMenuItem item = new JMenuItem("Xem chi tiết");
            item.setFont(item.getFont().deriveFont(Font.BOLD));
            item.addActionListener(event -> open.accept(selected));
            add(item);
        }
        boolean separated = getComponentCount() == 0;
        for (Entry<T> entry : entries) {
            if (!entry.button().isVisible()) continue;
            if (!separated) {
                addSeparator();
                separated = true;
            }
            JMenuItem item = new JMenuItem(entry.text());
            item.setEnabled(entry.button().isEnabled());
            item.setToolTipText(entry.button().getToolTipText());
            item.addActionListener(event -> entry.action().accept(selected));
            add(item);
        }
        return getComponentCount() > 0;
    }

    private static void selectRow(JTable table, MouseEvent event) {
        if (!event.isPopupTrigger() && !SwingUtilities.isRightMouseButton(event)) return;
        int row = table.rowAtPoint(event.getPoint());
        if (row >= 0 && !table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
    }
}
