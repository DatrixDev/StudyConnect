package com.studyconnect.server.view;

import com.studyconnect.common.ui.StateView;
import com.studyconnect.server.model.dao.DocumentAdminDAO;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Bảng tài liệu quản trị: trạng thái đang tải / trống / lỗi có "Thử lại" và menu chuột phải theo nút thao tác. */
class DocumentAdminPanelTest {

    @Test
    void showsSharedStatesAndRowMenu() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DocumentAdminPanel panel = new DocumentAdminPanel();
            AtomicInteger queries = new AtomicInteger();
            panel.setQueryListener(filter -> queries.incrementAndGet());
            List<String> calls = new ArrayList<>();
            panel.setDoubleClickAction(row -> calls.add("detail:" + row.document().id()));
            panel.addAction("Ẩn tài liệu", false, true, row -> calls.add("hide:" + row.document().id()));

            panel.setLoading();
            assertEquals(StateView.Kind.LOADING, panel.centerState());
            panel.setPage(List.of(), 0, 0);
            assertEquals(StateView.Kind.EMPTY, panel.centerState());

            panel.showError("Không thể tải tài liệu: mất kết nối");
            assertEquals(StateView.Kind.ERROR, panel.centerState());
            int before = queries.get();
            findState(panel).actionButton().doClick();
            assertEquals(before + 1, queries.get(), "Thử lại gửi lại truy vấn trang hiện tại");

            panel.setPage(List.of(new DocumentAdminPanel.Row(document(42), true)), 1, 0);
            assertNull(panel.centerState());
            assertNull(panel.rowMenu());
            panel.selectRow(0);
            JPopupMenu menu = panel.rowMenu();
            List<String> labels = new ArrayList<>();
            for (java.awt.Component component : menu.getComponents()) {
                if (component instanceof JMenuItem item) labels.add(item.getText());
            }
            assertEquals(List.of("Xem chi tiết", "Ẩn tài liệu"), labels);
            ((JMenuItem) menu.getComponent(2)).doClick();
            assertEquals(List.of("hide:42"), calls);
        });
    }

    private static DocumentAdminDAO.LibraryRow document(long id) {
        return new DocumentAdminDAO.LibraryRow(id, "Giải tích", "Toán", "PDF", "giai-tich.pdf", "application/pdf",
                1024, "stored.pdf", "abc", 7, "an", "PUBLIC", null, "VISIBLE", 0, 0, 0, 0, 0L, 0L);
    }

    private static StateView findState(java.awt.Container root) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof StateView view) return view;
            if (component instanceof java.awt.Container container) {
                StateView found = findState(container);
                if (found != null) return found;
            }
        }
        return null;
    }
}
