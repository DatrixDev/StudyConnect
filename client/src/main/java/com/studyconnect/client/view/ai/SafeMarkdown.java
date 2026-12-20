package com.studyconnect.client.view.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chuyển câu trả lời Markdown của Nexora AI thành HTML cho {@code JEditorPane}.
 *
 * <p>An toàn trước nội dung do model sinh ra: mọi ký tự HTML trong câu trả lời đều được escape trước,
 * chỉ các thẻ do lớp này tạo ra mới xuất hiện. Không bao giờ sinh {@code <img>}, {@code <a>}, {@code <script>},
 * {@code <link>}, {@code <style>} hay thuộc tính URL, nên trình hiển thị không tải tài nguyên từ xa; liên kết và
 * ảnh Markdown được hiển thị dưới dạng chữ.
 *
 * <p>Hỗ trợ: tiêu đề (#..######), đoạn văn, xuống dòng, **đậm**, *nghiêng*, `code`, khối ```code```,
 * danh sách có/không đánh số, trích dẫn (&gt;), đường kẻ ngang, bảng Markdown, công thức LaTeX
 * ({@code $...$}, {@code \(...\)}, khối {@code $$...$$}, {@code \[...\]}) hiển thị bằng ký tự Unicode qua {@link MathText}.
 */
public final class SafeMarkdown {
    /** Giới hạn để câu trả lời quá dài không làm treo giao diện. */
    public static final int MAX_INPUT_CHARS = 60_000;

    private static final Pattern ORDERED = Pattern.compile("^\\s{0,3}(\\d{1,9})[.)]\\s+(.*)$");
    private static final Pattern UNORDERED = Pattern.compile("^\\s{0,3}[-*+]\\s+(.*)$");
    private static final Pattern HEADING = Pattern.compile("^\\s{0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern RULE = Pattern.compile("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$");
    private static final Pattern TABLE_SEPARATOR = Pattern.compile("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$");
    private static final Pattern IMAGE = Pattern.compile("!\\[([^\\]]*)]\\(([^)\\s]*)[^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\(([^)\\s]*)[^)]*\\)");
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*|__(.+?)__");
    private static final Pattern INLINE_MATH = Pattern.compile(
            "\\$\\$(.+?)\\$\\$|\\\\\\((.+?)\\\\\\)|(?<![\\\\$\\w])\\$(?=\\S)([^$\n]+?)(?<=\\S)\\$(?![\\d$])");
    private static final Pattern ITALIC = Pattern.compile("(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![*\\w])|(?<![_\\w])_(?!\\s)(.+?)(?<!\\s)_(?![_\\w])");

    private SafeMarkdown() {
    }

    /** Phần thân HTML (không có thẻ html/head/body). */
    public static String toHtml(String markdown) {
        if (markdown == null || markdown.isBlank()) return "";
        String text = markdown.length() > MAX_INPUT_CHARS
                ? markdown.substring(0, MAX_INPUT_CHARS) + "\n\n…"
                : markdown;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder html = new StringBuilder();
        List<String> paragraph = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flushParagraph(html, paragraph);
                String fence = trimmed.substring(0, 3);
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith(fence)) {
                    if (!code.isEmpty()) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                i++; // bỏ dòng đóng (nếu có)
                html.append("<pre class=\"code\">").append(escape(code.toString())).append("</pre>");
                continue;
            }
            if (trimmed.isEmpty()) {
                flushParagraph(html, paragraph);
                i++;
                continue;
            }
            String mathClose = blockMathClose(trimmed);
            if (mathClose != null) {
                flushParagraph(html, paragraph);
                StringBuilder formula = new StringBuilder();
                if (trimmed.length() > 4 && trimmed.endsWith(mathClose)) {
                    formula.append(trimmed, 2, trimmed.length() - 2);
                    i++;
                } else {
                    formula.append(trimmed.substring(2));
                    i++;
                    while (i < lines.length && !lines[i].trim().endsWith(mathClose)) {
                        formula.append('\n').append(lines[i]);
                        i++;
                    }
                    if (i < lines.length) {
                        String last = lines[i].trim();
                        formula.append('\n').append(last, 0, last.length() - 2);
                        i++;
                    }
                }
                html.append("<div class=\"math\">")
                        .append(escape(MathText.toUnicode(formula.toString())).replace("\n", "<br>"))
                        .append("</div>");
                continue;
            }
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                flushParagraph(html, paragraph);
                int level = Math.min(4, heading.group(1).length() + 1);
                html.append("<h").append(level).append('>').append(inline(heading.group(2)))
                        .append("</h").append(level).append('>');
                i++;
                continue;
            }
            if (RULE.matcher(line).matches()) {
                flushParagraph(html, paragraph);
                html.append("<hr>");
                i++;
                continue;
            }
            if (isTableRow(trimmed) && i + 1 < lines.length && TABLE_SEPARATOR.matcher(lines[i + 1]).matches()) {
                flushParagraph(html, paragraph);
                List<String> header = cells(trimmed);
                html.append("<table class=\"grid\" cellspacing=\"0\" cellpadding=\"4\"><tr>");
                for (String cell : header) html.append("<th>").append(inline(cell)).append("</th>");
                html.append("</tr>");
                i += 2;
                while (i < lines.length && isTableRow(lines[i].trim())) {
                    List<String> row = cells(lines[i].trim());
                    html.append("<tr>");
                    for (int c = 0; c < header.size(); c++) {
                        html.append("<td>").append(c < row.size() ? inline(row.get(c)) : "").append("</td>");
                    }
                    html.append("</tr>");
                    i++;
                }
                html.append("</table>");
                continue;
            }
            if (UNORDERED.matcher(line).matches() || ORDERED.matcher(line).matches()) {
                flushParagraph(html, paragraph);
                boolean ordered = ORDERED.matcher(line).matches();
                html.append(ordered ? "<ol>" : "<ul>");
                while (i < lines.length) {
                    Matcher item = (ordered ? ORDERED : UNORDERED).matcher(lines[i]);
                    if (!item.matches()) break;
                    html.append("<li>").append(inline(item.group(ordered ? 2 : 1))).append("</li>");
                    i++;
                }
                html.append(ordered ? "</ol>" : "</ul>");
                continue;
            }
            if (trimmed.startsWith(">")) {
                flushParagraph(html, paragraph);
                List<String> quote = new ArrayList<>();
                while (i < lines.length && lines[i].trim().startsWith(">")) {
                    quote.add(lines[i].trim().substring(1).trim());
                    i++;
                }
                html.append("<blockquote>").append(String.join("<br>", quote.stream().map(SafeMarkdown::inline).toList()))
                        .append("</blockquote>");
                continue;
            }
            paragraph.add(trimmed);
            i++;
        }
        flushParagraph(html, paragraph);
        return html.toString();
    }

    /** Văn bản thuần để sao chép (bỏ cú pháp code fence, giữ nguyên nội dung). */
    public static String plainText(String markdown) {
        return markdown == null ? "" : markdown.strip();
    }

    private static void flushParagraph(StringBuilder html, List<String> paragraph) {
        if (paragraph.isEmpty()) return;
        html.append("<p>").append(String.join("<br>", paragraph.stream().map(SafeMarkdown::inline).toList()))
                .append("</p>");
        paragraph.clear();
    }

    /**
     * Dấu đóng nếu dòng mở một khối công thức: "$$...$$" hoặc "\[...\]" trên một dòng, hoặc dòng bắt đầu bằng
     * "$$"/"\[" mà không đóng trên cùng dòng; null nếu không phải. "$$a$$ và $$b$$" là đoạn văn (công thức trong dòng).
     */
    private static String blockMathClose(String trimmed) {
        String close;
        if (trimmed.startsWith("$$")) close = "$$";
        else if (trimmed.startsWith("\\[")) close = "\\]";
        else return null;
        int next = trimmed.indexOf(close, 2);
        if (next < 0) return close;                          // mở khối nhiều dòng
        return next == trimmed.length() - 2 ? close : null;  // đóng ngay cuối dòng mới là khối
    }

    private static boolean isTableRow(String line) {
        return line.startsWith("|") && line.length() > 1 && line.indexOf('|', 1) > 0;
    }

    private static List<String> cells(String line) {
        String body = line.strip();
        if (body.startsWith("|")) body = body.substring(1);
        if (body.endsWith("|")) body = body.substring(0, body.length() - 1);
        List<String> result = new ArrayList<>();
        for (String cell : body.split("\\|", -1)) result.add(cell.trim());
        return result;
    }

    /** Định dạng trong dòng; code giữ nguyên chữ, phần còn lại escape trước khi thêm thẻ. */
    static String inline(String text) {
        StringBuilder out = new StringBuilder();
        int index = 0;
        while (index < text.length()) {
            int start = text.indexOf('`', index);
            if (start < 0) {
                out.append(formatWithMath(text.substring(index)));
                break;
            }
            int end = text.indexOf('`', start + 1);
            if (end < 0) {
                out.append(formatWithMath(text.substring(index)));
                break;
            }
            out.append(formatWithMath(text.substring(index, start)));
            out.append("<code>").append(escape(text.substring(start + 1, end))).append("</code>");
            index = end + 1;
        }
        return out.toString();
    }

    /** Công thức trong dòng hiển thị bằng ký tự Unicode; phần chữ còn lại định dạng Markdown bình thường. */
    private static String formatWithMath(String raw) {
        Matcher math = INLINE_MATH.matcher(raw);
        StringBuilder out = new StringBuilder();
        int index = 0;
        while (math.find()) {
            out.append(format(raw.substring(index, math.start())));
            String formula = math.group(1) != null ? math.group(1) : math.group(2) != null ? math.group(2) : math.group(3);
            out.append("<span class=\"math\">").append(escape(MathText.toUnicode(formula).replace('\n', ' ')))
                    .append("</span>");
            index = math.end();
        }
        out.append(format(raw.substring(index)));
        return out.toString();
    }

    private static String format(String raw) {
        String text = IMAGE.matcher(raw).replaceAll(match -> Matcher.quoteReplacement(
                "[Ảnh: " + (match.group(1).isBlank() ? "không có mô tả" : match.group(1)) + "]"));
        text = LINK.matcher(text).replaceAll(match -> Matcher.quoteReplacement(
                match.group(1).equals(match.group(2)) ? match.group(1) : match.group(1) + " (" + match.group(2) + ")"));
        String escaped = escape(text);
        escaped = BOLD.matcher(escaped).replaceAll(match -> Matcher.quoteReplacement(
                "<b>" + (match.group(1) != null ? match.group(1) : match.group(2)) + "</b>"));
        escaped = ITALIC.matcher(escaped).replaceAll(match -> Matcher.quoteReplacement(
                "<i>" + (match.group(1) != null ? match.group(1) : match.group(2)) + "</i>"));
        return escaped;
    }

    public static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> {
                    if (c < 0x20 && c != '\n' && c != '\t') out.append(' ');
                    else out.append(c);
                }
            }
        }
        return out.toString();
    }
}
