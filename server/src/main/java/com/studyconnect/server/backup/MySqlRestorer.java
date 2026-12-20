package com.studyconnect.server.backup;

import java.io.IOException;
import java.io.Reader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;






public final class MySqlRestorer {
    private static final Pattern SESSION_SET = Pattern.compile(
            "(?is)SET\\s+(FOREIGN_KEY_CHECKS|UNIQUE_CHECKS|SQL_MODE|time_zone)\\s*=\\s*('[^';]*'|\\d+)");

    private static final Pattern INSERT = Pattern.compile("(?is)INSERT\\s++INTO\\s++``\\s*+\\(\\s*+``(?:\\s*+,\\s*+``)*+"
            + "\\s*+\\)\\s*+VALUES\\s*+\\(" + Values.ROW + "\\)(?:\\s*+,\\s*+\\(" + Values.ROW + "\\))*+\\s*+");
    private static final Pattern DROP = Pattern.compile("(?is)DROP\\s+(TABLE|VIEW)\\s+IF\\s+EXISTS\\s+``");
    private static final Pattern CREATE = Pattern.compile(
            "(?is)CREATE\\s+(TABLE\\s+``|TRIGGER\\s+|VIEW\\s+``|ALGORITHM\\s*=|SQL\\s+SECURITY\\s+).*");
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?is).*\\b(INTO\\s+OUTFILE|INTO\\s+DUMPFILE|LOAD_FILE|LOAD\\s+DATA|GRANT|DROP\\s+DATABASE|DROP\\s+USER"
                    + "|CREATE\\s+USER|SHUTDOWN)\\b.*");

    private static final class Values {
        private static final String VALUE = "\\s*+(?:NULL|[-+]?[0-9.eE+-]++|X''|'')\\s*+";
        static final String ROW = VALUE + "(?:," + VALUE + ")*+";
    }


    public interface Progress {
        void statements(long executed);
    }


    public static void prepareSession(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION FOREIGN_KEY_CHECKS = 0");
            statement.execute("SET SESSION UNIQUE_CHECKS = 0");
            statement.execute("SET SESSION SQL_MODE = 'NO_AUTO_VALUE_ON_ZERO'");
            statement.execute("SET SESSION time_zone = '+00:00'");
        }
    }


    public static int dropAll(Connection connection) throws SQLException {
        List<String> views = new ArrayList<>();
        List<String> tables = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT TABLE_NAME, TABLE_TYPE FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()""");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                if ("VIEW".equalsIgnoreCase(result.getString(2))) views.add(result.getString(1));
                else tables.add(result.getString(1));
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION FOREIGN_KEY_CHECKS = 0");
            for (String view : views) statement.execute("DROP VIEW IF EXISTS " + MySqlDumper.quoteIdentifier(view));
            for (String table : tables) {
                statement.execute("DROP TABLE IF EXISTS " + MySqlDumper.quoteIdentifier(table));
            }
        }
        return views.size() + tables.size();
    }


    public long execute(Connection connection, Reader sql, Progress progress) throws SQLException, IOException {
        prepareSession(connection);
        long executed = 0;
        try (SqlScriptReader reader = new SqlScriptReader(sql); Statement statement = connection.createStatement()) {
            String next;
            while ((next = reader.next()) != null) {
                if (isSetNames(next)) continue;
                requireAllowed(next);
                try {
                    statement.execute(next);
                } catch (SQLException exception) {
                    throw new SQLException("Lỗi ở câu lệnh thứ " + (executed + 1) + " (" + preview(next) + "): "
                            + exception.getMessage(), exception.getSQLState(), exception.getErrorCode(), exception);
                }
                executed++;
                if (progress != null && executed % 200 == 0) progress.statements(executed);
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION FOREIGN_KEY_CHECKS = 1");
            statement.execute("SET SESSION UNIQUE_CHECKS = 1");
        }
        if (progress != null) progress.statements(executed);
        return executed;
    }


    public static Map<String, Long> rowCounts(Connection connection) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT TABLE_NAME FROM information_schema.TABLES
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' ORDER BY TABLE_NAME""");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) tables.add(result.getString(1));
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement()) {
            for (String table : tables) {
                try (ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM "
                        + MySqlDumper.quoteIdentifier(table))) {
                    result.next();
                    counts.put(table, result.getLong(1));
                }
            }
        }
        return counts;
    }

    static void requireAllowed(String statement) throws SQLException {
        String text = statement.strip();


        String skeleton = skeleton(text);
        boolean allowed = SESSION_SET.matcher(text).matches() || INSERT.matcher(skeleton).matches()
                || DROP.matcher(skeleton).matches()
                || (CREATE.matcher(skeleton).matches() && !FORBIDDEN.matcher(skeleton).matches());
        if (!allowed) throw new SQLException("Bản sao lưu chứa câu lệnh không được phép: " + preview(text));
    }


    static String skeleton(String text) {
        StringBuilder result = new StringBuilder(Math.min(text.length(), 4096));
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (ch == '\'' || ch == '"' || ch == '`') {
                int j = i + 1;
                while (j < text.length()) {
                    char current = text.charAt(j);
                    if (current == '\\' && ch != '`' && j + 1 < text.length()) {
                        j += 2;
                        continue;
                    }
                    if (current == ch) {
                        if (j + 1 < text.length() && text.charAt(j + 1) == ch) {
                            j += 2;
                            continue;
                        }
                        break;
                    }
                    j++;
                }
                result.append(ch == '"' ? '\'' : ch).append(ch == '"' ? '\'' : ch);
                i = j + 1;
            } else {
                result.append(ch);
                i++;
            }
        }
        return result.toString();
    }

    private static boolean isSetNames(String statement) {
        return statement.strip().toUpperCase(Locale.ROOT).startsWith("SET NAMES ");
    }

    static String preview(String statement) {
        String flat = statement.strip().replaceAll("\\s+", " ");
        return flat.length() <= 80 ? flat : flat.substring(0, 77) + "...";
    }
}
