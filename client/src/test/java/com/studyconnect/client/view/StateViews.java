package com.studyconnect.client.view;

import com.studyconnect.common.ui.StateView;

import java.awt.Component;
import java.awt.Container;

/** Kiểm thử: tìm khung trạng thái dùng chung (đang tải / trống / lỗi) đang hiển thị trong một vùng giao diện. */
public final class StateViews {
    private StateViews() {
    }

    /** StateView đang hiện (bỏ qua thẻ CardLayout bị ẩn); null khi vùng đang hiện dữ liệu. */
    public static StateView shown(Container root) {
        for (Component child : root.getComponents()) {
            if (!child.isVisible()) continue;
            if (child instanceof StateView state) return state;
            if (child instanceof Container container) {
                StateView found = shown(container);
                if (found != null) return found;
            }
        }
        return null;
    }
}
