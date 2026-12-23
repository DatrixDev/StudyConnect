package com.studyconnect.server.demo;

import com.studyconnect.server.util.ServerConfig;
import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;

public final class DemoConfig {
    final Properties values = new Properties();
    final ServerConfig server;
    final Path home;

    public DemoConfig(ServerConfig server, Path file, Path home) throws IOException {
        this.server = server;
        this.home = home.toAbsolutePath().normalize();
        if (Files.exists(file)) try (var reader = Files.newBufferedReader(file)) { values.load(reader); }
        count("users", 20, 4, 20);
        count("posts", 80, 5, 500);
        count("imagePosts", 30, 0, posts());
        count("comments", 250, 0, 5000);
        count("likes", 500, 0, posts() * users());
        count("follows", 100, 0, users() * (users() - 1));
        count("documents", 25, 0, 100);
        count("groups", 5, 1, 5);
        count("messages", 200, 0, 5000);
        count("groupMessages", 100, 0, 5000);
        count("calls", 30, 0, 500);
        count("notifications", 100, 0, 5000);
        count("interval.min.seconds", 30, 1, 3600);
        count("interval.max.seconds", 180, integer("interval.min.seconds", 30), 7200);
        count("duration.minutes", 480, 1, 1440);
        count("daily.activities", 300, 1, 1000);
        count("daily.posts", 12, 0, 100);
        count("daily.documents", 3, 0, 20);
        count("total.activities", 2000, 1, 10000);
        count("total.posts", 300, posts(), 1000);
        count("total.documents", 60, documents(), 200);
        count("storage.mb", 250, 1, 250);
    }
    int integer(String name, int fallback) { return Integer.parseInt(values.getProperty(name, "" + fallback)); }
    private void count(String key, int fallback, int min, int max) {
        int n = integer(key, fallback);
        if (n < min || n > max) throw new IllegalArgumentException("Cấu hình demo không hợp lệ: " + key);
    }
    int users() { return integer("users", 20); }
    int posts() { return integer("posts", 80); }
    int documents() { return integer("documents", 25); }
    int groups() { return integer("groups", 5); }
    long storageBytes() { return integer("storage.mb", 250) * 1024L * 1024; }
    boolean onlineAssets() { return Boolean.parseBoolean(values.getProperty("assets.online", "true")); }
    String host() { return values.getProperty("server.host", "localhost"); }
}
