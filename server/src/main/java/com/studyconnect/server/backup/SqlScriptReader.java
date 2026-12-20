package com.studyconnect.server.backup;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.util.Locale;

/**
 * Tách tệp .sql thành từng câu lệnh theo đúng quy tắc của trình khách {@code mysql}: dấu phân cách mặc định ";",
 * chỉ thị {@code DELIMITER} (dùng cho trigger), chuỗi '...' "..." `...` có ký tự thoát, chú thích -- # và /* *&#47;.
 * Chú thích điều kiện {@code /*! ... *&#47;} được giữ lại vì MySQL thực thi nó; các chú thích khác bị bỏ.
 */
public final class SqlScriptReader implements Closeable {
    private static final String DIRECTIVE = "DELIMITER";
    private final PushbackReader input;
    private String delimiter = ";";
    private boolean atLineStart = true;

    public SqlScriptReader(Reader reader) {
        this.input = new PushbackReader(reader instanceof BufferedReader ? reader : new BufferedReader(reader), 16);
    }

    /** Câu lệnh tiếp theo (đã bỏ dấu phân cách), hoặc null khi hết tệp. */
    public String next() throws IOException {
        StringBuilder statement = new StringBuilder();
        int normalRun = 0;
        while (true) {
            if (atLineStart && statement.toString().isBlank() && readDelimiterDirective()) {
                statement.setLength(0);
                continue;
            }
            int c = input.read();
            if (c < 0) {
                String rest = statement.toString().trim();
                return rest.isEmpty() ? null : rest;
            }
            atLineStart = c == '\n';
            char ch = (char) c;
            if (ch == '\'' || ch == '"' || ch == '`') {
                statement.append(ch);
                readQuoted(ch, statement);
                normalRun = 0;
                continue;
            }
            if (ch == '-' && peekIs('-') && dashCommentFollows()) {
                skipLine();
                continue;
            }
            if (ch == '#') {
                skipLine();
                continue;
            }
            if (ch == '/' && peekIs('*')) {
                input.read();
                if (peekIs('!')) {
                    statement.append("/*");
                    copyBlockComment(statement);
                    normalRun = 0;
                } else {
                    skipBlockComment();
                    statement.append(' ');
                    normalRun = 0;
                }
                continue;
            }
            statement.append(ch);
            normalRun++;
            if (normalRun >= delimiter.length() && endsWith(statement, delimiter)) {
                statement.setLength(statement.length() - delimiter.length());
                String text = statement.toString().trim();
                if (!text.isEmpty()) return text;
                statement.setLength(0);
                normalRun = 0;
            }
        }
    }

    public String delimiter() {
        return delimiter;
    }

    private boolean readDelimiterDirective() throws IOException {
        // Bỏ khoảng trắng đầu dòng (không qua dòng mới) để nhận cả "  DELIMITER ;;".
        int c;
        while ((c = input.read()) == ' ' || c == '\t') {
            // bỏ qua: khoảng trắng đầu câu lệnh không ảnh hưởng nội dung
        }
        if (c >= 0) input.unread(c);
        char[] head = new char[DIRECTIVE.length() + 1];
        int read = 0;
        while (read < head.length && (c = input.read()) >= 0) head[read++] = (char) c;
        boolean directive = read == head.length
                && new String(head, 0, DIRECTIVE.length()).toUpperCase(Locale.ROOT).equals(DIRECTIVE)
                && (head[DIRECTIVE.length()] == ' ' || head[DIRECTIVE.length()] == '\t');
        if (!directive) {
            input.unread(head, 0, read);
            return false;
        }
        StringBuilder rest = new StringBuilder();
        while ((c = input.read()) >= 0 && c != '\n') rest.append((char) c);
        atLineStart = true;
        String value = rest.toString().trim();
        if (value.isEmpty()) throw new IOException("Chỉ thị DELIMITER thiếu dấu phân cách");
        delimiter = value;
        return true;
    }

    private void readQuoted(char quote, StringBuilder statement) throws IOException {
        while (true) {
            int c = input.read();
            if (c < 0) throw new IOException("Tệp SQL kết thúc khi chuỗi chưa đóng");
            statement.append((char) c);
            if (c == '\\' && quote != '`') {
                int escaped = input.read();
                if (escaped < 0) throw new IOException("Tệp SQL kết thúc sau ký tự thoát");
                statement.append((char) escaped);
                continue;
            }
            if (c == quote) return;
        }
    }

    private boolean peekIs(char expected) throws IOException {
        int c = input.read();
        if (c >= 0) input.unread(c);
        return c == expected;
    }

    /** "--" chỉ là chú thích khi theo sau là khoảng trắng, xuống dòng hoặc hết tệp (quy tắc của MySQL). */
    private boolean dashCommentFollows() throws IOException {
        int second = input.read();
        int third = input.read();
        if (third >= 0) input.unread(third);
        input.unread(second);
        return third < 0 || third == ' ' || third == '\t' || third == '\n' || third == '\r';
    }

    private void skipLine() throws IOException {
        int c;
        while ((c = input.read()) >= 0 && c != '\n') {
            // bỏ qua
        }
        atLineStart = true;
    }

    private void skipBlockComment() throws IOException {
        int previous = 0;
        int c;
        while ((c = input.read()) >= 0) {
            if (previous == '*' && c == '/') return;
            previous = c;
        }
        throw new IOException("Tệp SQL kết thúc khi chú thích chưa đóng");
    }

    private void copyBlockComment(StringBuilder statement) throws IOException {
        int previous = 0;
        int c;
        while ((c = input.read()) >= 0) {
            statement.append((char) c);
            if (previous == '*' && c == '/') return;
            previous = c;
        }
        throw new IOException("Tệp SQL kết thúc khi chú thích chưa đóng");
    }

    private static boolean endsWith(StringBuilder text, String suffix) {
        int offset = text.length() - suffix.length();
        if (offset < 0) return false;
        for (int i = 0; i < suffix.length(); i++) {
            if (text.charAt(offset + i) != suffix.charAt(i)) return false;
        }
        return true;
    }

    @Override
    public void close() throws IOException {
        input.close();
    }
}
