package com.studyconnect.server.view;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
