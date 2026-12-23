package com.studyconnect.server.demo;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.*;
import java.util.*;

final class DemoBackup {
    private DemoBackup() { }
    static void privateFile(Path file) throws IOException {
        try { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------")); }
        catch (UnsupportedOperationException ignored) { }
    }
    static Path create(Connection c, Path home) throws Exception {
        long unsupported = DemoSql.scalar(c, "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND TRIGGER_NAME NOT IN ('trg_audit_logs_no_update','trg_audit_logs_no_delete')")
                + DemoSql.scalar(c, "SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=DATABASE()")
                + DemoSql.scalar(c, "SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA=DATABASE()")
                + DemoSql.scalar(c, "SELECT COUNT(*) FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE()");
        if (unsupported != 0) throw new IllegalStateException("Database có view/trigger/routine/event ngoài schema dự án; cần backup đầy đủ bằng công cụ quản trị trước khi dùng seeder.");
        Files.createDirectories(home.resolve("backups"));
        Path file = home.resolve("backups/" + System.currentTimeMillis() + "-" + UUID.randomUUID() + ".sql");
        Files.createFile(file);
        privateFile(file);
        c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        c.setAutoCommit(false);
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("-- StudyConnect demo safety snapshot. Restore ONLY into an empty database.\n"
                    + "SET NAMES utf8mb4;\nSET FOREIGN_KEY_CHECKS=0;\n");
            List<String> tables = new ArrayList<>();
            try (var r = c.getMetaData().getTables(c.getCatalog(), null, "%", new String[]{"TABLE"})) {
                while (r.next()) tables.add(r.getString("TABLE_NAME"));
            }
            for (String table : tables) {
                try (var s = c.createStatement(); var r = s.executeQuery("SHOW CREATE TABLE " + DemoSql.name(table))) {
                    if (!r.next()) throw new SQLException("Không đọc được schema backup");
                    out.write(r.getString(2) + ";\n");
                }
                long count = 0;
                Set<String> generated = DemoSql.rowsForMetadata(c, table);
                try (var s = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
                    s.setFetchSize(Integer.MIN_VALUE);
                    try (var r = s.executeQuery("SELECT * FROM " + DemoSql.name(table))) {
                        var meta = r.getMetaData();
                        List<Integer> columns = new ArrayList<>();
                        for (int i = 1; i <= meta.getColumnCount(); i++)
                            if (!generated.contains(meta.getColumnName(i))) columns.add(i);
                        String names = String.join(",", columns.stream().map(i -> {
                            try { return DemoSql.name(meta.getColumnName(i)); }
                            catch (SQLException e) { throw new IllegalStateException(e); }
                        }).toList());
                        while (r.next()) {
                            out.write("INSERT INTO " + DemoSql.name(table) + " (" + names + ") VALUES (");
                            boolean first = true;
                            for (int col : columns) {
                                if (!first) out.write(",");
                                first = false;
                                Object value = r.getObject(col);
                                if (value == null) out.write("NULL");
                                else if (value instanceof Number) out.write(value.toString());
                                else if (value instanceof Boolean b) out.write(b ? "1" : "0");
                                else out.write("X'" + HexFormat.of().formatHex(r.getBytes(col)) + "'");
                            }
                            out.write(");\n");
                            count++;
                        }
                    }
                }
                out.write("-- rows " + table + " " + count + "\n");
            }
            for (var trigger : DemoSql.rows(c, "SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()")) {
                try (var s = c.createStatement(); var r = s.executeQuery("SHOW CREATE TRIGGER " + DemoSql.name(trigger.get("TRIGGER_NAME").toString()))) {
                    if (!r.next()) throw new SQLException("Không đọc được trigger backup");
                    out.write("DELIMITER $$\n" + r.getString("SQL Original Statement") + "$$\nDELIMITER ;\n");
                }
            }
            out.write("SET FOREIGN_KEY_CHECKS=1;\n-- SNAPSHOT COMPLETE\n");
            c.commit();
        } catch (Exception e) { c.rollback(); throw e; }
        finally { c.setAutoCommit(true); }
        String digest = DemoAssets.sha(file);
        Files.writeString(file.resolveSibling(file.getFileName() + ".sha256"), digest + "\n");
        if (Files.size(file) < 100) throw new IOException("Backup không hoàn chỉnh");
        System.out.println("Backup: " + file);
        return file;
    }
}
