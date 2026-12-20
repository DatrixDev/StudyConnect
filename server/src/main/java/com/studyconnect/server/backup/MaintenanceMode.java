package com.studyconnect.server.backup;

import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Chế độ bảo trì (spec §28): khi bật, Server từ chối mọi yêu cầu của người dùng (TCP và File Server) với thông báo
 * rõ ràng; GUI Server vẫn dùng được. Trạng thái được ghi ra tệp nên vẫn còn sau khi khởi động lại, ví dụ khi việc
 * khôi phục bị ngắt giữa chừng, Server không mở lại cho người dùng với dữ liệu dở dang.
 */
public final class MaintenanceMode {
    public record State(boolean enabled, String reason, String since, String by) {
        public static State off() {
            return new State(false, null, null, null);
        }

        public String userMessage() {
            return "Hệ thống đang bảo trì" + (reason == null || reason.isBlank() ? "" : ": " + reason)
                    + ". Vui lòng thử lại sau.";
        }
    }

    private static final MaintenanceMode DEFAULT = new MaintenanceMode(Paths.get("server-data", "maintenance.json"));

    private final Path file;
    private final List<Consumer<State>> listeners = new CopyOnWriteArrayList<>();
    private volatile State state;

    public MaintenanceMode(Path file) {
        this.file = file;
        this.state = load(file);
    }

    public static MaintenanceMode getDefault() {
        return DEFAULT;
    }

    /** Chỉ dùng trong test: không đọc/ghi tệp. */
    public static MaintenanceMode inMemory() {
        return new MaintenanceMode(null);
    }

    public State state() {
        return state;
    }

    public boolean enabled() {
        return state.enabled();
    }

    public synchronized void enable(String reason, String by) throws IOException {
        State next = new State(true, reason, Instant.now().toString(), by);
        persist(next);
        state = next;
        listeners.forEach(listener -> listener.accept(next));
    }

    public synchronized void disable() throws IOException {
        if (file != null) Files.deleteIfExists(file);
        state = State.off();
        State off = state;
        listeners.forEach(listener -> listener.accept(off));
    }

    public void addListener(Consumer<State> listener) {
        listeners.add(listener);
    }

    public void removeListener(Consumer<State> listener) {
        listeners.remove(listener);
    }

    private void persist(State next) throws IOException {
        if (file == null) return;
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, JsonUtils.toJson(next), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static State load(Path file) {
        if (file == null || !Files.isRegularFile(file)) return State.off();
        try {
            State loaded = JsonUtils.fromJson(Files.readString(file, StandardCharsets.UTF_8), State.class);
            if (loaded == null) return State.off();
            return new State(true, loaded.reason(), loaded.since(), loaded.by());
        } catch (IOException | RuntimeException exception) {
            // Tệp hỏng: an toàn nhất là coi như đang bảo trì để quản trị viên kiểm tra.
            return new State(true, "không đọc được tệp trạng thái bảo trì", null, null);
        }
    }
}
