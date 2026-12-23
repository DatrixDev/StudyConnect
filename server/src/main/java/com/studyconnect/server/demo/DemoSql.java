package com.studyconnect.server.demo;

import com.studyconnect.common.util.JsonUtils;
import com.google.gson.*;
import java.sql.*;
import java.util.*;

final class DemoSql {
    private DemoSql() { }
    static String name(String name) {
        if (!name.matches("[a-zA-Z0-9_]+")) throw new IllegalArgumentException("Invalid SQL identifier");
        return "`" + name + "`";
    }
    static PreparedStatement statement(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
        for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
        return s;
    }
    static int update(Connection c, String sql, Object... args) throws SQLException {
        try (var s = statement(c, sql, args)) { return s.executeUpdate(); }
    }
    static long scalar(Connection c, String sql, Object... args) throws SQLException {
        try (var s = statement(c, sql, args); var r = s.executeQuery()) { return r.next() ? r.getLong(1) : 0; }
    }
    static List<Map<String, Object>> rows(Connection c, String sql, Object... args) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        try (var s = statement(c, sql, args); var r = s.executeQuery()) {
            while (r.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= r.getMetaData().getColumnCount(); i++)
                    row.put(r.getMetaData().getColumnLabel(i), r.getObject(i));
                result.add(row);
            }
        }
        return result;
    }
    static List<String> primaryKey(Connection c, String table) throws SQLException {
        var result = new TreeMap<Short, String>();
        try (var r = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, table)) {
            while (r.next()) result.put(r.getShort("KEY_SEQ"), r.getString("COLUMN_NAME"));
        }
        if (result.isEmpty()) throw new SQLException("Bảng không có primary key: " + table);
        return List.copyOf(result.values());
    }
    static Set<String> rowsForMetadata(Connection c, String table) throws SQLException {
        Set<String> result = new HashSet<>();
        for (var row : rows(c, "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()"
                + " AND TABLE_NAME=? AND GENERATION_EXPRESSION <> ''", table))
            result.add((String) row.get("COLUMN_NAME"));
        return result;
    }
    static String key(Map<String, Object> row, List<String> columns) {
        JsonObject object = new JsonObject();
        for (String column : columns) object.addProperty(column, String.valueOf(row.get(column)));
        return object.toString();
    }
    static String where(String key) {
        List<String> parts = new ArrayList<>();
        for (String k : JsonParser.parseString(key).getAsJsonObject().keySet()) parts.add(name(k) + " = ?");
        return String.join(" AND ", parts);
    }
    static Object[] params(String key) {
        return JsonParser.parseString(key).getAsJsonObject().entrySet().stream()
                .map(e -> e.getValue().getAsString()).toArray();
    }
    static void track(Connection c, String table, String key) throws SQLException {
        update(c, "INSERT IGNORE INTO demo_records(table_name,row_key) VALUES (?,?)", table, key);
    }
    static long insert(Connection c, String table, Map<String, Object> values) throws SQLException {
        String columns = String.join(",", values.keySet().stream().map(DemoSql::name).toList());
        String marks = String.join(",", Collections.nCopies(values.size(), "?"));
        long id = 0;
        try (var s = statement(c, "INSERT INTO " + name(table) + " (" + columns + ") VALUES (" + marks + ")",
                values.values().toArray())) {
            s.executeUpdate();
            try (var r = s.getGeneratedKeys()) { if (r.next()) id = r.getLong(1); }
        }
        Map<String, Object> row = new LinkedHashMap<>(values);
        List<String> pk = primaryKey(c, table);
        if (pk.size() == 1 && !row.containsKey(pk.get(0))) row.put(pk.get(0), id);
        track(c, table, key(row, pk));
        return id;
    }
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
    static void lock(Connection c) throws SQLException {
        if (scalar(c, "SELECT GET_LOCK(CONCAT(DATABASE(),':demo'),0)") != 1)
            throw new IllegalStateException("Seeder/Simulator khác đang chạy. Hãy stop trước.");
    }
}
