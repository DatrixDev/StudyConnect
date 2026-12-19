package com.studyconnect.client.view.component;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.view.auth.LoginFrame;
import com.studyconnect.client.view.document.DocumentLibraryPanel;
import com.studyconnect.client.view.learning.LearningPage;
import com.studyconnect.client.view.main.MainFrame;
import com.studyconnect.client.view.message.MessagesPanel;
import com.studyconnect.client.view.moderation.ModeratorCenterPanel;
import com.studyconnect.client.view.study.StudyGroupsPanel;
import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.DesignTokens.Mode;
import com.studyconnect.common.ui.ThemeHtml;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Vẽ màn hình đăng nhập và các trang chính của Client ở chế độ Sáng/Tối, hai kích thước và tỉ lệ phóng (spec §36–37:
 * kiểm tra resize/DPI). Ảnh lưu ở {@code client/target/ui-screenshots}; test kiểm tra nền đúng chế độ, không có nhãn
 * bị cắt chữ, và đổi chế độ khi đang chạy được lưu lại.
 */
@EnabledIfSystemProperty(named = "studyconnect.test.gui", matches = "true")
class ClientThemeRenderTest {
    private static final Path OUTPUT = Path.of("target", "ui-screenshots");
    private static final List<String> MENUS = List.of("Bảng tin", "Tin nhắn", "Nhóm học tập", "Tài liệu", "Nexora AI",
            "Kiểm duyệt");

    @AfterEach
    void restore() throws Exception {
        System.clearProperty("flatlaf.uiScale");
        System.clearProperty(ThemeManager.SETTINGS_PROPERTY);
        SwingUtilities.invokeAndWait(() -> ThemeManager.install(Mode.LIGHT));
    }

    @Test
    @Timeout(value = 180, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void loginAndMainPagesRenderInLightAndDark() throws Exception {
        Files.createDirectories(OUTPUT);
        List<String> problems = new ArrayList<>();
        record Variant(Mode mode, int width, int height, String scale) {
        }
        for (Variant variant : List.of(new Variant(Mode.LIGHT, 1280, 720, "1"), new Variant(Mode.DARK, 1280, 720, "1"),
                new Variant(Mode.LIGHT, 1920, 1080, "1.5"), new Variant(Mode.DARK, 1920, 1080, "1.5"))) {
            System.setProperty("flatlaf.uiScale", variant.scale());
            String prefix = "client-" + variant.mode().key() + "-" + variant.width() + "x" + variant.height() + "@"
                    + variant.scale();
            SwingUtilities.invokeAndWait(() -> {
                ThemeManager.install(variant.mode());
                LoginFrame login = new LoginFrame();
                try {
                    login.addNotify();
                    login.validate();
                    // Nửa trái là ảnh minh họa thương hiệu (luôn sáng); chỉ đo độ sáng phần biểu mẫu bên phải.
                    capture(login, prefix + "-login", variant.mode(), problems, 0.5);
                } finally {
                    login.dispose();
                }

                MainFrame frame = new MainFrame(new FileTransferClient("127.0.0.1", 1));
                try {
                    frame.setMessagesPanel(new MessagesPanel(1L));
                    frame.setStudyGroupsPanel(new StudyGroupsPanel(1L));
                    frame.setDocumentsPanel(new DocumentLibraryPanel(false));
                    frame.setLearningPage(new LearningPage());
                    frame.setLearningMenuVisible(true);
                    frame.setModerationPanel(new ModeratorCenterPanel());
                    frame.setModerationMenuVisible(true);
                    frame.setSize(variant.width(), variant.height());
                    frame.addNotify();
                    frame.validate();
                    List<AbstractButton> buttons = new ArrayList<>();
                    collect(frame.getContentPane(), AbstractButton.class, buttons);
                    for (String menu : MENUS) {
                        clickMenu(buttons, menu);
                        frame.validate();
                        capture(frame, prefix + "-" + slug(menu), variant.mode(), problems);
                    }
                    clickMenu(buttons, "Nexora AI");
                    clickToggle(buttons, "Học tập");
                    frame.validate();
                    capture(frame, prefix + "-nexora-hoc-tap", variant.mode(), problems);
                } finally {
                    frame.dispose();
                }
            });
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    @Test
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void switchingModeAtRuntimeIsSavedAndUpdatesHtmlAndDetachedPopups(@TempDir Path directory) throws Exception {
        Path settings = directory.resolve("client-ui.properties");
        System.setProperty(ThemeManager.SETTINGS_PROPERTY, settings.toString());
        SwingUtilities.invokeAndWait(() -> {
            ThemeManager.installSaved();
            assertEquals(Mode.LIGHT, DesignTokens.mode(), "Chưa có file cài đặt thì dùng Sáng");
            JFrame window = new JFrame();
            JLabel html = new JLabel("<html><span style='color:" + ThemeHtml.css(MainTheme.MUTED) + "'>x</span></html>");
            window.add(html);
            JPopupMenu detached = new JPopupMenu();
            JLabel popupLabel = new JLabel("thông báo");
            detached.add(popupLabel);
            ThemeManager.track(detached);
            Color before = detached.getBackground();
            try {
                window.addNotify();
                ThemeManager.switchTo(Mode.DARK);
                assertEquals(Mode.DARK, DesignTokens.mode());
                assertTrue(html.getText().contains(ThemeHtml.css(MainTheme.MUTED)), "Màu HTML đổi theo chế độ Tối");
                assertNotEquals(before.getRGB(), detached.getBackground().getRGB(), "Popup đang ẩn cũng đổi giao diện");
            } finally {
                window.dispose();
            }
        });
        assertTrue(Files.readString(settings).contains("ui.theme=dark"));
        SwingUtilities.invokeAndWait(() -> {
            ThemeManager.install(Mode.LIGHT);
            ThemeManager.installSaved();
            assertEquals(Mode.DARK, DesignTokens.mode(), "Mở lại ứng dụng dùng chế độ đã lưu");
        });
        Files.writeString(settings, "ui.theme=tím\n");
        SwingUtilities.invokeAndWait(() -> {
            ThemeManager.installSaved();
            assertEquals(Mode.LIGHT, DesignTokens.mode(), "Giá trị hỏng thì quay về Sáng");
        });
    }

    /** Mục sidebar tìm theo tên trợ năng; không dùng getText vì nút khác (ví dụ "Tài liệu" của khung soạn bài) trùng chữ. */
    private static void clickMenu(List<AbstractButton> buttons, String text) {
        AbstractButton button = buttons.stream().filter(candidate -> candidate instanceof SidebarMenuButton
                        && text.equals(candidate.getAccessibleContext().getAccessibleName()))
                .findFirst().orElse(null);
        assertNotNull(button, "Thiếu mục sidebar " + text);
        button.doClick(0);
    }

    private static void clickToggle(List<AbstractButton> buttons, String text) {
        AbstractButton button = buttons.stream().filter(candidate -> candidate instanceof JToggleButton
                        && text.equals(candidate.getText()) && visibleInTree(candidate))
                .findFirst().orElse(null);
        assertNotNull(button, "Thiếu thẻ " + text);
        button.doClick(0);
    }

    private static void capture(Window window, String name, Mode mode, List<String> problems) {
        capture(window, name, mode, problems, 0);
    }

    private static void capture(Window window, String name, Mode mode, List<String> problems, double skipLeft) {
        Container content = window instanceof RootPaneContainer root ? root.getContentPane() : window;
        int width = Math.max(1, content.getWidth());
        int height = Math.max(1, content.getHeight());
        // Vẽ theo tỉ lệ màn hình (HiDPI) như khi hiện thật, để chữ không lệch vài điểm ảnh so với số đo.
        java.awt.geom.AffineTransform screen = window.getGraphicsConfiguration().getDefaultTransform();
        BufferedImage image = new BufferedImage((int) Math.ceil(width * screen.getScaleX()),
                (int) Math.ceil(height * screen.getScaleY()), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(screen.getScaleX(), screen.getScaleY());
        try {
            content.paint(graphics);
        } finally {
            graphics.dispose();
        }
        try {
            ImageIO.write(image, "png", OUTPUT.resolve(name + ".png").toFile());
        } catch (IOException exception) {
            throw new AssertionError("Không ghi được ảnh " + name, exception);
        }
        double luminance = averageLuminance(image, (int) (image.getWidth() * skipLeft));
        if (mode == Mode.DARK ? luminance > 0.35 : luminance < 0.5) {
            problems.add(name + ": độ sáng trung bình " + String.format("%.2f", luminance) + " không khớp chế độ "
                    + mode.label());
        }
        problems.addAll(clippedLabels(content, name));
    }

    private static List<String> clippedLabels(Container root, String context) {
        List<String> result = new ArrayList<>();
        List<JComponent> components = new ArrayList<>();
        collect(root, JComponent.class, components);
        for (JComponent component : components) {
            String text = component instanceof JLabel label ? label.getText()
                    : component instanceof AbstractButton button ? button.getText() : null;
            if (text == null || text.isBlank() || text.startsWith("<html")) continue;
            if (!visibleInTree(component) || component.getWidth() <= 0 || component.getHeight() <= 0) continue;
            if (SwingUtilities.getAncestorOfClass(JTable.class, component) != null
                    || SwingUtilities.getAncestorOfClass(JList.class, component) != null) continue;
            Insets insets = component.getInsets();
            FontMetrics metrics = component.getFontMetrics(component.getFont());
            Icon icon = component instanceof JLabel label ? label.getIcon() : ((AbstractButton) component).getIcon();
            int gap = component instanceof JLabel label ? label.getIconTextGap()
                    : ((AbstractButton) component).getIconTextGap();
            int needed = metrics.stringWidth(text) + (icon == null ? 0 : icon.getIconWidth() + gap) + insets.left
                    + insets.right;
            int available = Math.min(component.getWidth(), visibleWidth(component));
            if (needed > available + 2) {
                result.add(context + ": \"" + text + "\" cần " + needed + "px nhưng chỉ có " + available + "px ("
                        + component.getClass().getSimpleName() + ")");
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

    private static <T> void collect(Container root, Class<T> type, List<T> result) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) result.add(type.cast(component));
            if (component instanceof Container container) collect(container, type, result);
        }
    }

    private static double averageLuminance(BufferedImage image, int fromX) {
        double total = 0;
        int samples = 0;
        for (int y = 0; y < image.getHeight(); y += 7) {
            for (int x = fromX; x < image.getWidth(); x += 7) {
                int rgb = image.getRGB(x, y);
                total += (0.2126 * ((rgb >> 16) & 0xFF) + 0.7152 * ((rgb >> 8) & 0xFF) + 0.0722 * (rgb & 0xFF)) / 255.0;
                samples++;
            }
        }
        return total / samples;
    }

    private static String slug(String text) {
        return java.text.Normalizer.normalize(text.replace('đ', 'd').replace('Đ', 'D'), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
    }
}
