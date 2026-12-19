package com.studyconnect.client.view.ai;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafeMarkdownTest {
    @Test
    void escapesEveryHtmlTagTheModelWrites() {
        String html = SafeMarkdown.toHtml("<script>alert(1)</script>\n<img src=http://x/a.png onerror=alert(1)>"
                + "\n<a href=\"javascript:alert(1)\">bấm</a> <iframe src=//evil></iframe> <style>*{}</style>");
        String lower = html.toLowerCase(Locale.ROOT);
        for (String tag : new String[]{"<script", "<img", "<a ", "<iframe", "<style", "<link", "<base", "<object"}) {
            assertFalse(lower.contains(tag), tag + " lọt vào: " + html);
        }
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
    }

    @Test
    void imagesAndLinksBecomeTextSoNothingRemoteIsLoaded() {
        String html = SafeMarkdown.toHtml("Xem ![sơ đồ](http://tracker.example/p.png) và [tài liệu](https://example.com/a)"
                + " hoặc [x](javascript:alert(1))");
        assertFalse(html.contains("<img"));
        assertFalse(html.contains("<a"));
        assertFalse(html.contains("src="));
        assertFalse(html.contains("href="));
        assertTrue(html.contains("[Ảnh: sơ đồ]"), html);
        assertTrue(html.contains("tài liệu (https://example.com/a)"), html);
    }

    @Test
    void rendersCommonMarkdown() {
        String html = SafeMarkdown.toHtml("""
                ## Ngăn xếp
                Ngăn xếp là **LIFO**, hàng đợi là *FIFO*. Dùng `push()`.

                - Thêm
                - Lấy ra

                1. Bước một
                2. Bước hai

                > Ghi nhớ

                | Thao tác | Độ phức tạp |
                |---|:---:|
                | push | O(1) |
                | <b>pop</b> | O(1) |

                ---
                ```java
                if (a < b && c > d) { System.out.println("<x>"); }
                ```
                """);
        assertTrue(html.contains("<h3>Ngăn xếp</h3>"), html);
        assertTrue(html.contains("<b>LIFO</b>"));
        assertTrue(html.contains("<i>FIFO</i>"));
        assertTrue(html.contains("<code>push()</code>"));
        assertTrue(html.contains("<ul><li>Thêm</li><li>Lấy ra</li></ul>"));
        assertTrue(html.contains("<ol><li>Bước một</li><li>Bước hai</li></ol>"));
        assertTrue(html.contains("<blockquote>Ghi nhớ</blockquote>"));
        assertTrue(html.contains("<th>Thao tác</th><th>Độ phức tạp</th>"), html);
        assertTrue(html.contains("<td>&lt;b&gt;pop&lt;/b&gt;</td>"), "HTML trong ô bảng vẫn bị escape: " + html);
        assertTrue(html.contains("<hr>"));
        assertTrue(html.contains("<pre class=\"code\">if (a &lt; b &amp;&amp; c &gt; d) { System.out.println(&quot;&lt;x&gt;&quot;); }</pre>"),
                html);
    }

    @Test
    void codeIsNotFormattedAndUnclosedFencesAreSafe() {
        assertEquals("<p><code>**a** &lt;i&gt;</code> <b>b</b></p>", SafeMarkdown.toHtml("`**a** <i>` **b**"));
        String html = SafeMarkdown.toHtml("```\n<script>x</script>");
        assertTrue(html.startsWith("<pre class=\"code\">&lt;script&gt;"), html);
        assertEquals("", SafeMarkdown.toHtml(null));
        assertEquals("", SafeMarkdown.toHtml("   \n "));
    }

    @Test
    void formulasRenderAsEscapedUnicodeWithoutBreakingPricesOrCode() {
        assertEquals("<p>Nghiệm <span class=\"math\">x = (-b ± √(b² - 4ac))/(2a)</span> khi Δ ≥ 0</p>",
                SafeMarkdown.toHtml("Nghiệm $x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}$ khi Δ ≥ 0"));
        assertEquals("<div class=\"math\">∑ᵢ₌₁ⁿ i = n(n+1)/2</div>", SafeMarkdown.toHtml("$$\\sum_{i=1}^{n} i = \\frac{n(n+1)}{2}$$"));
        assertEquals("<p>A</p><div class=\"math\">a² + b² = c²<br>c = √(a² + b²)</div><p>B</p>",
                SafeMarkdown.toHtml("A\n$$\na^2 + b^2 = c^2 \\\\\nc = \\sqrt{a^2 + b^2}\n$$\nB"));
        assertEquals("<div class=\"math\">E = mc²</div>", SafeMarkdown.toHtml("\\[E = mc^2\\]"));
        assertEquals("<p>Đổi <span class=\"math\">α → β</span> nhé</p>", SafeMarkdown.toHtml("Đổi \\(\\alpha \\to \\beta\\) nhé"));
        assertEquals("<p>Giá $5 và $10</p>", SafeMarkdown.toHtml("Giá $5 và $10"), "Tiền tệ không bị coi là công thức");
        assertEquals("<p><code>$x^2$</code></p>", SafeMarkdown.toHtml("`$x^2$`"), "Code giữ nguyên");
        String html = SafeMarkdown.toHtml("$\\text{<script>alert(1)</script>}$");
        assertFalse(html.contains("<script>"), html);
        assertTrue(html.contains("&lt;script&gt;"), html);
    }

    @Test
    void veryLongAnswersAreCut() {
        String html = SafeMarkdown.toHtml("a".repeat(SafeMarkdown.MAX_INPUT_CHARS + 5000));
        assertTrue(html.length() < SafeMarkdown.MAX_INPUT_CHARS + 100);
        assertTrue(html.contains("…"));
    }
}
