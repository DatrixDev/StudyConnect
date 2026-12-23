package com.studyconnect.server.demo;

import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.util.ServerConfig;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import static com.studyconnect.server.demo.DemoSql.*;

public final class DemoCli {
    private DemoCli() { }
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("StudyConnect demo: seed | simulate | stop | stats | accounts | log | cleanup [--confirm --server-stopped] | recover-files | recover-activity");
            return;
        }
        List<String> arguments = List.of(args);
        Path file = Path.of(option(arguments, "--config", "deploy/demo.properties"));
        Path home = Path.of(option(arguments, "--home", "server-data/demo"));
        DemoConfig config = new DemoConfig(ServerConfig.current(), file, home);
        Files.createDirectories(config.home);
        try (Connection db = DatabaseConnection.getConnection()) {
            switch (args[0]) {
                case "seed" -> new DemoSeeder(db, config).seed();
                case "simulate" -> new DemoSimulator(db, config).run();
                case "stop" -> {
                    if (DemoSeeder.installed(db)) update(db, "UPDATE demo_state SET running=FALSE WHERE id=1");
                    System.out.println("Đã yêu cầu dừng; đợi hoạt động hiện tại hoàn tất.");
                }
                case "stats" -> stats(db, config);
                case "cleanup" -> {
                    if (arguments.contains("--confirm") && !arguments.contains("--server-stopped"))
                        throw new IllegalArgumentException("Dừng Server và Client trước, rồi thêm --server-stopped.");
                    if (arguments.contains("--confirm") && Files.exists(config.home.resolve("pending-activity.json")))
                        throw new IllegalStateException("Cần recover-activity trước khi cleanup.");
                    new DemoCleanup(db, config).cleanup(arguments.contains("--confirm"));
                }
                case "recover-files" -> { lock(db); new DemoCleanup(db, config).recover(); }
                case "recover-activity" -> { lock(db); new DemoSimulator(db, config).recoverActivity(); }
                case "accounts" -> {
                    if (Files.exists(config.home.resolve("accounts.tsv")))
                        for (String line : Files.readAllLines(config.home.resolve("accounts.tsv"))) {
                            String[] fields = line.split("\t");
                            System.out.println(fields[0] + " — " + (fields.length > 2 ? fields[2] : "Demo"));
                        }
                    System.out.println("Mật khẩu chỉ lưu tại " + config.home.resolve("accounts.tsv") + "; không in lên log.");
                }
                case "log" -> {
                    Path log = config.home.resolve("activity.log");
                    if (Files.exists(log)) Files.readAllLines(log).stream().skip(Math.max(0, Files.readAllLines(log).size() - 50)).forEach(System.out::println);
                }
                default -> throw new IllegalArgumentException("Lệnh demo không hợp lệ");
            }
        }
    }
    private static String option(List<String> args, String option, String fallback) {
        int i = args.indexOf(option);
        if (i < 0) return fallback;
        if (i + 1 >= args.size()) throw new IllegalArgumentException("Thiếu giá trị " + option);
        return args.get(i + 1);
    }
    static void stats(Connection db, DemoConfig config) throws Exception {
        if (!DemoSeeder.installed(db)) { System.out.println("Chưa tạo dữ liệu demo; Simulator tắt."); return; }
        for (var row : rows(db, "SELECT table_name,COUNT(*) AS total FROM demo_records GROUP BY table_name ORDER BY table_name"))
            System.out.println(row.get("table_name") + ": " + row.get("total"));
        System.out.println("File demo: " + scalar(db, "SELECT COUNT(*) FROM demo_files"));
        System.out.println("Ảnh/avatar: " + scalar(db, "SELECT COUNT(*) FROM demo_files WHERE path LIKE '%.png' OR path LIKE '%.jpg'"));
        System.out.println("Dung lượng file + cache: " + new DemoSeeder(db, config).storage() + " / " + config.storageBytes() + " bytes");
        var state = rows(db, "SELECT activity_count,last_activity,running FROM demo_state WHERE id=1").get(0);
        boolean active = scalar(db, "SELECT COALESCE(IS_USED_LOCK(CONCAT(DATABASE(),':demo')),0)") != 0
                && (Boolean.TRUE.equals(state.get("running")) || "1".equals(state.get("running").toString()));
        System.out.println("Simulator: " + (active ? "đang chạy" : "đã dừng"));
        System.out.println("Hoạt động thành công: " + state.get("activity_count") + "; gần nhất: " + state.get("last_activity"));
        System.out.println("Nguồn/giấy phép/SHA-256: bảng demo_files và " + config.home.resolve("cache/*.json"));
    }
}
