package com.studyconnect.server.service.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Kiểm tra định kỳ n8n, Ollama, Qdrant và Document Extractor bằng các URL trong cấu hình (qua Tailscale/LAN).
 * Đồng thời đo khả năng thật của hệ thống:
 * <ul>
 *   <li>Vision: đọc {@code capabilities} của model trả lời qua {@code POST /api/show} của Ollama.</li>
 *   <li>OCR và LibreOffice: đọc {@code GET /capabilities} của Document Extractor.</li>
 * </ul>
 * Dịch vụ chưa cấu hình URL được báo "chưa cấu hình", không bị coi là lỗi và không được đoán trạng thái.
 */
public final class AiHealthMonitor {
    static final Duration PROBE_TIMEOUT = Duration.ofSeconds(4);
    static final int MAX_BODY_BYTES = 256 * 1024;

    public enum Service {
        N8N("n8n"), OLLAMA("Ollama"), QDRANT("Qdrant"), EXTRACTOR("Document Extractor");

        private final String label;

        Service(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** @param up null khi chưa cấu hình hoặc chưa kiểm tra lần nào */
    public record Status(Service service, boolean configured, Boolean up, long latencyMs, long checkedAt,
                         String detail) {
    }

    /** Khả năng đo được; null nghĩa là chưa biết (dịch vụ chưa cấu hình hoặc không trả lời). */
    public record Capabilities(String model, Boolean modelInstalled, Boolean vision, Boolean ocr,
                               List<String> ocrLanguages, Boolean legacyOffice) {
        public static Capabilities unknown(String model) {
            return new Capabilities(model, null, null, null, List.of(), null);
        }
    }

    public record ProbeResponse(int status, String body) {
    }

    /** Gửi yêu cầu kiểm tra; tách ra để test. */
    public interface Probe {
        ProbeResponse get(String url, Map<String, String> headers, Duration timeout) throws IOException;

        ProbeResponse post(String url, String json, Duration timeout) throws IOException;
    }

    private final AiSettings settings;
    private final Probe probe;
    private final LongSupplier clock;
    private final Map<Service, Status> statuses = new EnumMap<>(Service.class);
    private volatile Capabilities capabilities;
    private ScheduledExecutorService scheduler;

    public AiHealthMonitor(AiSettings settings) {
        this(settings, httpProbe(), System::currentTimeMillis);
    }

    public AiHealthMonitor(AiSettings settings, Probe probe, LongSupplier clock) {
        this.settings = settings;
        this.probe = probe;
        this.clock = clock;
        this.capabilities = Capabilities.unknown(settings.chatModel());
        for (Service service : Service.values()) {
            statuses.put(service, new Status(service, !url(service).isEmpty(), null, 0, 0,
                    url(service).isEmpty() ? "Chưa cấu hình" : "Chưa kiểm tra"));
        }
    }

    public synchronized void start() {
        if (scheduler != null) return;
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "nexora-health");
            thread.setDaemon(true);
            return thread;
        });
        long interval = Math.max(10, settings.healthInterval().toSeconds());
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                checkNow();
            } catch (RuntimeException exception) {
                System.err.println("[NEXORA] Lỗi kiểm tra dịch vụ AI: " + exception);
            }
        }, 2, interval, TimeUnit.SECONDS);
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    /** Kiểm tra tất cả dịch vụ đã cấu hình (gọi ở luồng nền, mỗi dịch vụ tối đa vài giây). */
    public void checkNow() {
        Boolean vision = null;
        Boolean installed = null;
        Boolean ocr = null;
        Boolean legacyOffice = null;
        List<String> languages = List.of();

        record(Service.N8N, simple(Service.N8N, settings.n8nHealthUrl(), Map.of()));
        if (!settings.qdrantUrl().isEmpty()) {
            Map<String, String> headers = settings.qdrantApiKey().isEmpty()
                    ? Map.of() : Map.of("api-key", settings.qdrantApiKey());
            record(Service.QDRANT, simple(Service.QDRANT, settings.qdrantUrl() + "/healthz", headers));
        } else {
            record(Service.QDRANT, notConfigured(Service.QDRANT));
        }

        if (!settings.ollamaUrl().isEmpty()) {
            Status ollama = simple(Service.OLLAMA, settings.ollamaUrl() + "/api/version", Map.of());
            if (Boolean.TRUE.equals(ollama.up()) && !settings.chatModel().isEmpty()) {
                try {
                    JsonObject request = new JsonObject();
                    request.addProperty("model", settings.chatModel());
                    ProbeResponse show = probe.post(settings.ollamaUrl() + "/api/show", request.toString(),
                            PROBE_TIMEOUT);
                    if (show.status() == 200) {
                        installed = true;
                        vision = hasCapability(show.body(), "vision");
                    } else if (show.status() == 404) {
                        installed = false;
                        vision = false;
                        ollama = withDetail(ollama, "Không tìm thấy model " + settings.chatModel());
                    }
                } catch (IOException exception) {
                    // Giữ trạng thái Ollama; khả năng Vision chưa xác định.
                }
            }
            record(Service.OLLAMA, ollama);
        } else {
            record(Service.OLLAMA, notConfigured(Service.OLLAMA));
        }

        if (!settings.extractorUrl().isEmpty()) {
            Status extractor = simple(Service.EXTRACTOR, settings.extractorUrl() + "/health", Map.of());
            if (Boolean.TRUE.equals(extractor.up())) {
                try {
                    ProbeResponse response = probe.get(settings.extractorUrl() + "/capabilities", Map.of(),
                            PROBE_TIMEOUT);
                    if (response.status() == 200) {
                        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                        JsonObject ocrInfo = object(json, "ocr");
                        if (ocrInfo != null) {
                            ocr = bool(ocrInfo, "available");
                            languages = strings(ocrInfo.get("languages"));
                        }
                        JsonObject office = object(json, "libreoffice");
                        if (office != null) legacyOffice = bool(office, "available");
                    }
                } catch (IOException | RuntimeException exception) {
                    // Extractor bản cũ chưa có /capabilities: khả năng OCR chưa xác định.
                }
            }
            record(Service.EXTRACTOR, extractor);
        } else {
            record(Service.EXTRACTOR, notConfigured(Service.EXTRACTOR));
        }
        capabilities = new Capabilities(settings.chatModel(), installed, vision, ocr, languages, legacyOffice);
    }

    private Status simple(Service service, String url, Map<String, String> headers) {
        if (url == null || url.isEmpty()) return notConfigured(service);
        long started = clock.getAsLong();
        try {
            ProbeResponse response = probe.get(url, headers, PROBE_TIMEOUT);
            long latency = Math.max(0, clock.getAsLong() - started);
            boolean up = response.status() >= 200 && response.status() < 300;
            return new Status(service, true, up, latency, clock.getAsLong(),
                    up ? "Hoạt động" : "HTTP " + response.status());
        } catch (IOException exception) {
            return new Status(service, true, false, Math.max(0, clock.getAsLong() - started), clock.getAsLong(),
                    "Không kết nối được (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private Status notConfigured(Service service) {
        return new Status(service, false, null, 0, clock.getAsLong(), "Chưa cấu hình");
    }

    private static Status withDetail(Status status, String detail) {
        return new Status(status.service(), status.configured(), status.up(), status.latencyMs(), status.checkedAt(),
                detail);
    }

    private synchronized void record(Service service, Status status) {
        statuses.put(service, new Status(service, status.configured(), status.up(), status.latencyMs(),
                status.checkedAt(), status.detail()));
    }

    private String url(Service service) {
        return switch (service) {
            case N8N -> settings.n8nHealthUrl();
            case OLLAMA -> settings.ollamaUrl();
            case QDRANT -> settings.qdrantUrl();
            case EXTRACTOR -> settings.extractorUrl();
        };
    }

    public synchronized Map<Service, Status> statuses() {
        return Collections.unmodifiableMap(new EnumMap<>(statuses));
    }

    public Capabilities capabilities() {
        return capabilities;
    }

    /** n8n đã cấu hình kiểm tra và đang không trả lời. */
    public synchronized boolean n8nDown() {
        Status status = statuses.get(Service.N8N);
        return status.configured() && Boolean.FALSE.equals(status.up());
    }

    static Boolean hasCapability(String body, String capability) {
        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            JsonElement list = json.get("capabilities");
            if (list == null || !list.isJsonArray()) return null; // Ollama cũ không báo capabilities
            for (JsonElement element : list.getAsJsonArray()) {
                if (element.isJsonPrimitive() && capability.equalsIgnoreCase(element.getAsString())) return true;
            }
            return false;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static JsonObject object(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static Boolean bool(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsBoolean() : null;
    }

    private static List<String> strings(JsonElement element) {
        if (element == null || !element.isJsonArray()) return List.of();
        List<String> result = new ArrayList<>();
        JsonArray array = element.getAsJsonArray();
        for (JsonElement item : array) {
            if (item.isJsonPrimitive() && result.size() < 50) result.add(item.getAsString());
        }
        return List.copyOf(result);
    }

    private static Probe httpProbe() {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        return new Probe() {
            @Override
            public ProbeResponse get(String url, Map<String, String> headers, Duration timeout) throws IOException {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET();
                headers.forEach(builder::header);
                return send(builder.build());
            }

            @Override
            public ProbeResponse post(String url, String json, Duration timeout) throws IOException {
                return send(HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build());
            }

            private ProbeResponse send(HttpRequest request) throws IOException {
                try {
                    HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                    try (InputStream input = response.body()) {
                        byte[] bytes = input.readNBytes(MAX_BODY_BYTES);
                        return new ProbeResponse(response.statusCode(), new String(bytes, StandardCharsets.UTF_8));
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Bị gián đoạn", exception);
                } catch (IllegalArgumentException exception) {
                    throw new IOException("URL không hợp lệ", exception);
                }
            }
        };
    }
}
