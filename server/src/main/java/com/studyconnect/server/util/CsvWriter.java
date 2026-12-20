package com.studyconnect.server.util;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Ghi CSV UTF-8 (có BOM để Excel đọc đúng tiếng Việt), dấu phẩy, xuống dòng CRLF.
 * Ô chữ bắt đầu bằng = + - @ (hoặc tab/CR) được thêm dấu ' phía trước để Excel không chạy như công thức.
 */
public final class CsvWriter {
    private CsvWriter() {
    }

    public static void write(Path file, List<String> header, List<Object[]> rows) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".export-", ".csv.part");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                writer.write('\uFEFF');
                writeRow(writer, header.toArray());
                for (Object[] row : rows) writeRow(writer, row);
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static String toCsv(List<String> header, List<Object[]> rows) {
        StringBuilder builder = new StringBuilder();
        appendRow(builder, header.toArray());
        for (Object[] row : rows) appendRow(builder, row);
        return builder.toString();
    }

    private static void writeRow(Writer writer, Object[] values) throws IOException {
        StringBuilder builder = new StringBuilder();
        appendRow(builder, values);
        writer.write(builder.toString());
    }

    private static void appendRow(StringBuilder builder, Object[] values) {
        for (int i = 0; i < values.length; i++) {
            if (i > 0) builder.append(',');
            builder.append(cell(values[i]));
        }
        builder.append("\r\n");
    }

    public static String cell(Object value) {
        if (value == null) return "";
        if (value instanceof Number || value instanceof Boolean) return String.valueOf(value);
        String text = String.valueOf(value);
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        boolean quote = text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0
                || text.indexOf('\r') >= 0 || text.startsWith(" ") || text.endsWith(" ");
        return quote ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }
}
