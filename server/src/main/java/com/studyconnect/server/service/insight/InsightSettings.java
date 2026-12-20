package com.studyconnect.server.service.insight;

import com.studyconnect.server.util.ServerConfig;

import java.time.Duration;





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
