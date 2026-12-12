package com.studyconnect.server.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ServerLogTest {
    @Test
    void capturedConsoleKeepsVietnameseWhenConsoleCharsetCannotEncodeIt() throws Exception {
        java.io.ByteArrayOutputStream console = new java.io.ByteArrayOutputStream();
        java.io.PrintStream latinConsole = new java.io.PrintStream(console, true, "ISO-8859-1");
        java.io.PrintStream tee = ServerLog.getInstance().teeStream(latinConsole, false);
        String number = String.valueOf(System.nanoTime());
        String marker = "Kiểm tra tee " + number;

        tee.println("File Server đang chạy " + marker);

        assertTrue(ServerLog.getInstance().snapshot().stream()
                .anyMatch(entry -> entry.message().equals("File Server đang chạy " + marker)));
        // Console vẫn nhận dòng (ký tự không mã hóa được thành '?'), không bị chặn hay mất.
        assertTrue(console.toString(java.nio.charset.StandardCharsets.ISO_8859_1).contains(number));
    }

    @Test
    void detectsCategoriesFromExistingLogPrefixes() {
        assertEquals(ServerLog.Category.AI, ServerLog.detectCategory("[NEXORA][SERVER] ERROR", true));
        assertEquals(ServerLog.Category.ADMIN, ServerLog.detectCategory("[ADMIN] User #2: LOCKED", false));
        assertEquals(ServerLog.Category.AUTH, ServerLog.detectCategory("[AUTH] User 3 đã đổi mật khẩu", false));
        assertEquals(ServerLog.Category.ERROR, ServerLog.detectCategory("Không thể đọc", true));
        assertEquals(ServerLog.Category.CONNECTION,
                ServerLog.detectCategory("[/127.0.0.1:5000] Action: PING | RequestId: 1", false));
        assertEquals(ServerLog.Category.SERVER, ServerLog.detectCategory("File Server đang chạy", false));
    }

    @Test
    void rotatesFilesKeepsMemoryBoundedAndFilters(@TempDir Path directory) throws Exception {
        ServerConfig config = ServerConfig.load().copy();
        config.set("log.file.dir", directory);
        config.set("log.file.max.kb", 64);
        config.set("log.file.count", 2);
        config.set("log.memory.max.entries", 100);
        ServerLog log = ServerLog.getInstance();
        log.clearMemory();
        log.configure(config);
        try {
            String padding = "x".repeat(900);
            for (int index = 0; index < 200; index++) {
                log.log(ServerLog.Category.SERVER, "dòng " + index + " " + padding);
            }
            log.error(ServerLog.Category.ERROR, "lỗi cần tìm");

            assertEquals(100, log.snapshot().size());
            assertTrue(Files.exists(directory.resolve("server.log")));
            assertTrue(Files.exists(directory.resolve("server.log.1")));
            assertFalse(Files.exists(directory.resolve("server.log.3")));

            List<ServerLog.Entry> errors = log.search(null, true, "cần tìm", 0, 0);
            assertEquals(1, errors.size());
            assertEquals(ServerLog.Category.ERROR, errors.get(0).category());
            assertTrue(log.search(ServerLog.Category.AI, false, "", 0, 0).isEmpty());

            Path exported = directory.resolve("export.log");
            ServerLog.export(errors, exported);
            assertTrue(Files.readString(exported).contains("lỗi cần tìm"));
        } finally {
            log.close();
            log.clearMemory();
        }
    }
}
