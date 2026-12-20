package com.studyconnect.server.service.ai;

import com.studyconnect.server.util.ServerConfig;

import java.time.Duration;

/**
 * Cấu hình Nexora AI của Server. Địa chỉ và secret đọc từ biến môi trường trước, sau đó tới server.properties;
 * không có giá trị mặc định trỏ tới máy cụ thể. URL để trống nghĩa là chức năng tương ứng chưa được cấu hình.
 *
 * @param authHeader tên header xác thực webhook n8n (NEXORA_RAG_AUTH_HEADER)
 * @param authValue  giá trị header (NEXORA_RAG_AUTH_VALUE hoặc STUDYCONNECT_AI_INTERNAL_SECRET); không bao giờ ghi log
 */
public record AiSettings(String chatUrl, String ingestUrl, String n8nHealthUrl, String ollamaUrl, String qdrantUrl,
                         String qdrantApiKey, String extractorUrl, String chatModel, boolean visionEnabled,
                         Duration chatTimeout, Duration ingestTimeout, int maxRetries, int circuitFailures,
                         Duration circuitOpen, int maxConcurrent, int queueCapacity, int maxPendingPerUser,
                         int dailyRequestsPerUser, int historyMessages, int historyChars, Duration healthInterval,
                         int maxAttachmentMb, String authHeader, String authValue) {

    public static final String DEFAULT_AUTH_HEADER = "X-StudyConnect-Secret";

    public AiSettings {
        chatUrl = clean(chatUrl);
        ingestUrl = clean(ingestUrl);
        n8nHealthUrl = clean(n8nHealthUrl);
        ollamaUrl = trimSlash(clean(ollamaUrl));
        qdrantUrl = trimSlash(clean(qdrantUrl));
        qdrantApiKey = clean(qdrantApiKey);
        extractorUrl = trimSlash(clean(extractorUrl));
        chatModel = clean(chatModel);
        authHeader = clean(authHeader).isEmpty() ? DEFAULT_AUTH_HEADER : clean(authHeader);
        authValue = clean(authValue);
    }

    public static AiSettings from(ServerConfig config) {
        String auth = env("NEXORA_RAG_AUTH_VALUE");
        if (auth.isEmpty()) auth = env("STUDYCONNECT_AI_INTERNAL_SECRET");
        return new AiSettings(
                config.aiSetting("ai.chat.url", "NEXORA_CHAT_URL"),
                config.aiSetting("ai.ingest.url", "NEXORA_INGEST_URL"),
                config.aiSetting("ai.health.n8n.url", "NEXORA_N8N_HEALTH_URL"),
                config.aiSetting("ai.health.ollama.url", "NEXORA_OLLAMA_URL"),
                config.aiSetting("ai.health.qdrant.url", "NEXORA_QDRANT_URL"),
                env("NEXORA_QDRANT_API_KEY"),
                config.aiSetting("ai.health.extractor.url", "NEXORA_EXTRACTOR_URL"),
                config.aiSetting("ai.chat.model", "NEXORA_CHAT_MODEL"),
                config.isAiVisionEnabled(),
                Duration.ofSeconds(config.getAiRagTimeoutSeconds()),
                Duration.ofSeconds(config.getAiIngestTimeoutSeconds()),
                config.getAiRetryMax(),
                config.getAiCircuitFailures(),
                Duration.ofSeconds(config.getAiCircuitOpenSeconds()),
                config.getAiMaxConcurrentRequests(),
                config.getAiQueueCapacity(),
                config.getAiMaxPendingPerUser(),
                config.getAiDailyRequestsPerUser(),
                config.getAiHistoryMessages(),
                config.getAiHistoryChars(),
                Duration.ofSeconds(config.getAiHealthIntervalSeconds()),
                config.getAiMaxPdfMb(),
                env("NEXORA_RAG_AUTH_HEADER"),
                auth);
    }

    /** Cấu hình cho test: chỉ đặt URL workflow, các giới hạn lấy giá trị mặc định của Server. */
    public static AiSettings forTests(String chatUrl, String ingestUrl) {
        return new AiSettings(chatUrl, ingestUrl, "", "", "", "", "", "", true, Duration.ofSeconds(5),
                Duration.ofSeconds(10), 1, 5, Duration.ofSeconds(30), 2, 8, 2, 200, 10, 8000,
                Duration.ofSeconds(30), 25, "", "");
    }

    public boolean chatConfigured() {
        return !chatUrl.isEmpty();
    }

    public boolean ingestConfigured() {
        return !ingestUrl.isEmpty();
    }

    /** Thời gian tối đa một yêu cầu có thể chạy, gồm các lần thử lại; dùng cho hạn của grant. */
    public Duration chatBudget() {
        return chatTimeout.multipliedBy(maxRetries + 1L).plusSeconds(30);
    }

    public Duration ingestBudget() {
        return ingestTimeout.multipliedBy(maxRetries + 1L).plusSeconds(60);
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value.trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimSlash(String value) {
        String result = value;
        while (result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    /** Không in secret khi record bị ghi log. */
    @Override
    public String toString() {
        return "AiSettings[chatConfigured=" + chatConfigured() + ", ingestConfigured=" + ingestConfigured()
                + ", maxConcurrent=" + maxConcurrent + ", queueCapacity=" + queueCapacity + "]";
    }
}
