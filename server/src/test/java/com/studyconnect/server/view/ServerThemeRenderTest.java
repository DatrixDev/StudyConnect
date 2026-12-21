package com.studyconnect.server.view;

import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.DesignTokens.Mode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;





@EnabledIfSystemProperty(named = "studyconnect.test.gui", matches = "true")
class ServerThemeRenderTest {
    private static final Path OUTPUT = Path.of("target", "ui-screenshots");
    private static final Map<String, String> PAGES = new LinkedHashMap<>();

    static {
        PAGES.put("Tổng quan hệ thống", "dashboard");
        PAGES.put("Giám sát mạng (TCP/UDP)", "network");
        PAGES.put("Quản lý người dùng", "users");
        PAGES.put("Quản lý nội dung", "content");
        PAGES.put("Kiểm duyệt", "moderation");
        PAGES.put("Quản lý giao tiếp", "communication");
        PAGES.put("Quản lý tệp", "files");
        PAGES.put("Quản lý Nexora AI", "ai");
        PAGES.put("Vai trò & quyền", "roles");
        PAGES.put("Trung tâm bảo mật", "security");
        PAGES.put("Nhật ký kiểm toán", "audit");
        PAGES.put("Sao lưu & khôi phục", "backup");
        PAGES.put("Nhật ký hệ thống", "logs");
        PAGES.put("Cài đặt Server", "settings");
    }

    @AfterEach
    void restore() throws Exception {
        System.clearProperty("flatlaf.uiScale");
        SwingUtilities.invokeAndWait(() -> ServerThemeManager.install(Mode.LIGHT));
    }

    @Test
    void everyPageRendersInLightAndDarkAtSeveralSizes() throws Exception {
        Files.createDirectories(OUTPUT);
        List<String> problems = new ArrayList<>();
        record Variant(Mode mode, int width, int height, String scale) {
        }
        List<Variant> variants = List.of(
                new Variant(Mode.LIGHT, 1280, 720, "1"),
                new Variant(Mode.DARK, 1280, 720, "1"),
                new Variant(Mode.LIGHT, 1920, 1080, "1.5"),
                new Variant(Mode.DARK, 1920, 1080, "1.5"));
        for (Variant variant : variants) {
            System.setProperty("flatlaf.uiScale", variant.scale());
            SwingUtilities.invokeAndWait(() -> {
                ServerThemeManager.install(variant.mode());
                assertEquals(variant.mode(), DesignTokens.mode());
                ServerFrame frame = new ServerFrame();
                try {
                    frame.setSize(variant.width(), variant.height());
                    frame.addNotify();
                    frame.validate();
                    List<JButton> buttons = new ArrayList<>();
                    collect(frame.getContentPane(), JButton.class, buttons);
                    for (Map.Entry<String, String> page : PAGES.entrySet()) {
                        JButton button = buttons.stream().filter(b -> page.getKey().equals(b.getText())).findFirst()
                                .orElseThrow(() -> new AssertionError("Thiếu menu " + page.getKey()));
                        button.doClick(0);
                        frame.validate();

                        java.awt.geom.AffineTransform screen = frame.getGraphicsConfiguration().getDefaultTransform();
                        BufferedImage image = new BufferedImage(
                                (int) Math.ceil(frame.getContentPane().getWidth() * screen.getScaleX()),
                                (int) Math.ceil(frame.getContentPane().getHeight() * screen.getScaleY()),
                                BufferedImage.TYPE_INT_RGB);
                        Graphics2D graphics = image.createGraphics();
                        graphics.scale(screen.getScaleX(), screen.getScaleY());
                        try {
                            frame.getContentPane().paint(graphics);
                        } finally {
                            graphics.dispose();
                        }
                        String name = "server-" + variant.mode().key() + "-" + variant.width() + "x" + variant.height()
                                + "@" + variant.scale() + "-" + page.getValue() + ".png";
                        write(image, name);
                        double luminance = averageLuminance(image);
                        boolean dark = variant.mode() == Mode.DARK;
                        if (dark ? luminance > 0.35 : luminance < 0.5) {
                            problems.add(name + ": độ sáng trung bình " + String.format("%.2f", luminance)
                                    + " không khớp chế độ " + variant.mode().label());
                        }
                        problems.addAll(clippedLabels(frame.getContentPane(), name));
                    }
                } finally {
                    frame.dispose();
                }
            });
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    @Test
    void sidebarTracksFontMetricsAndKeepsMenusInsideTheViewport() throws Exception {
        for (Mode mode : List.of(Mode.LIGHT, Mode.DARK)) {
            for (String scale : List.of("1", "1.5")) {
                System.setProperty("flatlaf.uiScale", scale);
                SwingUtilities.invokeAndWait(() -> {
                    ServerThemeManager.install(mode);
                    ServerFrame frame = new ServerFrame();
                    try {
                        frame.setSize(1280, 720);
                        frame.addNotify();
                        frame.validate();
                        List<JButton> buttons = new ArrayList<>();
                        collect(frame.getContentPane(), JButton.class, buttons);
                        List<JButton> menus = buttons.stream()
                                .filter(button -> button.getClientProperty("page") != null).toList();
                        assertEquals(PAGES.size(), menus.size());
                        JButton network = menus.stream().filter(button -> "network".equals(
                                button.getClientProperty("page"))).findFirst().orElseThrow();
                        assertMenusFit(menus);
                        int originalWidth = network.getWidth();
                        network.setFont(network.getFont().deriveFont(21f));
                        frame.validate();
                        assertTrue(network.getWidth() > originalWidth,
                                "Sidebar must grow when actual menu font metrics grow");
                        assertMenusFit(menus);
                    } finally {
                        frame.dispose();
                    }
                });
            }
        }
    }

    private static void assertMenusFit(List<JButton> menus) {
        for (JButton button : menus) {
            Insets insets = button.getInsets();
            int required = button.getFontMetrics(button.getFont()).stringWidth(button.getText())
                    + button.getIcon().getIconWidth() + button.getIconTextGap() + insets.left + insets.right;
            assertTrue(button.getWidth() >= required, button.getText() + " needs " + required
                    + "px but has " + button.getWidth());
            JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, button);
            assertNotNull(viewport);
            Rectangle bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(),
                    viewport.getView());
            assertTrue(bounds.x >= 0 && bounds.x + bounds.width <= viewport.getExtentSize().width,
                    button.getText() + " must fit inside the viewport with the vertical scrollbar present");
        }
    }

    @Test
    void clippingDetectorCatchesLabelsWiderThanTheirParent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel narrow = new JPanel(null);
                narrow.setBounds(0, 0, 60, 30);
                JLabel wide = new JLabel("Người dùng online hôm nay");
                wide.setBounds(0, 0, 300, 30);
                narrow.add(wide);
                JLabel truncated = new JLabel("Tổng bài viết trong tháng");
                truncated.setBounds(0, 40, 50, 20);
                JPanel root = new JPanel(null);
                root.add(narrow);
                root.add(truncated);
                frame.setContentPane(root);
                frame.setSize(400, 200);
                frame.addNotify();
                frame.validate();
                List<String> problems = clippedLabels(root, "mẫu");
                assertEquals(2, problems.size(), String.join("\n", problems));
            } finally {
                frame.dispose();
            }
        });
    }


    static List<String> clippedLabels(Container root, String context) {
        List<String> result = new ArrayList<>();
        List<JComponent> components = new ArrayList<>();
        collect(root, JComponent.class, components);
        for (JComponent component : components) {
            String text = component instanceof JLabel label ? label.getText()
                    : component instanceof AbstractButton button ? button.getText() : null;
            if (text == null || text.isBlank() || text.startsWith("<html")) continue;
            if (!component.isShowing() && !visibleInTree(component)) continue;
            if (component.getWidth() <= 0 || component.getHeight() <= 0) continue;
            if (SwingUtilities.getAncestorOfClass(JTable.class, component) != null) continue;
            Insets insets = component.getInsets();
            FontMetrics metrics = component.getFontMetrics(component.getFont());
            int iconWidth = 0;
            Icon icon = component instanceof JLabel label ? label.getIcon() : ((AbstractButton) component).getIcon();
            int gap = component instanceof JLabel label ? label.getIconTextGap() : ((AbstractButton) component).getIconTextGap();
            if (icon != null) iconWidth = icon.getIconWidth() + gap;
            int needed = metrics.stringWidth(text) + iconWidth + insets.left + insets.right;
            int available = Math.min(component.getWidth(), visibleWidth(component));
            if (needed > available + 2) {
                result.add(context + ": \"" + text + "\" cần " + needed + "px nhưng chỉ có " + available
                        + "px (" + component.getClass().getSimpleName() + ")");
            }
        }
        return result;
    }





    private static int visibleWidth(Component component) {
        Rectangle visible = new Rectangle(0, 0, component.getWidth(), component.getHeight());
        Component child = component;
        for (Container parent = component.getParent(); parent != null && !(parent instanceof Window);
             parent = parent.getParent()) {
            if (parent instanceof JViewport) break;
            visible.translate(child.getX(), child.getY());
            visible = visible.intersection(new Rectangle(0, 0, parent.getWidth(), parent.getHeight()));
            if (visible.isEmpty()) return component.getWidth();
            child = parent;
        }
        return visible.width;
    }

    private static boolean visibleInTree(Component component) {
        for (Component current = component; current != null; current = current.getParent()) {
            if (current instanceof Window) return true;
            if (!current.isVisible()) return false;
        }
        return false;
    }

    static <T> void collect(Container root, Class<T> type, List<T> result) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) result.add(type.cast(component));
            if (component instanceof Container container) collect(container, type, result);
        }
    }

    private static double averageLuminance(BufferedImage image) {
        double total = 0;
        int samples = 0;
        for (int y = 0; y < image.getHeight(); y += 7) {
            for (int x = 0; x < image.getWidth(); x += 7) {
                int rgb = image.getRGB(x, y);
                total += (0.2126 * ((rgb >> 16) & 0xFF) + 0.7152 * ((rgb >> 8) & 0xFF) + 0.0722 * (rgb & 0xFF)) / 255.0;
                samples++;
            }
        }
        return total / samples;
    }

    private static void write(BufferedImage image, String name) {
        try {
            ImageIO.write(image, "png", OUTPUT.resolve(name).toFile());
        } catch (IOException exception) {
            throw new AssertionError("Không ghi được ảnh " + name, exception);
        }
    }
}
