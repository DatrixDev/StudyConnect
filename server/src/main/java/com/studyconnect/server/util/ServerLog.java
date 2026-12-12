package com.studyconnect.server.util;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Nhật ký Server: giữ số dòng giới hạn trong bộ nhớ, ghi file có rotation theo dung lượng.
 */
public final class ServerLog {
    public enum Category { SERVER, CONNECTION, AUTH, ADMIN, ERROR, AI }

    public record Entry(long time, Category category, boolean error, String message) {
        public String format() {
            return FORMAT.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
                    + " [" + category + (error && category != Category.ERROR ? "/ERROR" : "") + "] " + message;
        }
    }

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String FILE_NAME = "server.log";
    private static final ServerLog INSTANCE = new ServerLog();

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private final List<Consumer<Entry>> listeners = new CopyOnWriteArrayList<>();
    private final PrintStream originalError = System.err;
    private int maxEntries = 5000;
    private Path directory = Paths.get("server-data", "logs");
    private long maxFileBytes = 1024L * 1024;
    private int fileCount = 5;
    private boolean fileEnabled;
    private BufferedWriter writer;
    private long currentFileBytes;
    private boolean consoleCaptured;

    private ServerLog() {
    }

    public static ServerLog getInstance() {
        return INSTANCE;
    }

    public synchronized void configure(ServerConfig config) {
        maxEntries = config.getLogMemoryEntries();
        maxFileBytes = config.getLogFileMaxKb() * 1024L;
        fileCount = config.getLogFileCount();
        Path newDirectory = Paths.get(config.getLogDirectory()).toAbsolutePath().normalize();
        if (!newDirectory.equals(directory)) closeWriter();
        directory = newDirectory;
        fileEnabled = true;
        while (entries.size() > maxEntries) entries.removeFirst();
    }

    public void log(String message) {
        log(detectCategory(message, false), message, false);
    }

    public void log(Category category, String message) {
        log(category, message, category == Category.ERROR);
    }

    public void error(Category category, String message) {
        log(category, message, true);
    }

    private void log(Category category, String message, boolean error) {
        String text = message == null ? "" : message.replace('\r', ' ').replace('\n', ' ').trim();
        if (text.isEmpty()) return;
        Entry entry = new Entry(System.currentTimeMillis(), category == null ? Category.SERVER : category, error, text);
        synchronized (this) {
            entries.addLast(entry);
            while (entries.size() > maxEntries) entries.removeFirst();
            writeToFile(entry);
        }
        for (Consumer<Entry> listener : listeners) {
            try {
                listener.accept(entry);
            } catch (RuntimeException exception) {
                originalError.println("Listener nhật ký bị lỗi: " + exception.getMessage());
            }
        }
    }

    public static Category detectCategory(String message, boolean fromErrorStream) {
        String text = message == null ? "" : message;
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.contains("[NEXORA]") || upper.contains("NEXORA") || upper.contains("AI_RAG_QUERY")
                || upper.contains("AI HTTP") || upper.contains("RAG ")) return Category.AI;
        if (upper.startsWith("[ADMIN]")) return Category.ADMIN;
        if (upper.contains("[AUTH]") || upper.contains("LOGIN") || upper.contains("REGISTER")
                || upper.contains("LOGOUT") || upper.contains("RESUME_SESSION")) return Category.AUTH;
        if (fromErrorStream || upper.startsWith("LỖI") || upper.contains("EXCEPTION")) return Category.ERROR;
        if (upper.contains("KẾT NỐI") || upper.contains("[PRESENCE]") || upper.contains("ACTION:")
                || upper.contains("RESPONSE ") || upper.contains("[CONNECTION]")) return Category.CONNECTION;
        return Category.SERVER;
    }

    public synchronized List<Entry> snapshot() {
        return new ArrayList<>(entries);
    }

    /** Lọc theo nhóm (null = tất cả), chỉ lỗi, từ khóa và khoảng thời gian (0 = không giới hạn). */
    public synchronized List<Entry> search(Category category, boolean errorsOnly, String query, long from, long to) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Entry> result = new ArrayList<>();
        for (Entry entry : entries) {
            if (category != null && entry.category() != category) continue;
            if (errorsOnly && !entry.error()) continue;
            if (from > 0 && entry.time() < from) continue;
            if (to > 0 && entry.time() > to) continue;
            if (!normalized.isEmpty() && !entry.message().toLowerCase(Locale.ROOT).contains(normalized)) continue;
            result.add(entry);
        }
        return result;
    }

    public synchronized void clearMemory() {
        entries.clear();
    }

    public static void export(List<Entry> values, Path file) throws IOException {
        try (BufferedWriter output = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (Entry entry : values) {
                output.write(entry.format());
                output.newLine();
            }
        }
    }

    public synchronized Path getCurrentFile() {
        return directory.resolve(FILE_NAME);
    }

    public void addListener(Consumer<Entry> listener) {
        if (listener != null) listeners.add(listener);
    }

    public void removeListener(Consumer<Entry> listener) {
        listeners.remove(listener);
    }

    /** Sao chép System.out/System.err vào nhật ký mà vẫn in ra console như cũ. */
    public synchronized void captureConsole() {
        if (consoleCaptured) return;
        consoleCaptured = true;
        System.setOut(teeStream(System.out, false));
        System.setErr(teeStream(System.err, true));
    }

    /** Đóng file nhật ký; nhật ký trong bộ nhớ vẫn hoạt động đến khi configure lại. */
    public synchronized void close() {
        fileEnabled = false;
        closeWriter();
    }

    /**
     * Mã hóa nội bộ bằng UTF-8 để nhật ký giữ đúng tiếng Việt kể cả khi console dùng bảng mã khác;
     * phần in ra console vẫn đi qua PrintStream gốc (theo bảng mã của console).
     */
    PrintStream teeStream(PrintStream original, boolean error) {
        OutputStream capture = new OutputStream() {
            private final ByteArrayOutputStream line = new ByteArrayOutputStream();
            private int forwarded;

            @Override
            public synchronized void write(int value) {
                if (value == '\n') {
                    forwardPending();
                    original.println();
                    String text = line.toString(StandardCharsets.UTF_8);
                    if (text.endsWith("\r")) text = text.substring(0, text.length() - 1);
                    line.reset();
                    forwarded = 0;
                    log(detectCategory(text, error), text, error);
                } else {
                    line.write(value);
                    if (line.size() >= 8192) {
                        // Dòng quá dài: ghi phần đã có thành một mục để giới hạn bộ nhớ.
                        write('\n');
                    }
                }
            }

            @Override
            public synchronized void flush() {
                forwardPending();
                original.flush();
            }

            private void forwardPending() {
                byte[] bytes = line.toByteArray();
                if (bytes.length > forwarded) {
                    String pending = new String(bytes, forwarded, bytes.length - forwarded, StandardCharsets.UTF_8);
                    original.print(pending.endsWith("\r") ? pending.substring(0, pending.length() - 1) : pending);
                    forwarded = bytes.length;
                }
            }
        };
        return new PrintStream(capture, true, StandardCharsets.UTF_8);
    }

    private void writeToFile(Entry entry) {
        if (!fileEnabled) return;
        try {
            if (writer == null) openWriter();
            String line = entry.format() + System.lineSeparator();
            writer.write(line);
            writer.flush();
            currentFileBytes += line.getBytes(StandardCharsets.UTF_8).length;
            if (currentFileBytes >= maxFileBytes) rotate();
        } catch (IOException exception) {
            fileEnabled = false;
            closeWriter();
            originalError.println("Không thể ghi file nhật ký, tạm tắt ghi file: " + exception.getMessage());
        }
    }

    private void openWriter() throws IOException {
        Files.createDirectories(directory);
        Path file = directory.resolve(FILE_NAME);
        currentFileBytes = Files.exists(file) ? Files.size(file) : 0;
        writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void rotate() throws IOException {
        closeWriter();
        Files.deleteIfExists(directory.resolve(FILE_NAME + "." + fileCount));
        for (int index = fileCount - 1; index >= 1; index--) {
            Path source = directory.resolve(FILE_NAME + "." + index);
            if (Files.exists(source)) {
                Files.move(source, directory.resolve(FILE_NAME + "." + (index + 1)),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Path current = directory.resolve(FILE_NAME);
        if (Files.exists(current)) {
            Files.move(current, directory.resolve(FILE_NAME + ".1"), StandardCopyOption.REPLACE_EXISTING);
        }
        openWriter();
    }

    private void closeWriter() {
        if (writer == null) return;
        try {
            writer.close();
        } catch (IOException ignored) {
        }
        writer = null;
        currentFileBytes = 0;
    }
}
