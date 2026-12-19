package com.studyconnect.common.ui;

import com.studyconnect.common.ui.DesignTokens.Mode;
import com.studyconnect.common.ui.DesignTokens.Token;

import javax.swing.*;
import java.awt.*;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Màu trong chuỗi HTML của nhãn Swing ({@code <span style='color:...'>}). Swing chép màu CSS vào nhãn lúc gán chữ, nên
 * View lấy mã màu bằng {@link #css(Color)} thay vì viết cứng, và khi đổi chế độ {@link #retint(Component, Mode, Mode)}
 * đổi các mã màu chữ của chế độ cũ sang chế độ mới.
 */
public final class ThemeHtml {
    /** Token dùng làm màu chữ trong HTML. Mã màu của chúng không trùng nhau trong cùng một chế độ (có test). */
    static final Token[] TEXT_TOKENS = {Token.TEXT, Token.TEXT_MUTED, Token.HEADING, Token.PRIMARY,
            Token.PRIMARY_STRONG, Token.DANGER, Token.SUCCESS, Token.WARNING, Token.INFO, Token.PLACEHOLDER,
            Token.DISABLED};
    private static final Pattern COLOR = Pattern.compile("(color\\s*[:=]\\s*['\"]?)#([0-9a-fA-F]{6})");

    private ThemeHtml() {
    }

    /** Mã CSS {@code #rrggbb} của màu theo chế độ hiện tại. */
    public static String css(Color color) {
        return String.format("#%06x", color.getRGB() & 0xFFFFFF);
    }

    public static String css(Token token) {
        return css(DesignTokens.color(token));
    }

    /** Đổi mã màu chữ của chế độ {@code from} sang {@code to}; mã màu khác giữ nguyên. */
    public static String retint(String html, Mode from, Mode to) {
        if (html == null || from == to || !html.regionMatches(true, 0, "<html", 0, 5)) return html;
        Map<String, String> mapping = new HashMap<>();
        for (Token token : TEXT_TOKENS) {
            mapping.put(String.format("%06x", token.argb(from) & 0xFFFFFF),
                    String.format("%06x", token.argb(to) & 0xFFFFFF));
        }
        Matcher matcher = COLOR.matcher(html);
        StringBuilder result = new StringBuilder(html.length());
        boolean changed = false;
        while (matcher.find()) {
            String replacement = mapping.get(matcher.group(2).toLowerCase(Locale.ROOT));
            if (replacement == null) {
                matcher.appendReplacement(result, Matcher.quoteReplacement(matcher.group()));
            } else {
                changed = true;
                matcher.appendReplacement(result, Matcher.quoteReplacement(matcher.group(1) + "#" + replacement));
            }
        }
        if (!changed) return html;
        matcher.appendTail(result);
        return result.toString();
    }

    /** Đổi màu HTML của mọi nhãn, nút và chú thích (tooltip) trong cây thành phần. */
    public static void retint(Component root, Mode from, Mode to) {
        if (root == null || from == to) return;
        if (root instanceof JLabel label) {
            String text = label.getText();
            String next = retint(text, from, to);
            if (next != text) label.setText(next);
        } else if (root instanceof AbstractButton button) {
            String text = button.getText();
            String next = retint(text, from, to);
            if (next != text) button.setText(next);
        }
        if (root instanceof JComponent component) {
            String tip = component.getToolTipText();
            String next = retint(tip, from, to);
            if (next != tip) component.setToolTipText(next);
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) retint(child, from, to);
        }
        if (root instanceof JMenu menu) {
            for (Component child : menu.getMenuComponents()) retint(child, from, to);
        }
    }
}
