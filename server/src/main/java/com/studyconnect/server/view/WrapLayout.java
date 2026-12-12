package com.studyconnect.server.view;

import java.awt.*;

/**
 * FlowLayout tự xuống dòng và báo đúng chiều cao khi không đủ chiều ngang,
 * để thanh tìm kiếm/bộ lọc không bị che khi thu nhỏ cửa sổ.
 */
final class WrapLayout extends FlowLayout {

    WrapLayout(int align, int horizontalGap, int verticalGap) {
        super(align, horizontalGap, verticalGap);
    }

    @Override
    public Dimension preferredLayoutSize(Container target) {
        return layoutSize(target, true);
    }

    @Override
    public Dimension minimumLayoutSize(Container target) {
        Dimension size = layoutSize(target, false);
        size.width -= getHgap() + 1;
        return size;
    }

    private Dimension layoutSize(Container target, boolean preferred) {
        synchronized (target.getTreeLock()) {
            int targetWidth = target.getSize().width;
            if (targetWidth == 0) targetWidth = Integer.MAX_VALUE;
            Insets insets = target.getInsets();
            int maxWidth = targetWidth - insets.left - insets.right - getHgap() * 2;
            Dimension size = new Dimension(0, 0);
            int rowWidth = 0;
            int rowHeight = 0;
            for (Component component : target.getComponents()) {
                if (!component.isVisible()) continue;
                Dimension item = preferred ? component.getPreferredSize() : component.getMinimumSize();
                if (rowWidth > 0 && rowWidth + getHgap() + item.width > maxWidth) {
                    addRow(size, rowWidth, rowHeight);
                    rowWidth = 0;
                    rowHeight = 0;
                }
                if (rowWidth > 0) rowWidth += getHgap();
                rowWidth += item.width;
                rowHeight = Math.max(rowHeight, item.height);
            }
            addRow(size, rowWidth, rowHeight);
            size.width += insets.left + insets.right + getHgap() * 2;
            size.height += insets.top + insets.bottom + getVgap() * 2;
            return size;
        }
    }

    private void addRow(Dimension size, int rowWidth, int rowHeight) {
        size.width = Math.max(size.width, rowWidth);
        if (size.height > 0) size.height += getVgap();
        size.height += rowHeight;
    }
}
