package com.studyconnect.common.ui;

import com.studyconnect.common.ui.DesignTokens.Mode;
import com.studyconnect.common.ui.DesignTokens.Token;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Màu trong HTML của nhãn đổi theo chế độ Sáng/Tối. */
class ThemeHtmlTest {

    @AfterEach
    void restoreLight() {
        DesignTokens.setMode(Mode.LIGHT);
    }

    @Test
    void textTokensHaveDistinctColorsInEachMode() {
        for (Mode mode : Mode.values()) {
            Set<Integer> seen = new HashSet<>();
            for (Token token : ThemeHtml.TEXT_TOKENS) {
                // PRIMARY giống nhau ở hai chế độ nên đổi sang chính nó; các token còn lại phải khác nhau để đổi đúng.
                assertTrue(seen.add(token.argb(mode)), mode + ": " + token + " trùng mã màu với token khác");
            }
        }
    }

    @Test
    void retintSwapsOnlyThemeTextColors() {
        String muted = ThemeHtml.css(Token.TEXT_MUTED);
        assertEquals(String.format("#%06x", Token.TEXT_MUTED.argb(Mode.LIGHT) & 0xFFFFFF), muted);
        String html = "<html><b>An</b><br><span style='color:" + muted + "'>@an</span>"
                + "<font color=\"" + ThemeHtml.css(Token.HEADING).toUpperCase() + "\">x</font>"
                + "<span style='color:#abcdef'>khác</span> #" + muted.substring(1) + "</html>";
        String dark = ThemeHtml.retint(html, Mode.LIGHT, Mode.DARK);
        assertTrue(dark.contains("color:" + String.format("#%06x", Token.TEXT_MUTED.argb(Mode.DARK) & 0xFFFFFF)));
        assertTrue(dark.contains("color=\"#" + String.format("%06x", Token.HEADING.argb(Mode.DARK) & 0xFFFFFF)));
        assertTrue(dark.contains("color:#abcdef"), "Màu không thuộc bảng token giữ nguyên");
        assertTrue(dark.endsWith(" #" + muted.substring(1) + "</html>"), "Chỉ đổi giá trị thuộc tính color");
        assertEquals(html, ThemeHtml.retint(dark, Mode.DARK, Mode.LIGHT).replace("color=\"#073b70", "color=\"#073B70"));
        assertSame(html, ThemeHtml.retint(html, Mode.LIGHT, Mode.LIGHT));
        assertEquals("Không phải HTML #5e6e83", ThemeHtml.retint("Không phải HTML #5e6e83", Mode.LIGHT, Mode.DARK));
    }

    @Test
    void retintWalksLabelsButtonsAndTooltips() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String muted = ThemeHtml.css(Token.TEXT_MUTED);
            JPanel root = new JPanel();
            JLabel label = new JLabel("<html><span style='color:" + muted + "'>a</span></html>");
            JButton button = new JButton("<html><span style='color:" + muted + "'>b</span></html>");
            button.setToolTipText("<html><span style='color:" + muted + "'>c</span></html>");
            JPanel nested = new JPanel();
            nested.add(label);
            root.add(nested);
            root.add(button);
            ThemeHtml.retint(root, Mode.LIGHT, Mode.DARK);
            String dark = String.format("#%06x", Token.TEXT_MUTED.argb(Mode.DARK) & 0xFFFFFF);
            assertTrue(label.getText().contains(dark));
            assertTrue(button.getText().contains(dark));
            assertTrue(button.getToolTipText().contains(dark));
        });
    }
}
