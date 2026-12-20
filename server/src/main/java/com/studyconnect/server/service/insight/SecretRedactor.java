package com.studyconnect.server.service.insight;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Che các chuỗi trông giống bí mật trước khi gửi văn bản cho model: mật khẩu, token, khóa API, grant AI, chuỗi kết nối
 * database, khóa riêng, chuỗi ngẫu nhiên dài. Áp dụng cho mọi văn bản tự do (nội dung bị báo cáo, mô tả sự kiện bảo
 * mật). Đây là lớp bảo vệ thứ hai: Server vốn không đưa mật khẩu hay token phiên vào các dữ liệu này.
 */
public final class SecretRedactor {
    public static final String MASK = "[đã che]";

    private record Rule(Pattern pattern, String replacement) {
    }

    private static final List<Rule> RULES = List.of(
            // Khối khóa riêng PEM.
            new Rule(Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z ]*PRIVATE KEY-----|$)"),
                    MASK),
            // Chuỗi kết nối có mật khẩu: scheme://user:pass@host
            new Rule(Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]{1,20}://[^\\s:/@]{1,64}):[^\\s@/]{1,128}@"), "$1:" + MASK + "@"),
            // Header Authorization / Bearer.
            new Rule(Pattern.compile("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]{8,}"), "$1 " + MASK),
            // key=value hoặc key: value với tên khóa nhạy cảm.
            new Rule(Pattern.compile("(?i)\\b(pass(?:word|wd)?|mật\\s*khẩu|pwd|secret|token|api[_-]?key|access[_-]?key"
                    + "|private[_-]?key|session(?:[_-]?id)?|auth(?:orization)?|credential)s?\\s*[=:]\\s*"
                    + "(\"[^\"]{1,200}\"|'[^']{1,200}'|[^\\s,;&]{1,200})"), "$1=" + MASK),
            // Grant AI nội bộ và token dạng khóa phổ biến.
            new Rule(Pattern.compile("\\baig_[A-Za-z0-9_-]{6,}"), MASK),
            new Rule(Pattern.compile("\\b(sk|pk|rk|ghp|gho|xox[abp])[-_][A-Za-z0-9_-]{16,}"), MASK),
            new Rule(Pattern.compile("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}"), MASK),
            // Chuỗi hex/base64 dài liền mạch (khóa, hash phiên).
            new Rule(Pattern.compile("\\b[A-Fa-f0-9]{32,}\\b"), MASK),
            new Rule(Pattern.compile("(?<![A-Za-z0-9+/])[A-Za-z0-9+/_-]{40,}={0,2}"), MASK));

    private SecretRedactor() {
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) return text;
        String result = text;
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(result);
            result = matcher.replaceAll(rule.replacement());
        }
        return result;
    }

    /** Che bí mật rồi cắt theo độ dài tối đa; bỏ ký tự điều khiển (trừ xuống dòng, tab). */
    public static String clean(String text, int max) {
        if (text == null) return null;
        String value = redact(text).replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "").trim();
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
