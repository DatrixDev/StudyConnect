package com.studyconnect.server.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CsvWriterTest {
    @TempDir
    Path folder;

    @Test
    void quotesSpecialCellsAndBlocksSpreadsheetFormulas() {
        assertEquals("", CsvWriter.cell(null));
        assertEquals("42", CsvWriter.cell(42L));
        assertEquals("-5", CsvWriter.cell(-5), "Số âm giữ nguyên");
        assertEquals("Giải tích 1", CsvWriter.cell("Giải tích 1"));
        assertEquals("\"Toán, Lý\"", CsvWriter.cell("Toán, Lý"));
        assertEquals("\"Sách \"\"hay\"\"\"", CsvWriter.cell("Sách \"hay\""));
        assertEquals("\"dòng 1\ndòng 2\"", CsvWriter.cell("dòng 1\ndòng 2"));
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", CsvWriter.cell("=HYPERLINK(\"x\")"),
                "Công thức bị vô hiệu bằng dấu ' rồi mới đặt trong ngoặc kép");
        assertEquals("'=1+1", CsvWriter.cell("=1+1"));
        assertEquals("'+1", CsvWriter.cell("+1"));
        assertEquals("'-2", CsvWriter.cell("-2"), "Chuỗi bắt đầu bằng dấu trừ có thể là công thức");
        assertEquals("'@SUM(A1)", CsvWriter.cell("@SUM(A1)"));
        assertEquals("\" có khoảng trắng \"", CsvWriter.cell(" có khoảng trắng "));
    }

    @Test
    void writesUtf8WithBomAndCrlfAtomically() throws Exception {
        Path target = folder.resolve("xuat/thong-ke.csv");
        CsvWriter.write(target, List.of("Mốc", "Lượt tải"), List.of(new Object[]{"12/2026", 3},
                new Object[]{"Tài liệu, mới", null}));
        byte[] bytes = Files.readAllBytes(target);
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        assertEquals("\uFEFFMốc,Lượt tải\r\n12/2026,3\r\n\"Tài liệu, mới\",\r\n",
                new String(bytes, StandardCharsets.UTF_8));
        try (var files = Files.list(target.getParent())) {
            assertEquals(1, files.count(), "Không để lại tệp tạm");
        }
        assertEquals("A\r\n1\r\n", CsvWriter.toCsv(List.of("A"), List.<Object[]>of(new Object[]{1})));
    }
}
