package com.studyconnect.server.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Công cụ dòng lệnh cho bản sao lưu, dùng khi GUI Server không chạy hoặc trên máy khác (spec §28: kiểm thử khôi phục
 * trên môi trường riêng). Không bao giờ ghi vào database đang chạy.
 *
 * <pre>
 * java -cp studyconnect-server.jar com.studyconnect.server.backup.BackupTool verify &lt;bản.zip&gt;
 * java -cp ... BackupTool restore-test &lt;bản.zip&gt; &lt;jdbc-url-database-riêng&gt; &lt;user&gt;
 *      (mật khẩu đọc từ biến môi trường STUDYCONNECT_RESTORE_DB_PASSWORD)
 * java -cp ... BackupTool extract &lt;bản.zip&gt; &lt;thư-mục-trống&gt;
 * </pre>
 */
public final class BackupTool {
    public static final String PASSWORD_ENV = "STUDYCONNECT_RESTORE_DB_PASSWORD";

    private BackupTool() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err, System.getenv(PASSWORD_ENV)));
    }

    static int run(String[] args, PrintStream out, PrintStream err, String password) {
        if (args.length < 2) {
            usage(err);
            return 2;
        }
        Path archive = Path.of(args[1]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(archive)) {
            err.println("Không tìm thấy tệp " + archive);
            return 2;
        }
        BackupSettings settings = BackupSettings.offline(archive.getParent());
        try {
            switch (args[0]) {
                case "verify" -> {
                    BackupService.CheckResult result = service(settings).verifyChecksums(archive.getFileName().toString());
                    out.println(result.detail());
                    return result.ok() ? 0 : 1;
                }
                case "restore-test" -> {
                    if (args.length < 4) {
                        usage(err);
                        return 2;
                    }
                    BackupService service = service(settings.withVerifyDatabase(args[2], args[3],
                            password == null ? "" : password));
                    BackupService.CheckResult result = service.testRestore(archive.getFileName().toString());
                    out.println(result.detail());
                    return result.ok() ? 0 : 1;
                }
                case "extract" -> {
                    if (args.length < 3) {
                        usage(err);
                        return 2;
                    }
                    BackupService.CheckResult result = service(settings).verifyChecksums(archive.getFileName().toString());
                    if (!result.ok()) {
                        err.println("Không giải nén bản sao lưu hỏng: " + result.detail());
                        return 1;
                    }
                    int files = extract(archive, Path.of(args[2]));
                    out.println("Đã giải nén " + files + " mục vào " + Path.of(args[2]).toAbsolutePath()
                            + ". Database: database/studyconnect.sql (nạp bằng trình khách mysql vào database đích).");
                    return 0;
                }
                default -> {
                    usage(err);
                    return 2;
                }
            }
        } catch (BackupException | IOException exception) {
            err.println(exception.getMessage());
            return 1;
        }
    }

    private static BackupService service(BackupSettings settings) {
        return new BackupService(settings, null, List.of(), null, null, null, MaintenanceMode.inMemory(),
                Clock.systemDefaultZone());
    }

    /** Giải nén vào thư mục trống; mỗi tên mục đều qua kiểm tra chống zip-slip. */
    static int extract(Path archive, Path target) throws IOException {
        Files.createDirectories(target);
        try (var existing = Files.list(target)) {
            if (existing.findAny().isPresent()) throw new IOException("Thư mục đích phải trống: " + target);
        }
        int count = 0;
        try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                Path destination = BackupService.safeResolve(target, entry.getName());
                Files.createDirectories(destination.getParent());
                try (InputStream input = zip.getInputStream(entry)) {
                    Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
                }
                count++;
            }
        }
        return count;
    }

    private static void usage(PrintStream err) {
        err.println("""
                Cách dùng:
                  BackupTool verify <bản.zip>
                  BackupTool restore-test <bản.zip> <jdbc-url database riêng> <user>
                      mật khẩu lấy từ biến môi trường STUDYCONNECT_RESTORE_DB_PASSWORD;
                      tên database phải khác database gốc và chứa restore/verify/test/scratch
                  BackupTool extract <bản.zip> <thư mục trống>""");
    }
}
