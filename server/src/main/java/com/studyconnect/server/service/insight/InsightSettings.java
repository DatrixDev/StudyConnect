package com.studyconnect.server.service.insight;

import com.studyconnect.server.util.ServerConfig;

import java.time.Duration;

/**
 * Cấu hình workflow Nexora hỗ trợ quản trị (Giai đoạn 6). URL đọc từ biến môi trường trước, sau đó server.properties;
 * để trống nghĩa là chức năng đó tắt. Các luật phát hiện bảo mật vẫn chạy khi không có AI.
 */
public record InsightSettings(String moderationUrl, String securityUrl, Duration timeout) {

    public InsightSettings {
        moderationUrl = moderationUrl == null ? "" : moderationUrl.trim();
        securityUrl = securityUrl == null ? "" : securityUrl.trim();
        if (timeout == null || timeout.isNegative() || timeout.isZero()) timeout = Duration.ofSeconds(300);
    }

    public static InsightSettings from(ServerConfig config) {
        return new InsightSettings(config.aiSetting("ai.moderation.url", "NEXORA_MODERATION_URL"),
                config.aiSetting("ai.security.url", "NEXORA_SECURITY_URL"),
                Duration.ofSeconds(config.getAiInsightTimeoutSeconds()));
    }

    public static InsightSettings forTests(String moderationUrl, String securityUrl) {
        return new InsightSettings(moderationUrl, securityUrl, Duration.ofSeconds(10));
    }

    public boolean moderationConfigured() {
        return !moderationUrl.isEmpty();
    }

    public boolean securityConfigured() {
        return !securityUrl.isEmpty();
    }

    @Override
    public String toString() {
        return "InsightSettings{moderation=" + (moderationConfigured() ? "configured" : "off")
                + ", security=" + (securityConfigured() ? "configured" : "off") + ", timeout=" + timeout.toSeconds() + "s}";
    }
}
