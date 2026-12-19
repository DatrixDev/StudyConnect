package com.studyconnect.server.util;

import com.studyconnect.common.ui.DesignTokens;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;


public final class ServerConfig {
    public static final String DB_PASSWORD_ENV = "STUDYCONNECT_DB_PASSWORD";

    private static final Path DEFAULT_FILE = Paths.get("server-data", "config", "server.properties");
    public static final String DEFAULT_AI_RAG_URL = "http://localhost:5678/webhook/studyconnect/ai/rag/query";
    private static volatile ServerConfig current;

    private final Properties values;

    private ServerConfig(Properties values) {
        this.values = values;
    }

    public static ServerConfig current() {
        ServerConfig config = current;
        if (config == null) {
            synchronized (ServerConfig.class) {
                if (current == null) current = load();
                config = current;
            }
        }
        return config;
    }

    public static ServerConfig load() {
        Properties properties = defaults();
        if (Files.isRegularFile(DEFAULT_FILE)) {
            try (InputStream input = Files.newInputStream(DEFAULT_FILE)) {
                properties.load(input);
            } catch (IOException exception) {
                System.err.println("Không thể đọc cấu hình Server: " + exception.getMessage());
            }
        }
        return new ServerConfig(properties);
    }

    public static ServerConfig reload() {
        ServerConfig config = load();
        current = config;
        return config;
    }

    public ServerConfig copy() {
        Properties properties = new Properties();
        properties.putAll(values);
        return new ServerConfig(properties);
    }


    public void save() throws IOException {
        validate();
        Files.createDirectories(DEFAULT_FILE.getParent());
        try (OutputStream output = Files.newOutputStream(DEFAULT_FILE)) {
            values.store(output, "StudyConnect Server - khong commit file nay neu co mat khau");
        }
        current = copy();
    }

    public void validate() {
        requirePort(getTcpPort(), "Cổng TCP");
        requirePort(getFilePort(), "Cổng File Server");
        requirePort(getAudioUdpPort(), "Cổng UDP thoại");
        requirePort(getVideoUdpPort(), "Cổng UDP video");
        if (getTcpPort() == getFilePort()) throw new IllegalArgumentException("Cổng TCP và File Server phải khác nhau");
        if (getAudioUdpPort() == getVideoUdpPort()) throw new IllegalArgumentException("Cổng UDP thoại và video phải khác nhau");
        requireRange(getMaxClients(), 1, 2000, "Số Client tối đa");
        requireRange(getMaxFileTransfers(), 1, 256, "Số phiên truyền tệp tối đa");
        requireRange(getTcpIdleTimeoutSeconds(), 0, 3600, "Timeout kết nối TCP");
        requireRange(getFileTimeoutSeconds(), 5, 600, "Timeout truyền tệp");
        requireRange(getSessionTimeoutMinutes(), 1, 43_200, "Thời hạn phiên đăng nhập");
        requireRange(getCallRingTimeoutSeconds(), 10, 300, "Timeout đổ chuông");
        requireRange(getGroupCallMaxParticipants(), 3, 8, "Số người tối đa trong cuộc gọi nhóm");
        requireRange(getMaxImageMb(), 1, 100, "Dung lượng ảnh tối đa");
        requireRange(getMaxDocumentMb(), 1, 200, "Dung lượng tài liệu tối đa");
        requireRange(getMaxLibraryMb(), 1, 200, "Dung lượng tệp thư viện tài liệu tối đa");
        requireRange(getLibraryQuotaMb(), 10, 102_400, "Quota thư viện mặc định của mỗi người");
        requireRange(getLibraryDailyUploads(), 1, 1000, "Số tài liệu tải lên tối đa mỗi người trong 24 giờ");
        requireRange(getLibraryMinFreeMb(), 0, 1_048_576, "Dung lượng trống tối thiểu của ổ thư viện");
        requireRange(getDbConnectTimeoutSeconds(), 1, 120, "Timeout kết nối database");
        requireRange(getDbQueryTimeoutSeconds(), 1, 600, "Timeout truy vấn database");
        requireRange(getLogMemoryEntries(), 100, 100_000, "Số dòng log trong bộ nhớ");
        requireRange(getLogFileMaxKb(), 64, 102_400, "Dung lượng mỗi file log");
        requireRange(getLogFileCount(), 1, 50, "Số file log giữ lại");
        if (getDbUrl().isBlank() || !getDbUrl().startsWith("jdbc:mysql://")) {
            throw new IllegalArgumentException("URL database phải bắt đầu bằng jdbc:mysql://");
        }
        if (getDbUsername().isBlank()) throw new IllegalArgumentException("Tài khoản database không được để trống");
        if (getUploadDirectory().isBlank() || getAvatarDirectory().isBlank() || getLibraryDirectory().isBlank()) {
            throw new IllegalArgumentException("Thư mục lưu trữ không được để trống");
        }
        if (getBindHost().isBlank()) throw new IllegalArgumentException("Địa chỉ bind không được để trống");
        requirePort(getAiHttpPort(), "Cổng AI HTTP nội bộ");
        if (getAiHttpBindHost().isBlank()) throw new IllegalArgumentException("Địa chỉ bind AI HTTP không được để trống");
        if (getAiUploadDirectory().isBlank()) throw new IllegalArgumentException("Thư mục tệp AI không được để trống");
        requireRange(getAiMaxPdfMb(), 1, 100, "Dung lượng PDF gửi AI tối đa");
        requireRange(getAiRagTimeoutSeconds(), 10, 600, "Timeout chờ Nexora AI");
        requireRange(getAiMaxConcurrentRequests(), 1, 32, "Số yêu cầu AI xử lý đồng thời");
        String ragUrl = text("ai.rag.url");
        if (!ragUrl.isEmpty() && !ragUrl.startsWith("http://") && !ragUrl.startsWith("https://")) {
            throw new IllegalArgumentException("URL Nexora RAG phải bắt đầu bằng http:// hoặc https://");
        }
        requireHttpUrl("ai.chat.url", "URL workflow Nexora Chat");
        requireHttpUrl("ai.ingest.url", "URL workflow nạp tài liệu");
        requireHttpUrl("ai.health.n8n.url", "URL kiểm tra n8n");
        requireHttpUrl("ai.health.ollama.url", "URL Ollama");
        requireHttpUrl("ai.health.qdrant.url", "URL Qdrant");
        requireHttpUrl("ai.health.extractor.url", "URL Document Extractor");
        requireRange(getAiIngestTimeoutSeconds(), 30, 1800, "Timeout nạp tài liệu AI");
        requireRange(getAiRetryMax(), 0, 3, "Số lần thử lại yêu cầu AI");
        requireRange(getAiCircuitFailures(), 1, 50, "Số lỗi liên tiếp trước khi ngắt Nexora AI");
        requireRange(getAiCircuitOpenSeconds(), 5, 600, "Thời gian ngắt Nexora AI");
        requireRange(getAiQueueCapacity(), 1, 500, "Sức chứa hàng đợi AI");
        requireRange(getAiMaxPendingPerUser(), 1, 10, "Số yêu cầu AI đang chờ của mỗi người");
        requireRange(getAiDailyRequestsPerUser(), 1, 100_000, "Số yêu cầu AI mỗi người mỗi ngày");
        requireRange(getAiHistoryMessages(), 0, 40, "Số tin nhắn trước gửi kèm làm ngữ cảnh");
        requireRange(getAiHistoryChars(), 0, 32_000, "Số ký tự ngữ cảnh hội thoại");
        requireRange(getAiHealthIntervalSeconds(), 10, 3600, "Chu kỳ kiểm tra dịch vụ AI");
        requireHttpUrl("ai.summary.url", "URL workflow tóm tắt tài liệu");
        requireHttpUrl("ai.quiz.url", "URL workflow tạo trắc nghiệm");
        requireHttpUrl("ai.flashcard.url", "URL workflow tạo thẻ ghi nhớ");
        requireHttpUrl("ai.recommend.url", "URL workflow gợi ý tài liệu");
        requireRange(getAiSummaryTimeoutSeconds(), 60, 7200, "Timeout tóm tắt tài liệu");
        requireRange(getAiLearningTimeoutSeconds(), 30, 3600, "Timeout tạo trắc nghiệm/thẻ ghi nhớ");
        requireRange(getAiLearningMaxConcurrent(), 1, 8, "Số yêu cầu học tập xử lý đồng thời");
        requireRange(getAiLearningQueueCapacity(), 1, 200, "Sức chứa hàng đợi học tập");
        requireHttpUrl("ai.moderation.url", "URL workflow gợi ý kiểm duyệt");
        requireHttpUrl("ai.security.url", "URL workflow phân tích bảo mật");
        requireRange(getAiInsightTimeoutSeconds(), 30, 1800, "Timeout phân tích kiểm duyệt/bảo mật");
        if (text("backup.dir").isEmpty()) throw new IllegalArgumentException("Thư mục sao lưu không được để trống");
        if (!text("backup.schedule.time").matches("([01]\\d|2[0-3]):[0-5]\\d")) {
            throw new IllegalArgumentException("Giờ sao lưu tự động phải có dạng HH:mm (ví dụ 02:00)");
        }
        requireRange(number("backup.retention.days"), 1, 3650, "Số ngày giữ bản sao lưu");
        requireRange(number("backup.retention.min.keep"), 1, 1000, "Số bản sao lưu tối thiểu luôn giữ lại");
        requireRange(number("backup.min.free.mb"), 0, 1_048_576, "Dung lượng trống tối thiểu khi sao lưu (MB)");
        requireRange(number("backup.remote.timeout.seconds"), 10, 7200, "Timeout tải snapshot Qdrant/n8n");
        requireHttpUrl("backup.n8n.api.url", "URL API n8n");
        String tlsMode = text("server.tls.mode");
        if (!tlsMode.equals("off") && !tlsMode.equals("optional") && !tlsMode.equals("required")) {
            throw new IllegalArgumentException("server.tls.mode chỉ nhận off, optional hoặc required");
        }
        requireRange(number("server.tcp.max.connections.per.ip"), 1, 10_000, "Số kết nối TCP đồng thời mỗi IP");
        requireRange(number("server.tcp.connections.per.minute.per.ip"), 1, 100_000, "Số kết nối TCP mới mỗi phút mỗi IP");
        String vision = text("ai.vision.enabled");
        if (!vision.isEmpty() && !"true".equalsIgnoreCase(vision) && !"false".equalsIgnoreCase(vision)) {
            throw new IllegalArgumentException("ai.vision.enabled chỉ nhận true hoặc false");
        }
        String theme = text("ui.theme");
        if (!theme.equals("light") && !theme.equals("dark")) {
            throw new IllegalArgumentException("ui.theme chỉ nhận light hoặc dark");
        }
    }

    public String getBindHost() { return text("server.bind.host"); }
    public int getTcpPort() { return number("server.tcp.port"); }
    public int getFilePort() { return number("server.file.port"); }
    public int getAudioUdpPort() { return number("server.audio.udp.port"); }
    public int getVideoUdpPort() { return number("server.video.udp.port"); }
    public int getMaxClients() { return number("server.tcp.max.clients"); }
    public int getMaxFileTransfers() { return number("server.file.max.transfers"); }
    public int getTcpIdleTimeoutSeconds() { return number("server.tcp.idle.timeout.seconds"); }
    public int getFileTimeoutSeconds() { return number("server.file.timeout.seconds"); }
    public int getSessionTimeoutMinutes() { return number("server.session.timeout.minutes"); }
    public int getCallRingTimeoutSeconds() { return number("server.call.ring.timeout.seconds"); }

    public int getGroupCallMaxParticipants() { return number("server.group.call.max.participants"); }
    public String getUploadDirectory() { return text("storage.upload.dir"); }
    public String getAvatarDirectory() { return text("storage.avatar.dir"); }
    public int getMaxImageMb() { return number("storage.max.image.mb"); }
    public int getMaxDocumentMb() { return number("storage.max.document.mb"); }

    public String getLibraryDirectory() { return text("storage.library.dir"); }
    public int getMaxLibraryMb() { return number("storage.max.library.mb"); }
    public int getLibraryQuotaMb() { return number("storage.library.quota.mb"); }
    public int getLibraryDailyUploads() { return number("storage.library.daily.uploads"); }
    public int getLibraryMinFreeMb() { return number("storage.library.min.free.mb"); }
    public String getDbUrl() { return text("db.url"); }
    public String getDbUsername() { return text("db.username"); }
    public int getDbConnectTimeoutSeconds() { return number("db.connect.timeout.seconds"); }
    public int getDbQueryTimeoutSeconds() { return number("db.query.timeout.seconds"); }
    public int getLogMemoryEntries() { return number("log.memory.max.entries"); }
    public String getLogDirectory() { return text("log.file.dir"); }
    public int getLogFileMaxKb() { return number("log.file.max.kb"); }
    public int getLogFileCount() { return number("log.file.count"); }


    /** Địa chỉ bind của AI HTTP nội bộ (n8n gọi vào). Production nên dùng IP Tailscale/LAN, không mở Internet. */
    public String getAiHttpBindHost() { return text("ai.http.bind.host"); }
    public int getAiHttpPort() { return number("ai.http.port"); }
    public String getAiUploadDirectory() { return text("ai.upload.dir"); }

    /** Tệp server.properties mà Server đọc khi khởi động (được sao lưu sau khi che bí mật). */
    public static Path configFile() { return DEFAULT_FILE; }
    public int getAiMaxPdfMb() { return number("ai.max.pdf.mb"); }
    public int getAiRagTimeoutSeconds() { return number("ai.rag.timeout.seconds"); }
    public int getAiMaxConcurrentRequests() { return number("ai.max.concurrent.requests"); }

    /** URL webhook Nexora RAG: biến môi trường NEXORA_RAG_URL được ưu tiên, sau đó ai.rag.url, cuối cùng mặc định. */
    public String getAiRagUrl() {
        String fromEnvironment = System.getenv("NEXORA_RAG_URL");
        if (fromEnvironment != null && !fromEnvironment.isBlank()) return fromEnvironment.trim();
        String configured = text("ai.rag.url");
        return configured.isEmpty() ? DEFAULT_AI_RAG_URL : configured;
    }

    /** Biến môi trường (nếu có) rồi đến server.properties; chuỗi rỗng = chưa cấu hình. */
    public String aiSetting(String key, String environmentName) {
        String fromEnvironment = environmentName == null ? null : System.getenv(environmentName);
        if (fromEnvironment != null && !fromEnvironment.isBlank()) return fromEnvironment.trim();
        return text(key);
    }

    public int getAiIngestTimeoutSeconds() { return number("ai.ingest.timeout.seconds"); }
    public int getAiRetryMax() { return number("ai.retry.max"); }
    public int getAiCircuitFailures() { return number("ai.circuit.failures"); }
    public int getAiCircuitOpenSeconds() { return number("ai.circuit.open.seconds"); }
    public int getAiQueueCapacity() { return number("ai.queue.capacity"); }
    public int getAiMaxPendingPerUser() { return number("ai.max.pending.per.user"); }
    public int getAiDailyRequestsPerUser() { return number("ai.daily.requests.per.user"); }
    public int getAiHistoryMessages() { return number("ai.history.messages"); }
    public int getAiHistoryChars() { return number("ai.history.chars"); }
    public int getAiHealthIntervalSeconds() { return number("ai.health.interval.seconds"); }
    public boolean isAiVisionEnabled() { return !"false".equalsIgnoreCase(text("ai.vision.enabled")); }
    public int getAiSummaryTimeoutSeconds() { return number("ai.summary.timeout.seconds"); }
    public int getAiLearningTimeoutSeconds() { return number("ai.learning.timeout.seconds"); }
    public int getAiLearningMaxConcurrent() { return number("ai.learning.max.concurrent"); }
    public int getAiLearningQueueCapacity() { return number("ai.learning.queue.capacity"); }
    public int getAiInsightTimeoutSeconds() { return number("ai.insight.timeout.seconds"); }

    /** Số nguyên cấu hình (đã kiểm tra khoảng trong {@link #validate()}). */
    public int intSetting(String key) { return number(key); }

    /** Cờ true/false; mọi giá trị khác "true" (không phân biệt hoa thường) là false. */
    public boolean flag(String key) { return "true".equalsIgnoreCase(text(key)); }

    /** Giai đoạn 8 — chế độ giao diện GUI Server; giá trị lạ trong file cũ được coi là Sáng. */
    public DesignTokens.Mode getUiTheme() {
        try {
            return DesignTokens.Mode.parse(text("ui.theme"));
        } catch (IllegalArgumentException exception) {
            return DesignTokens.Mode.LIGHT;
        }
    }

    // Giai đoạn 7 — TLS và giới hạn kết nối.
    public String getTlsMode() { return text("server.tls.mode"); }
    public int getMaxConnectionsPerIp() { return number("server.tcp.max.connections.per.ip"); }
    public int getConnectionsPerMinutePerIp() { return number("server.tcp.connections.per.minute.per.ip"); }

    private void requireHttpUrl(String key, String label) {
        String value = text(key);
        if (!value.isEmpty() && !value.startsWith("http://") && !value.startsWith("https://")) {
            throw new IllegalArgumentException(label + " phải bắt đầu bằng http:// hoặc https://");
        }
    }

    public boolean isAiRagUrlDefault() {
        String fromEnvironment = System.getenv("NEXORA_RAG_URL");
        return (fromEnvironment == null || fromEnvironment.isBlank()) && text("ai.rag.url").isEmpty();
    }

    public String getDbPassword() {
        String fromEnvironment = System.getenv(DB_PASSWORD_ENV);
        if (fromEnvironment != null && !fromEnvironment.isBlank()) return fromEnvironment;
        return values.getProperty("db.password", "");
    }

    public boolean isDbPasswordFromEnvironment() {
        String fromEnvironment = System.getenv(DB_PASSWORD_ENV);
        return fromEnvironment != null && !fromEnvironment.isBlank();
    }

    public boolean hasStoredDbPassword() {
        return !values.getProperty("db.password", "").isEmpty();
    }

    public void set(String key, Object value) {
        values.setProperty(key, value == null ? "" : String.valueOf(value).trim());
    }


    public void setDbPassword(char[] password, boolean clear) {
        if (clear) {
            values.setProperty("db.password", "");
        } else if (password != null && password.length > 0) {
            values.setProperty("db.password", new String(password));
        }
    }

    public String text(String key) {
        return values.getProperty(key, "").trim();
    }

    private int number(String key) {
        try {
            return Integer.parseInt(text(key));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Giá trị cấu hình không phải số: " + key);
        }
    }

    private static void requirePort(int port, String name) {
        requireRange(port, 1, 65535, name);
    }

    private static void requireRange(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " phải nằm trong khoảng " + min + " - " + max);
        }
    }

    private static Properties defaults() {
        Properties properties = new Properties();
        properties.setProperty("server.bind.host", "0.0.0.0");
        properties.setProperty("server.tcp.port", "2006");
        properties.setProperty("server.file.port", "2007");
        properties.setProperty("server.audio.udp.port", "50000");
        properties.setProperty("server.video.udp.port", "50001");
        properties.setProperty("server.tcp.max.clients", "128");
        properties.setProperty("server.file.max.transfers", "16");
        properties.setProperty("server.tcp.idle.timeout.seconds", "120");
        properties.setProperty("server.file.timeout.seconds", "30");
        properties.setProperty("server.session.timeout.minutes",
                String.valueOf(Long.getLong("studyconnect.session.timeout.minutes", 720L)));
        properties.setProperty("server.call.ring.timeout.seconds", "45");
        properties.setProperty("server.group.call.max.participants", "6");
        properties.setProperty("storage.upload.dir", Paths.get("server-data", "uploads", "posts").toString());
        properties.setProperty("storage.avatar.dir", Paths.get("server-data", "uploads", "avatars").toString());
        properties.setProperty("storage.max.image.mb", "10");
        properties.setProperty("storage.max.document.mb", "25");
        properties.setProperty("storage.library.dir", Paths.get("server-data", "uploads", "library").toString());
        properties.setProperty("storage.max.library.mb", "25");
        properties.setProperty("storage.library.quota.mb", "1024");
        properties.setProperty("storage.library.daily.uploads", "30");
        properties.setProperty("storage.library.min.free.mb", "1024");
        properties.setProperty("db.connect.timeout.seconds", "5");
        properties.setProperty("db.query.timeout.seconds", "15");
        properties.setProperty("log.memory.max.entries", "5000");
        properties.setProperty("log.file.dir", Paths.get("server-data", "logs").toString());
        properties.setProperty("log.file.max.kb", "1024");
        properties.setProperty("log.file.count", "5");
        // Giữ nguyên hành vi cũ (0.0.0.0:8081) để không làm gián đoạn n8n đang chạy; đổi bằng server.properties.
        properties.setProperty("ai.http.bind.host", "0.0.0.0");
        properties.setProperty("ai.http.port", "8081");
        properties.setProperty("ai.upload.dir", Paths.get("server-data", "uploads", "ai").toString());
        properties.setProperty("ai.max.pdf.mb", "25");
        properties.setProperty("ai.rag.url", "");
        properties.setProperty("ai.rag.timeout.seconds", "60");
        properties.setProperty("ai.max.concurrent.requests", "4");
        // Giai đoạn 4 — Nexora AI có lịch sử. URL để trống = chưa cấu hình; biến môi trường được ưu tiên.
        properties.setProperty("ai.chat.url", "");
        properties.setProperty("ai.ingest.url", "");
        properties.setProperty("ai.health.n8n.url", "");
        properties.setProperty("ai.health.ollama.url", "");
        properties.setProperty("ai.health.qdrant.url", "");
        properties.setProperty("ai.health.extractor.url", "");
        properties.setProperty("ai.chat.model", "");
        properties.setProperty("ai.vision.enabled", "true");
        properties.setProperty("ai.ingest.timeout.seconds", "300");
        properties.setProperty("ai.retry.max", "1");
        properties.setProperty("ai.circuit.failures", "5");
        properties.setProperty("ai.circuit.open.seconds", "30");
        properties.setProperty("ai.queue.capacity", "32");
        properties.setProperty("ai.max.pending.per.user", "2");
        properties.setProperty("ai.daily.requests.per.user", "200");
        properties.setProperty("ai.history.messages", "10");
        properties.setProperty("ai.history.chars", "8000");
        properties.setProperty("ai.health.interval.seconds", "30");
        // Giai đoạn 5 — học tập với Nexora AI. URL để trống = chức năng tạo bằng AI tương ứng chưa bật.
        properties.setProperty("ai.summary.url", "");
        properties.setProperty("ai.quiz.url", "");
        properties.setProperty("ai.flashcard.url", "");
        properties.setProperty("ai.recommend.url", "");
        properties.setProperty("ai.summary.timeout.seconds", "1800");
        properties.setProperty("ai.learning.timeout.seconds", "600");
        properties.setProperty("ai.learning.max.concurrent", "1");
        properties.setProperty("ai.learning.queue.capacity", "16");
        properties.setProperty("ai.moderation.url", "");
        properties.setProperty("ai.security.url", "");
        properties.setProperty("ai.insight.timeout.seconds", "300");
        // Giai đoạn 7 — sao lưu: mặc định mỗi ngày 02:00, giữ 30 ngày (spec §27). Bí mật chỉ đọc từ biến môi trường.
        properties.setProperty("backup.dir", Paths.get("server-data", "backups").toString());
        properties.setProperty("backup.schedule.enabled", "true");
        properties.setProperty("backup.schedule.time", "02:00");
        properties.setProperty("backup.retention.days", "30");
        properties.setProperty("backup.retention.min.keep", "3");
        properties.setProperty("backup.min.free.mb", "1024");
        properties.setProperty("backup.offsite.dir", "");
        properties.setProperty("backup.qdrant.collection", "");
        properties.setProperty("backup.n8n.api.url", "");
        properties.setProperty("backup.remote.timeout.seconds", "600");
        properties.setProperty("backup.verify.db.url", "");
        properties.setProperty("backup.verify.db.username", "");
        // TLS: off = như cũ; optional = nhận cả Client cũ (không mã hóa) và Client TLS; required = chỉ TLS.
        properties.setProperty("server.tls.mode", "off");
        properties.setProperty("server.tls.keystore", "");
        properties.setProperty("server.tcp.max.connections.per.ip", "32");
        properties.setProperty("server.tcp.connections.per.minute.per.ip", "120");
        // Giai đoạn 8: giao diện Sáng (light) hoặc Tối (dark).
        properties.setProperty("ui.theme", "light");

        try (InputStream input = ServerConfig.class.getClassLoader().getResourceAsStream("database.properties")) {
            if (input != null) {
                Properties database = new Properties();
                database.load(input);
                properties.setProperty("db.url", database.getProperty("db.url", "").trim());
                properties.setProperty("db.username", database.getProperty("db.username", "").trim());
                properties.setProperty("db.password", database.getProperty("db.password", ""));
            }
        } catch (IOException exception) {
            System.err.println("Không thể đọc database.properties: " + exception.getMessage());
        }
        return properties;
    }
}
