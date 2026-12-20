package com.studyconnect.server.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupToolTest {
    @TempDir
    Path temp;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        out.reset();
        err.reset();
        return BackupTool.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), "khong-dung");
    }

    private Path createBackup() throws Exception {
        Path posts = Files.createDirectories(temp.resolve("posts"));
        Files.writeString(posts.resolve("a.pdf"), "pdf");
        BackupService service = new BackupService(BackupSettings.forTests(temp.resolve("backups")), () -> null,
                List.of(new BackupService.StorageRoot("posts", posts)), null, null,
                new BackupServiceTest.FakeDumper(), MaintenanceMode.inMemory(), Clock.systemDefaultZone());
        return temp.resolve("backups").resolve(service.create(BackupService.Kind.MANUAL, "admin").name());
    }

    @Test
    void verifiesExtractsAndRefusesUnsafeTargets() throws Exception {
        Path archive = createBackup();
        assertEquals(0, run("verify", archive.toString()), err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("Checksum đúng"), out.toString(StandardCharsets.UTF_8));

        Path target = temp.resolve("giai-nen");
        assertEquals(0, run("extract", archive.toString(), target.toString()));
        assertTrue(Files.isRegularFile(target.resolve("database/studyconnect.sql")));
        assertTrue(Files.isRegularFile(target.resolve("files/posts/a.pdf")));
        assertEquals(1, run("extract", archive.toString(), target.toString()), "thư mục đích phải trống");

        assertEquals(1, run("restore-test", archive.toString(),
                "jdbc:mysql://127.0.0.1:1/studyconnect", "root"), "không bao giờ khôi phục thử vào database gốc");
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("từ chối"), err.toString(StandardCharsets.UTF_8));

        byte[] bytes = Files.readAllBytes(archive);
        bytes[bytes.length / 2] ^= 0x33;
        Files.write(archive, bytes);
        assertEquals(1, run("verify", archive.toString()));
        assertEquals(2, run("verify", temp.resolve("khong-co.zip").toString()));
        assertEquals(2, run("lam-gi-do"));
    }
}
