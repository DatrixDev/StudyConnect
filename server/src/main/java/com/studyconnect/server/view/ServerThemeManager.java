package com.studyconnect.server.view;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.DesignTokens.Mode;
import com.studyconnect.common.ui.ThemeHtml;

import javax.swing.*;
import java.awt.*;

/**
 * Chế độ Sáng/Tối của GUI Server (spec §36), dùng chung design token với Client. Lựa chọn lưu trong
 * {@code server.properties} ({@code ui.theme}) và đổi được ngay ở trang "Cài đặt Server".
 */
public final class ServerThemeManager {

    private ServerThemeManager() {
    }

    /** Cài FlatLaf theo chế độ, trước khi tạo cửa sổ. */
    public static void install(Mode mode) {
        Mode target = mode == null ? Mode.LIGHT : mode;
        DesignTokens.setMode(target);
        FlatLaf.setGlobalExtraDefaults(DesignTokens.flatLafVariables(target));
        if (target == Mode.DARK) FlatDarkLaf.setup();
        else FlatLightLaf.setup();
        UIManager.put("defaultFont", DesignTokens.font(Font.PLAIN, DesignTokens.FONT_BODY_LARGE));
        DesignTokens.componentDefaults().forEach(UIManager::put);
    }

    /** Đổi chế độ khi đang chạy; gọi trên luồng giao diện. Không làm gì nếu chế độ không đổi. */
    public static void apply(Mode mode) {
        if (mode == DesignTokens.mode() && UIManager.getLookAndFeel() instanceof FlatLaf) return;
        Mode previous = DesignTokens.mode();
        install(mode);
        FlatLaf.updateUI();
        for (Window window : Window.getWindows()) {
            ThemeHtml.retint(window, previous, mode);
            window.repaint();
        }
    }
}
