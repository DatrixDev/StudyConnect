package com.studyconnect.server.view;

import com.studyconnect.common.ui.StateView;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataTablePanelTest {
    private record Row(long id, String name, String status) {
    }

    @Test
    void filterGroupsAndSearchAreCombined() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DataTablePanel<Row> panel = new DataTablePanel<>(new String[]{"ID", "Tên", "Trạng thái"},
                    row -> new Object[]{row.id(), row.name(), row.status()}, Row::name, "");
            panel.addFilter("Mọi trạng thái", "Ẩn", row -> "HIDDEN".equals(row.status()));
            panel.addFilter("Mọi độ dài", "Tên ngắn", row -> row.name().length() <= 3);
            panel.setItems(List.of(new Row(1, "an", "HIDDEN"), new Row(2, "binh", "HIDDEN"),
                    new Row(3, "chi", "VISIBLE")));
            assertEquals(3, panel.getVisibleItems().size());

            List<JComboBox<?>> boxes = boxes(panel);
            boxes.get(0).setSelectedItem("Ẩn");
            assertEquals(List.of(1L, 2L), ids(panel));
            boxes.get(1).setSelectedItem("Tên ngắn");
            assertEquals(List.of(1L), ids(panel));
            boxes.get(0).setSelectedIndex(0);
            assertEquals(List.of(1L, 3L), ids(panel));
        });
    }

    @Test
    void sortsAllFilteredRowsBeforePaging() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DataTablePanel<Row> panel = new DataTablePanel<>(new String[]{"ID", "Tên", "Trạng thái"},
                    row -> new Object[]{row.id(), row.name(), row.status()}, Row::name, "");
            List<Row> rows = new ArrayList<>();
            for (long id = 1; id <= 250; id++) rows.add(new Row(id, "n" + id, "VISIBLE"));
            panel.setItems(rows);
            assertEquals(3, panel.pageCount());
            assertEquals(DataTablePanel.DEFAULT_PAGE_SIZE, panel.table().getRowCount());

            panel.table().getRowSorter().toggleSortOrder(0);
            panel.table().getRowSorter().toggleSortOrder(0);
            assertEquals(SortOrder.DESCENDING, panel.table().getRowSorter().getSortKeys().get(0).getSortOrder());
            panel.table().setRowSelectionInterval(0, 0);
            assertEquals(250L, panel.getSelected().id(), "Trang 1 khi giảm dần phải bắt đầu từ dòng lớn nhất");
            assertEquals(250, panel.visibleRowValues().size(), "Xuất CSV lấy mọi trang");
            assertEquals(250L, panel.visibleRowValues().get(0)[0]);

            click(panel, "Sau ›");
            assertEquals(1, panel.currentPage());
            panel.table().setRowSelectionInterval(0, 0);
            assertEquals(150L, panel.getSelected().id());

            panel.setItems(rows.subList(0, 120));
            assertEquals(1, panel.currentPage(), "Làm mới giữ trang đang xem nếu vẫn còn");
            panel.setItems(rows.subList(0, 20));
            assertEquals(0, panel.currentPage());
            assertEquals(1, panel.pageCount());
        });
    }

    @Test
    void centerStateCoversLoadingEmptyErrorAndNoMatch() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger refreshes = new AtomicInteger();
            DataTablePanel<Row> panel = new DataTablePanel<>(new String[]{"ID", "Tên", "Trạng thái"},
                    row -> new Object[]{row.id(), row.name(), row.status()}, Row::name, "");
            panel.addAction("Làm mới", false, false, ignored -> refreshes.incrementAndGet());
            panel.setEmptyText("Chưa có người dùng.");
            assertEquals(StateView.Kind.EMPTY, panel.centerState());
            assertFalse(button(panel, "Sau ›").isVisible(), "Ít hơn một trang thì không hiện nút chuyển trang");

            panel.setLoading(true);
            assertEquals(StateView.Kind.LOADING, panel.centerState());

            panel.showError("Mất kết nối database");
            assertEquals(StateView.Kind.ERROR, panel.centerState());
            StateView state = stateView(panel);
            assertEquals("Mất kết nối database", state.detailText());
            assertTrue(state.actionButton().isVisible());
            state.actionButton().doClick();
            assertEquals(1, refreshes.get(), "Thử lại dùng thao tác Làm mới");

            panel.setItems(List.of(new Row(1, "an", "VISIBLE")));
            assertNull(panel.centerState());
            panel.showError("Lỗi tạm thời");
            assertNull(panel.centerState(), "Đã có dữ liệu thì giữ bảng, chỉ báo lỗi ở chân bảng");

            search(panel).setText("không-có");
            assertEquals(StateView.Kind.EMPTY, panel.centerState());
            stateView(panel).actionButton().doClick();
            assertEquals("", search(panel).getText());
            assertNull(panel.centerState());
        });
    }

    @Test
    void contextMenuOffersDetailAndRowActions() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<String> calls = new ArrayList<>();
            DataTablePanel<Row> panel = new DataTablePanel<>(new String[]{"ID", "Tên", "Trạng thái"},
                    row -> new Object[]{row.id(), row.name(), row.status()}, Row::name, "");
            panel.setDoubleClickAction(row -> calls.add("detail:" + row.id()));
            panel.addAction("Khóa", false, true, row -> calls.add("lock:" + row.id()));
            JButton hidden = panel.addAction("Xóa", false, true, row -> calls.add("delete:" + row.id()));
            hidden.setVisible(false);
            panel.addAction("Làm mới", false, false, ignored -> calls.add("refresh"));
            panel.setItems(List.of(new Row(7, "an", "VISIBLE")));
            assertNull(panel.rowMenu(), "Chưa chọn dòng thì không có menu");

            panel.table().setRowSelectionInterval(0, 0);
            JPopupMenu menu = panel.rowMenu();
            List<String> labels = new ArrayList<>();
            for (java.awt.Component component : menu.getComponents()) {
                if (component instanceof JMenuItem item) labels.add(item.getText());
            }
            assertEquals(List.of("Xem chi tiết", "Khóa"), labels, "Không hiện thao tác bị ẩn theo quyền");
            ((JMenuItem) menu.getComponent(2)).doClick();
            panel.table().getActionMap().get("studyconnect.openDetail").actionPerformed(null);
            assertEquals(List.of("lock:7", "detail:7"), calls);
        });
    }

    private static JButton button(java.awt.Container root, String text) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof JButton button && text.equals(button.getText())) return button;
            if (component instanceof java.awt.Container container) {
                JButton found = button(container, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void click(java.awt.Container root, String text) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof JButton button && text.equals(button.getText())) {
                button.doClick();
                return;
            }
            if (component instanceof java.awt.Container container) click(container, text);
        }
    }

    private static StateView stateView(java.awt.Container root) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof StateView view) return view;
            if (component instanceof java.awt.Container container) {
                StateView found = stateView(container);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JTextField search(java.awt.Container root) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof JTextField field && !(component instanceof JPasswordField)) return field;
            if (component instanceof java.awt.Container container) {
                JTextField found = search(container);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static List<Long> ids(DataTablePanel<Row> panel) {
        return panel.getVisibleItems().stream().map(Row::id).toList();
    }

    private static List<JComboBox<?>> boxes(java.awt.Container root) {
        List<JComboBox<?>> result = new java.util.ArrayList<>();
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof JComboBox<?> box) result.add(box);
            if (component instanceof java.awt.Container container) result.addAll(boxes(container));
        }
        return result;
    }
}
