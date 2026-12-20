package com.studyconnect.client.view.component;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.DesignTokens.Mode;
import com.studyconnect.common.ui.ThemeHtml;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Chế độ Sáng/Tối của Client (spec §36). Màu của View là {@link DesignTokens.ThemeColor} nên đổi chế độ chỉ cần cài
 * lại FlatLaf và vẽ lại cửa sổ, không phải đăng nhập lại hay dựng lại màn hình.
 *
 * <p>Lựa chọn lưu ở {@code ~/.studyconnect/client-ui.properties} (đổi được bằng {@code -Dstudyconnect.ui.settings}).
 */
public final class ThemeManager {
    static final String SETTINGS_PROPERTY = "studyconnect.ui.settings";
    private static final String THEME_KEY = "ui.theme";
    /** Thành phần không luôn nằm trong cửa sổ (popup ẩn) vẫn cần đổi giao diện theo. */
    private static final Set<JComponent> DETACHED = Collections.newSetFromMap(new WeakHashMap<>());

    private ThemeManager() {
    }

    /** Gọi một lần lúc khởi động, trước khi tạo cửa sổ. */
    public static void installSaved() {
        Mode mode;
        try {
            mode = Mode.parse(load().getProperty(THEME_KEY));
        } catch (IllegalArgumentException exception) {
            mode = Mode.LIGHT;
        }
        install(mode);
    }

    /** Đổi chế độ khi đang chạy và lưu lại lựa chọn. Phải gọi trên luồng giao diện. */
    public static void switchTo(Mode mode) {
        Mode previous = DesignTokens.mode();
        install(mode);
        FlatLaf.updateUI();
        for (Window window : Window.getWindows()) {
            ThemeHtml.retint(window, previous, mode);
            window.repaint();
        }
        for (JComponent component : DETACHED.toArray(new JComponent[0])) {
            if (SwingUtilities.getWindowAncestor(component) != null) continue;
            SwingUtilities.updateComponentTreeUI(component);
            ThemeHtml.retint(component, previous, mode);
        }
        save(mode);
    }

    /** Đăng ký popup hoặc panel có lúc không nằm trong cửa sổ nào, để nó cũng đổi theo chế độ. */
    public static void track(JComponent component) {
        if (component != null) DETACHED.add(component);
    }

    public static Mode toggle() {
        Mode next = DesignTokens.mode() == Mode.DARK ? Mode.LIGHT : Mode.DARK;
        switchTo(next);
        return next;
    }

    static void install(Mode mode) {
        DesignTokens.setMode(mode);
        FlatLaf.setGlobalExtraDefaults(DesignTokens.flatLafVariables(mode));
        if (mode == Mode.DARK) FlatDarkLaf.setup();
        else FlatLightLaf.setup();
        UIManager.put("defaultFont", DesignTokens.font(Font.PLAIN, DesignTokens.FONT_BODY_LARGE));
        DesignTokens.componentDefaults().forEach(UIManager::put);
    }

    static Path settingsFile() {
        String configured = System.getProperty(SETTINGS_PROPERTY);
        if (configured != null && !configured.isBlank()) return Path.of(configured);
        return Path.of(System.getProperty("user.home"), ".studyconnect", "client-ui.properties");
    }

    private static Properties load() {
        Properties properties = new Properties();
        Path file = settingsFile();
        if (!Files.isRegularFile(file)) return properties;
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException | IllegalArgumentException exception) {
            System.err.println("Không đọc được cài đặt giao diện: " + exception.getMessage());
        }
        return properties;
    }

    private static void save(Mode mode) {
        Properties properties = load();
        properties.setProperty(THEME_KEY, mode.key());
        Path file = settingsFile();
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            try (OutputStream output = Files.newOutputStream(file)) {
                properties.store(output, "StudyConnect - cai dat giao dien");
            }
        } catch (IOException exception) {
            System.err.println("Không lưu được cài đặt giao diện: " + exception.getMessage());
        }
    }
}
