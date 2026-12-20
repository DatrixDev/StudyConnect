package com.studyconnect.common.ui;

import com.studyconnect.common.ui.DesignTokens.Mode;
import com.studyconnect.common.ui.DesignTokens.Token;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiểm tra bảng màu dùng chung (spec §36): tương phản đủ đọc ở cả hai chế độ và đổi chế độ khi đang chạy. */
class DesignTokensTest {

    @AfterEach
    void restoreLight() {
        DesignTokens.setMode(Mode.LIGHT);
    }

    @Test
    void textAndStatusColorsMeetContrastInBothModes() {
        List<String> failures = new ArrayList<>();
        for (Mode mode : Mode.values()) {
            require(failures, mode, Token.TEXT, 4.5, Token.BACKGROUND, Token.SURFACE, Token.SURFACE_ALT,
                    Token.SURFACE_SUNKEN, Token.HOVER, Token.SELECTED, Token.PRIMARY_SOFT);
            require(failures, mode, Token.TEXT_MUTED, 4.5, Token.BACKGROUND, Token.SURFACE, Token.SURFACE_ALT,
                    Token.SURFACE_SUNKEN, Token.HOVER, Token.PRIMARY_SOFT);
            require(failures, mode, Token.HEADING, 4.5, Token.BACKGROUND, Token.SURFACE, Token.SURFACE_SUNKEN,
                    Token.PRIMARY_SOFT, Token.SELECTED);
            require(failures, mode, Token.PRIMARY_STRONG, 4.5, Token.BACKGROUND, Token.SURFACE, Token.PRIMARY_SOFT);
            require(failures, mode, Token.DANGER, 4.5, Token.BACKGROUND, Token.SURFACE, Token.DANGER_SOFT);
            require(failures, mode, Token.SUCCESS, 4.5, Token.BACKGROUND, Token.SURFACE, Token.SUCCESS_SOFT);
            require(failures, mode, Token.WARNING, 4.5, Token.SURFACE, Token.WARNING_SOFT);
            require(failures, mode, Token.INFO, 4.5, Token.SURFACE, Token.INFO_SOFT);
            // Chữ trắng trên nút chính là chữ đậm cỡ lớn: ngưỡng 3:1 (WCAG cho chữ lớn và thành phần giao diện).
            require(failures, mode, Token.ON_PRIMARY, 3.0, Token.PRIMARY, Token.PRIMARY_HOVER);
            require(failures, mode, Token.ON_PRIMARY, 4.5, Token.DANGER_SOLID, Token.SUCCESS_SOLID, Token.MEDIA_CONTROL);
            require(failures, mode, Token.PRIMARY, 3.0, Token.BACKGROUND, Token.SURFACE);
            require(failures, mode, Token.PLACEHOLDER, 3.0, Token.SURFACE, Token.SURFACE_SUNKEN);
            require(failures, mode, Token.ON_MEDIA, 4.5, Token.MEDIA_BACKGROUND, Token.MEDIA_SURFACE);
            require(failures, mode, Token.ON_MEDIA_MUTED, 4.5, Token.MEDIA_BACKGROUND, Token.MEDIA_SURFACE);
            require(failures, mode, Token.MEDIA_ALERT, 4.5, Token.MEDIA_BACKGROUND, Token.MEDIA_SURFACE);
            require(failures, mode, Token.MEDIA_ACTIVE, 3.0, Token.MEDIA_BACKGROUND, Token.MEDIA_SURFACE);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    @Test
    void darkModeIsActuallyDarkAndBrandStaysTeal() {
        assertTrue(luminance(Token.BACKGROUND, Mode.DARK) < 0.05);
        assertTrue(luminance(Token.SURFACE, Mode.DARK) < 0.05);
        assertTrue(luminance(Token.TEXT, Mode.DARK) > 0.6);
        assertEquals(Token.PRIMARY.argb(Mode.LIGHT), Token.PRIMARY.argb(Mode.DARK), "Màu thương hiệu giữ nguyên");
        assertEquals(0xFF009B83, Token.PRIMARY.argb(Mode.LIGHT));
        assertEquals(0xFF073B70, Token.HEADING.argb(Mode.LIGHT), "Xanh navy của StudyConnect");
        // Nền video luôn tối để chữ trắng trên khung gọi đọc được ở cả hai chế độ.
        assertTrue(luminance(Token.MEDIA_BACKGROUND, Mode.LIGHT) < 0.05);
    }

    @Test
    void themeColorFollowsModeAndNotifiesListeners() {
        Color background = DesignTokens.color(Token.BACKGROUND);
        assertSame(background, DesignTokens.color(Token.BACKGROUND));
        assertEquals(Token.BACKGROUND.argb(Mode.LIGHT), background.getRGB());
        AtomicReference<Mode> notified = new AtomicReference<>();
        java.util.function.Consumer<Mode> listener = notified::set;
        DesignTokens.addModeListener(listener);
        try {
            DesignTokens.setMode(Mode.DARK);
            assertEquals(Mode.DARK, notified.get());
            assertEquals(Token.BACKGROUND.argb(Mode.DARK), background.getRGB());
            assertEquals((Token.BACKGROUND.argb(Mode.DARK) >> 16) & 0xFF, background.getRed());
            Color translucent = DesignTokens.alpha(DesignTokens.color(Token.PRIMARY), 40);
            assertEquals(40, translucent.getAlpha());
            assertEquals(Token.PRIMARY.argb(Mode.DARK) & 0xFFFFFF, translucent.getRGB() & 0xFFFFFF);
        } finally {
            DesignTokens.removeModeListener(listener);
        }
        DesignTokens.setMode(Mode.LIGHT);
        assertEquals(Token.BACKGROUND.argb(Mode.LIGHT), background.getRGB());
    }

    @Test
    void modeParsingAndFlatLafVariables() {
        assertEquals(Mode.LIGHT, Mode.parse(null));
        assertEquals(Mode.LIGHT, Mode.parse(" light "));
        assertEquals(Mode.DARK, Mode.parse("DARK"));
        assertEquals(Mode.DARK, Mode.parse("tối"));
        assertThrows(IllegalArgumentException.class, () -> Mode.parse("blue"));
        assertEquals("#009B83", DesignTokens.flatLafVariables(Mode.DARK).get("@accentColor"));
        assertNotEquals(DesignTokens.flatLafVariables(Mode.LIGHT).get("@background"),
                DesignTokens.flatLafVariables(Mode.DARK).get("@background"));
        assertEquals(DesignTokens.RADIUS_COMPONENT, DesignTokens.componentDefaults().get("Button.arc"));
    }

    private static void require(List<String> failures, Mode mode, Token foreground, double minimum, Token... backgrounds) {
        for (Token background : backgrounds) {
            double ratio = DesignTokens.contrast(foreground.argb(mode), background.argb(mode));
            if (ratio < minimum) {
                failures.add(String.format("%s: %s trên %s = %.2f (cần %.1f)", mode, foreground, background, ratio,
                        minimum));
            }
        }
    }

    private static double luminance(Token token, Mode mode) {
        int argb = token.argb(mode);
        double r = channel((argb >> 16) & 0xFF);
        double g = channel((argb >> 8) & 0xFF);
        double b = channel(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
