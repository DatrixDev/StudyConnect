package com.studyconnect.server.backup;

import java.io.IOException;
import java.io.Writer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Xuất database MySQL ra tệp .sql bằng JDBC (không cần mysqldump hay quyền Docker trên VPS).
 *
 * <p>Toàn bộ dữ liệu được đọc trong <b>một giao dịch REPEATABLE READ với consistent snapshot</b> nên các bảng nhất
 * quán với nhau dù Server vẫn đang phục vụ. Tệp kết quả khôi phục được bằng {@link MySqlRestorer} hoặc trình khách
 * {@code mysql} thông thường. Cột sinh tự động (GENERATED) không được ghi vì MySQL tự tính lại. Mốc thời gian được
 * xuất và nạp ở múi giờ +00:00 để không lệch theo cấu hình máy chủ.</p>
 */
public class MySqlDumper {
    /** Kích thước tối đa một câu INSERT (byte xấp xỉ); nhỏ hơn nhiều so với max_allowed_packet mặc định 64 MB. */
    static final int MAX_STATEMENT_CHARS = 512 * 1024;
    private static final Pattern DEFINER = Pattern.compile("DEFINER\\s*=\\s*(`[^`]*`|'[^']*'|\\S+)@(`[^`]*`|'[^']*'|\\S+)\\s*");
    private static final Set<String> NUMERIC = Set.of("tinyint", "smallint", "mediumint", "int", "integer", "bigint",
            "decimal", "numeric", "float", "double", "real", "year");
    private static final Set<String> BINARY = Set.of("binary", "varbinary", "tinyblob", "blob", "mediumblob",
            "longblob");
    private static final Set<String> TEXTUAL = Set.of("char", "varchar", "tinytext", "text", "mediumtext", "longtext",
            "enum", "set", "json", "date", "time", "datetime", "timestamp");

    public record TableStat(String name, long rows) {
    }

    public record Result(String database, Integer schemaVersion, List<TableStat> tables, int triggers, int views,
                         int routines, Map<String, List<String>> fileReferences) {
        public long totalRows() {
            return tables.stream().mapToLong(TableStat::rows).sum();
        }
    }

    /** Một nhóm tham chiếu tệp: database ghi tên tệp ở đâu để kiểm tra kho tệp có đủ không. */
    public record FileReferenceQuery(String component, String sql, String stripPrefix) {
    }

    private record Column(String name, String type) {
    }

    private final List<FileReferenceQuery> referenceQueries;

    public MySqlDumper() {
        this(List.of());
    }

    public MySqlDumper(List<FileReferenceQuery> referenceQueries) {
        this.referenceQueries = List.copyOf(referenceQueries);
    }

    /**
     * Ghi toàn bộ database hiện tại của kết nối vào {@code out}. Kết nối được đặt về trạng thái ban đầu khi xong.
     */
    public Result dump(Connection connection, Writer out) throws SQLException, IOException {
        boolean autoCommit = connection.getAutoCommit();
        int isolation = connection.getTransactionIsolation();
        try {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET SESSION time_zone = '+00:00'");
                statement.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY");
            }
            Result result = dumpInSnapshot(connection, out);
            connection.commit();
            return result;
        } catch (SQLException | IOException | RuntimeException exception) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // Kết nối có thể đã đứt; lỗi gốc quan trọng hơn.
            }
            throw exception;
        } finally {
            try {
                connection.setAutoCommit(autoCommit);
                connection.setTransactionIsolation(isolation);
            } catch (SQLException ignored) {
                // Kết nối được đóng ngay sau đó.
            }
        }
    }

    /** Dung lượng dữ liệu + chỉ mục của database (byte), để ước tính chỗ trống cần cho bản sao lưu. */
    public long estimateBytes(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COALESCE(SUM(DATA_LENGTH + INDEX_LENGTH), 0) FROM information_schema.TABLES
                 WHERE TABLE_SCHEMA = DATABASE()""");
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0;
        }
    }

    private Result dumpInSnapshot(Connection connection, Writer out) throws SQLException, IOException {
        String database = scalar(connection, "SELECT DATABASE()");
        if (database == null || database.isBlank()) throw new SQLException("Kết nối chưa chọn database");
        Integer schemaVersion = schemaVersion(connection);
        List<String> baseTables = new ArrayList<>();
        List<String> views = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT TABLE_NAME, TABLE_TYPE FROM information_schema.TABLES
                 WHERE TABLE_SCHEMA = DATABASE() ORDER BY TABLE_NAME""");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                if ("VIEW".equalsIgnoreCase(result.getString(2))) views.add(result.getString(1));
                else baseTables.add(result.getString(1));
            }
        }
        int routines = intScalar(connection, """
                SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()""")
                + intScalar(connection, "SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE()");
        if (routines > 0) {
            throw new SQLException("Database có " + routines + " procedure/function/event: bộ sao lưu này chưa hỗ trợ,"
                    + " hãy dùng mysqldump --routines --events");
        }

        out.write("-- StudyConnect: bản sao lưu database `" + database + "` (định dạng 1)\n");
        out.write("-- Snapshot nhất quán lúc " + Instant.now() + " (UTC). Phiên bản schema: "
                + (schemaVersion == null ? "không rõ" : schemaVersion) + "\n");
        out.write("-- Khôi phục thủ công: mysql --default-character-set=utf8mb4 <database> < studyconnect.sql\n\n");
        out.write("SET NAMES utf8mb4;\n");
        out.write("SET time_zone = '+00:00';\n");
        out.write("SET FOREIGN_KEY_CHECKS = 0;\n");
        out.write("SET UNIQUE_CHECKS = 0;\n");
        out.write("SET SQL_MODE = 'NO_AUTO_VALUE_ON_ZERO';\n\n");

        Map<String, List<String>> references = fileReferences(connection);
        List<TableStat> stats = new ArrayList<>();
        for (String table : baseTables) {
            stats.add(new TableStat(table, dumpTable(connection, table, out)));
        }
        int triggers = dumpTriggers(connection, out);
        for (String view : views) dumpView(connection, view, out);

        out.write("SET FOREIGN_KEY_CHECKS = 1;\n");
        out.write("SET UNIQUE_CHECKS = 1;\n");
        out.write("-- Kết thúc bản sao lưu\n");
        out.flush();
        return new Result(database, schemaVersion, List.copyOf(stats), triggers, views.size(), routines, references);
    }

    private long dumpTable(Connection connection, String table, Writer out) throws SQLException, IOException {
        String ddl;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SHOW CREATE TABLE " + quoteIdentifier(table))) {
            if (!result.next()) throw new SQLException("Không đọc được cấu trúc bảng " + table);
            ddl = result.getString(2);
        }
        List<Column> columns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COLUMN_NAME, DATA_TYPE FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION = ''
                 ORDER BY ORDINAL_POSITION""")) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    columns.add(new Column(result.getString(1), result.getString(2).toLowerCase(Locale.ROOT)));
                }
            }
        }
        out.write("--\n-- Bảng " + quoteIdentifier(table) + "\n--\n");
        out.write("DROP TABLE IF EXISTS " + quoteIdentifier(table) + ";\n");
        out.write(ddl);
        out.write(";\n\n");
        if (columns.isEmpty()) return 0;

        StringBuilder select = new StringBuilder("SELECT ");
        StringBuilder header = new StringBuilder("INSERT INTO ").append(quoteIdentifier(table)).append(" (");
        for (int i = 0; i < columns.size(); i++) {
            Column column = columns.get(i);
            if (i > 0) {
                select.append(", ");
                header.append(", ");
            }
            select.append(selectExpression(table, column));
            header.append(quoteIdentifier(column.name()));
        }
        select.append(" FROM ").append(quoteIdentifier(table));
        header.append(") VALUES\n");

        long rows = 0;
        StringBuilder batch = new StringBuilder();
        try (Statement statement = connection.createStatement(ResultSet.TYPE_FORWARD_ONLY,
                ResultSet.CONCUR_READ_ONLY)) {
            statement.setFetchSize(Integer.MIN_VALUE); // Connector/J: đọc từng dòng, không nạp cả bảng vào RAM.
            try (ResultSet result = statement.executeQuery(select.toString())) {
                while (result.next()) {
                    StringBuilder row = new StringBuilder("(");
                    for (int i = 0; i < columns.size(); i++) {
                        if (i > 0) row.append(',');
                        appendValue(row, columns.get(i), result.getString(i + 1));
                    }
                    row.append(')');
                    if (batch.length() > 0 && batch.length() + row.length() > MAX_STATEMENT_CHARS) {
                        out.write(header.toString());
                        out.write(batch.toString());
                        out.write(";\n");
                        batch.setLength(0);
                    }
                    if (batch.length() > 0) batch.append(",\n");
                    batch.append(row);
                    rows++;
                }
            }
        }
        if (batch.length() > 0) {
            out.write(header.toString());
            out.write(batch.toString());
            out.write(";\n");
        }
        out.write("\n");
        return rows;
    }

    private static String selectExpression(String table, Column column) throws SQLException {
        String name = quoteIdentifier(column.name());
        if (NUMERIC.contains(column.type())) return name;
        if ("bit".equals(column.type())) return "CAST(" + name + " AS UNSIGNED)";
        if (BINARY.contains(column.type())) return "HEX(" + name + ")";
        if (TEXTUAL.contains(column.type())) return "CAST(" + name + " AS CHAR)";
        throw new SQLException("Kiểu dữ liệu chưa hỗ trợ sao lưu: " + table + "." + column.name() + " (" + column.type()
                + ")");
    }

    static void appendValue(StringBuilder row, Column column, String value) {
        if (value == null) {
            row.append("NULL");
        } else if (NUMERIC.contains(column.type()) || "bit".equals(column.type())) {
            if (value.matches("[-+0-9.eE]+")) row.append(value);
            else appendString(row, value);
        } else if (BINARY.contains(column.type())) {
            row.append("X'").append(value).append('\'');
        } else {
            appendString(row, value);
        }
    }

    static void appendString(StringBuilder target, String value) {
        target.append('\'');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '\\' -> target.append("\\\\");
                case '\'' -> target.append("\\'");
                case '\0' -> target.append("\\0");
                case '\n' -> target.append("\\n");
                case '\r' -> target.append("\\r");
                case 26 -> target.append("\\Z");
                default -> target.append(ch);
            }
        }
        target.append('\'');
    }

    private static int dumpTriggers(Connection connection, Writer out) throws SQLException, IOException {
        List<String> names = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT TRIGGER_NAME FROM information_schema.TRIGGERS
                 WHERE TRIGGER_SCHEMA = DATABASE() ORDER BY EVENT_OBJECT_TABLE, ACTION_ORDER""");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) names.add(result.getString(1));
        }
        for (String name : names) {
            String sql;
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SHOW CREATE TRIGGER " + quoteIdentifier(name))) {
                if (!result.next()) throw new SQLException("Không đọc được trigger " + name);
                sql = result.getString("SQL Original Statement");
            }
            out.write("--\n-- Trigger " + quoteIdentifier(name) + "\n--\n");
            out.write("DELIMITER ;;\n");
            out.write(stripDefiner(sql));
            out.write(";;\nDELIMITER ;\n\n");
        }
        return names.size();
    }

    private static void dumpView(Connection connection, String view, Writer out) throws SQLException, IOException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SHOW CREATE VIEW " + quoteIdentifier(view))) {
            if (!result.next()) throw new SQLException("Không đọc được view " + view);
            out.write("--\n-- View " + quoteIdentifier(view) + "\n--\n");
            out.write("DROP VIEW IF EXISTS " + quoteIdentifier(view) + ";\n");
            out.write(stripDefiner(result.getString(2)));
            out.write(";\n\n");
        }
    }

    /** Bỏ DEFINER để đối tượng được tạo bởi tài khoản đang khôi phục (không cần quyền SUPER/SET_USER_ID). */
    static String stripDefiner(String sql) {
        return DEFINER.matcher(sql).replaceFirst("");
    }

    private Map<String, List<String>> fileReferences(Connection connection) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (FileReferenceQuery query : referenceQueries) {
            List<String> names = result.computeIfAbsent(query.component(), key -> new ArrayList<>());
            try (PreparedStatement statement = connection.prepareStatement(query.sql());
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String value = rows.getString(1);
                    if (value == null || value.isBlank()) continue;
                    if (query.stripPrefix() != null) {
                        if (!value.startsWith(query.stripPrefix())) continue;
                        value = value.substring(query.stripPrefix().length());
                    }
                    int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
                    names.add(slash >= 0 ? value.substring(slash + 1) : value);
                }
            } catch (SQLException exception) {
                // Bảng chưa có ở schema cũ: không kiểm tra được nhóm này, không làm hỏng bản sao lưu.
                result.remove(query.component());
            }
        }
        return result;
    }

    private static Integer schemaVersion(Connection connection) {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT MAX(version) FROM schema_migrations")) {
            if (!result.next()) return null;
            int version = result.getInt(1);
            return result.wasNull() ? null : version;
        } catch (SQLException exception) {
            return null; // database cũ chưa có sổ migration (trước V10)
        }
    }

    private static String scalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }

    private static int intScalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : 0;
        }
    }

    public static String quoteIdentifier(String name) {
        return "`" + name.replace("`", "``") + "`";
    }
}
