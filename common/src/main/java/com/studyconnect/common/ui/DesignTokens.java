package com.studyconnect.common.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Design token dùng chung cho Client và GUI Server (spec §36): màu theo ý nghĩa cho chế độ Sáng/Tối, cỡ chữ, khoảng cách,
 * bo góc. View không tự tạo màu ({@code new Color(...)}) mà dùng {@link #color(Token)}.
 *
 * <p>Màu trả về là {@link ThemeColor}: một {@link Color} đọc giá trị theo chế độ hiện tại mỗi khi được vẽ (như
 * {@link java.awt.SystemColor} của JDK). Vì vậy đổi chế độ chỉ cần vẽ lại cửa sổ, không phải dựng lại giao diện.
 *
 * <p>Bảng Sáng giữ màu thương hiệu sẵn có (xanh navy, xanh ngọc). Chữ phụ, màu lỗi và màu thành công đậm hơn bản cũ một
 * chút (cùng tông) để chữ đạt tương phản 4.5:1 theo WCAG.
 * Bảng Tối được kiểm tương phản bằng test.
 */
public final class DesignTokens {

    public enum Mode {
        LIGHT("Sáng"),
        DARK("Tối");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Trống = Sáng. Giá trị lạ bị từ chối để lỗi cấu hình không bị bỏ qua. */
        public static Mode parse(String value) {
            if (value == null || value.isBlank()) return LIGHT;
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "light", "sáng", "sang" -> LIGHT;
                case "dark", "tối", "toi" -> DARK;
                default -> throw new IllegalArgumentException("Chế độ giao diện phải là light hoặc dark");
            };
        }
    }

    /** Màu theo ý nghĩa. Giá trị là RGB (hoặc ARGB khi có độ trong suốt) cho chế độ Sáng và Tối. */
    public enum Token {
        // Nền và bề mặt
        BACKGROUND(0xF5FCFA, 0x0E161E),
        SURFACE(0xFFFFFF, 0x16202B),
        SURFACE_ALT(0xF9FDFC, 0x1B2733),
        SURFACE_SUNKEN(0xF1F6F9, 0x111A23),
        HOVER(0xF0F9F7, 0x223242),
        SELECTED(0xDCF2ED, 0x1D453F),
        BORDER(0xCFDCE7, 0x344355),
        BORDER_STRONG(0xA9BCCD, 0x4C5E73),
        DIVIDER(0xE7EEF3, 0x263240),
        // Chữ
        TEXT(0x123153, 0xE4ECF4),
        TEXT_MUTED(0x5E6E83, 0x98A7B8),
        HEADING(0x073B70, 0xB2D4F6),
        DISABLED(0x9AA8B8, 0x5F6E80),
        PLACEHOLDER(0x808C9C, 0x6E7C8C),
        // Thương hiệu
        PRIMARY(0x009B83, 0x009B83),
        /** Chữ, liên kết, biểu tượng nhấn mạnh màu thương hiệu (sáng hơn ở chế độ Tối để đọc được). */
        PRIMARY_STRONG(0x007866, 0x4FD1B5),
        /** Nền nút chính khi rê chuột/nhấn; chữ trắng vẫn đủ tương phản ở cả hai chế độ. */
        PRIMARY_HOVER(0x008B74, 0x00806C),
        PRIMARY_SOFT(0xEAF8F5, 0x15362F),
        ON_PRIMARY(0xFFFFFF, 0xFFFFFF),
        // Trạng thái: luôn đi kèm chữ hoặc biểu tượng, không chỉ dựa vào màu
        SUCCESS(0x0B8043, 0x34D17E),
        SUCCESS_SOFT(0xE7F7EE, 0x12321F),
        /** Nền đặc của nút xanh lá có chữ trắng. */
        SUCCESS_SOLID(0x0B8043, 0x15803D),
        WARNING(0xB45309, 0xF5A524),
        WARNING_SOFT(0xFEF3C7, 0x3A2A0C),
        DANGER(0xC8303F, 0xF87171),
        DANGER_SOFT(0xFDECEC, 0x3B1C20),
        /** Nền đặc của nút/huy hiệu đỏ có chữ trắng (ở chế độ Tối DANGER sáng hơn, không hợp làm nền chữ trắng). */
        DANGER_SOLID(0xC8303F, 0xDC2626),
        INFO(0x2563EB, 0x60A5FA),
        INFO_SOFT(0xE8F0FE, 0x172A46),
        // Khác
        SHADOW(0x0C073B70, 0x55000000),
        SCRIM(0x66123153, 0x99000000),
        MEDIA_BACKGROUND(0x0F172A, 0x0A101C),
        MEDIA_SURFACE(0x1E293B, 0x18212F),
        /** Nút điều khiển trong khung gọi (micro, camera) có biểu tượng trắng. */
        MEDIA_CONTROL(0x073B70, 0x1E3A5F),
        ON_MEDIA(0xFFFFFF, 0xFFFFFF),
        ON_MEDIA_MUTED(0xCBD5E1, 0xCBD5E1),
        /** Viền "đang nói" trên ô video (nền video luôn tối nên dùng sắc sáng ở cả hai chế độ). */
        MEDIA_ACTIVE(0x2ECC71, 0x34D17E),
        /** Chữ cảnh báo trên ô video, ví dụ "mic tắt". */
        MEDIA_ALERT(0xFCA5A5, 0xFCA5A5);

        private final int light;
        private final int dark;

        Token(int light, int dark) {
            this.light = withAlpha(light);
            this.dark = withAlpha(dark);
        }

        private static int withAlpha(int value) {
            return (value & 0xFF000000) == 0 ? value | 0xFF000000 : value;
        }

        public int argb(Mode mode) {
            return mode == Mode.DARK ? dark : light;
        }
    }

    // ---------------- Chữ, khoảng cách, bo góc ----------------
    public static final String FONT_FAMILY = "Segoe UI";
    public static final int FONT_CAPTION = 12;
    public static final int FONT_BODY = 13;
    public static final int FONT_BODY_LARGE = 14;
    public static final int FONT_SUBTITLE = 16;
    public static final int FONT_TITLE = 20;
    public static final int FONT_DISPLAY = 26;

    public static final int SPACE_XS = 4;
    public static final int SPACE_S = 8;
    public static final int SPACE_M = 12;
    public static final int SPACE_L = 16;
    public static final int SPACE_XL = 24;
    public static final int SPACE_XXL = 32;

    public static final int RADIUS_S = 8;
    public static final int RADIUS_M = 12;
    public static final int RADIUS_COMPONENT = 14;
    public static final int RADIUS_CARD = 18;

    private static volatile Mode mode = Mode.LIGHT;
    private static volatile int[] current = palette(Mode.LIGHT);
    private static final ThemeColor[] COLORS = Arrays.stream(Token.values()).map(ThemeColor::new)
            .toArray(ThemeColor[]::new);
    private static final List<Consumer<Mode>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile String fontFamily;

    private DesignTokens() {
    }

    public static Mode mode() {
        return mode;
    }

    /** Đổi chế độ rồi báo cho người nghe (cài lại FlatLaf, vẽ lại cửa sổ). */
    public static void setMode(Mode next) {
        Mode target = next == null ? Mode.LIGHT : next;
        synchronized (DesignTokens.class) {
            if (target == mode) return;
            current = palette(target);
            mode = target;
        }
        for (Consumer<Mode> listener : LISTENERS) listener.accept(target);
    }

    public static void addModeListener(Consumer<Mode> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    public static void removeModeListener(Consumer<Mode> listener) {
        LISTENERS.remove(listener);
    }

    /** Màu đi theo chế độ hiện tại. Cùng một token luôn trả cùng một đối tượng. */
    public static Color color(Token token) {
        return COLORS[token.ordinal()];
    }

    /**
     * Màu {@code base} với độ trong suốt {@code alpha} (0–255), tính tại thời điểm gọi. Dùng trong
     * {@code paintComponent} để lớp phủ bán trong suốt cũng đổi theo chế độ.
     */
    public static Color alpha(Color base, int alpha) {
        return new Color((base.getRGB() & 0xFFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24), true);
    }

    /** Màu cố định của một chế độ (cho test, xuất ảnh). */
    public static Color fixed(Token token, Mode mode) {
        return new Color(token.argb(mode), true);
    }

    /** Phông chữ giao diện: Segoe UI nếu có, nếu không dùng sans-serif của hệ thống. */
    public static Font font(int style, int size) {
        String family = fontFamily;
        if (family == null) {
            family = Font.SANS_SERIF;
            try {
                for (String name : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
                    if (FONT_FAMILY.equalsIgnoreCase(name)) {
                        family = FONT_FAMILY;
                        break;
                    }
                }
            } catch (RuntimeException | java.awt.AWTError ignored) {
                // Môi trường không có phông chữ hệ thống: dùng sans-serif.
            }
            fontFamily = family;
        }
        return new Font(family, style, size);
    }

    /**
     * Biến màu cho FlatLaf ({@code FlatLaf.setGlobalExtraDefaults}) để các thành phần chuẩn (bảng, ô nhập, hộp thoại,
     * thanh cuộn) dùng cùng bảng màu với phần tự vẽ.
     */
    public static Map<String, String> flatLafVariables(Mode mode) {
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("@background", hex(Token.BACKGROUND, mode));
        variables.put("@foreground", hex(Token.TEXT, mode));
        variables.put("@componentBackground", hex(Token.SURFACE, mode));
        variables.put("@buttonBackground", hex(Token.SURFACE, mode));
        variables.put("@menuBackground", hex(Token.SURFACE, mode));
        variables.put("@accentColor", hex(Token.PRIMARY, mode));
        variables.put("@selectionBackground", hex(Token.PRIMARY, mode));
        variables.put("@selectionForeground", hex(Token.ON_PRIMARY, mode));
        variables.put("@selectionInactiveBackground", hex(Token.SELECTED, mode));
        variables.put("@selectionInactiveForeground", hex(Token.TEXT, mode));
        variables.put("@disabledForeground", hex(Token.DISABLED, mode));
        return variables;
    }

    /** Thông số FlatLaf chung (bo góc, thanh cuộn, bảng) mà Client và Server cùng dùng. */
    public static Map<String, Object> componentDefaults() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("Component.arc", RADIUS_COMPONENT);
        defaults.put("Button.arc", RADIUS_COMPONENT);
        defaults.put("TextComponent.arc", RADIUS_M);
        defaults.put("Component.focusWidth", 1);
        defaults.put("Component.innerFocusWidth", 0);
        defaults.put("ScrollBar.width", 10);
        defaults.put("ScrollBar.thumbArc", 999);
        defaults.put("ScrollBar.trackArc", 999);
        defaults.put("ScrollBar.showButtons", false);
        defaults.put("Component.arrowType", "triangle");
        defaults.put("TextComponent.selectAllOnFocusPolicy", "once");
        defaults.put("ToolTip.arc", 10);
        defaults.put("TabbedPane.showTabSeparators", true);
        defaults.put("Table.showHorizontalLines", true);
        defaults.put("Table.showVerticalLines", false);
        defaults.put("Table.rowHeight", 32);
        return defaults;
    }

    /** Tỉ lệ tương phản WCAG 2.x giữa hai màu đục. */
    public static double contrast(int first, int second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(int argb) {
        return 0.2126 * channel((argb >> 16) & 0xFF) + 0.7152 * channel((argb >> 8) & 0xFF)
                + 0.0722 * channel(argb & 0xFF);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static String hex(Token token, Mode mode) {
        return String.format("#%06X", token.argb(mode) & 0xFFFFFF);
    }

    private static int[] palette(Mode mode) {
        int[] values = new int[Token.values().length];
        for (Token token : Token.values()) values[token.ordinal()] = token.argb(mode);
        return values;
    }

    /**
     * {@link Color} đọc giá trị theo chế độ hiện tại khi được dùng. Java2D lấy màu qua {@link #getRGB()} (giống
     * {@link java.awt.SystemColor}), nên nền, chữ và biểu tượng SVG đổi theo ngay khi cửa sổ được vẽ lại.
     */
    public static final class ThemeColor extends Color {
        private static final long serialVersionUID = 1L;
        private final Token token;

        private ThemeColor(Token token) {
            super(token.argb(Mode.LIGHT), true);
            this.token = token;
        }

        public Token token() {
            return token;
        }

        @Override
        public int getRGB() {
            return current[token.ordinal()];
        }

        @Override
        public int hashCode() {
            return getRGB();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Color color && color.getRGB() == getRGB();
        }

        @Override
        public String toString() {
            return "ThemeColor[" + token + "=" + String.format("#%08X", getRGB()) + "]";
        }
    }
}
