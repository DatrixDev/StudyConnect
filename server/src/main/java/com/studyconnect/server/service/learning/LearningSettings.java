package com.studyconnect.server.service.learning;

import com.studyconnect.server.util.ServerConfig;

import java.time.Duration;

/**
 * Cấu hình các workflow học tập (Giai đoạn 5). URL đọc từ biến môi trường trước, sau đó server.properties; để trống
 * nghĩa là chức năng tạo bằng AI tương ứng chưa bật (dữ liệu đã có vẫn xem và học được).
 */
public record LearningSettings(String summaryUrl, String quizUrl, String flashcardUrl, String recommendUrl,
                               Duration summaryTimeout, Duration generateTimeout, Duration recommendTimeout,
                               int threads, int queueCapacity) {

    public LearningSettings {
        summaryUrl = clean(summaryUrl);
        quizUrl = clean(quizUrl);
        flashcardUrl = clean(flashcardUrl);
        recommendUrl = clean(recommendUrl);
    }

    public static LearningSettings from(ServerConfig config) {
        return new LearningSettings(
                config.aiSetting("ai.summary.url", "NEXORA_SUMMARY_URL"),
                config.aiSetting("ai.quiz.url", "NEXORA_QUIZ_URL"),
                config.aiSetting("ai.flashcard.url", "NEXORA_FLASHCARD_URL"),
                config.aiSetting("ai.recommend.url", "NEXORA_RECOMMEND_URL"),
                Duration.ofSeconds(config.getAiSummaryTimeoutSeconds()),
                Duration.ofSeconds(config.getAiLearningTimeoutSeconds()),
                Duration.ofSeconds(60),
                config.getAiLearningMaxConcurrent(),
                config.getAiLearningQueueCapacity());
    }

    public static LearningSettings forTests(String summaryUrl, String quizUrl, String flashcardUrl, String recommendUrl) {
        return new LearningSettings(summaryUrl, quizUrl, flashcardUrl, recommendUrl, Duration.ofSeconds(10),
                Duration.ofSeconds(10), Duration.ofSeconds(5), 1, 8);
    }

    public boolean summaryConfigured() {
        return !summaryUrl.isEmpty();
    }

    public boolean quizConfigured() {
        return !quizUrl.isEmpty();
    }

    public boolean flashcardConfigured() {
        return !flashcardUrl.isEmpty();
    }

    public boolean recommendConfigured() {
        return !recommendUrl.isEmpty();
    }

    /** Hạn của grant: đủ cho mọi lần thử lại của yêu cầu dài nhất. */
    public Duration grantBudget(Duration timeout, int maxRetries) {
        return timeout.multipliedBy(maxRetries + 1L).plusSeconds(60);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public String toString() {
        return "LearningSettings[summary=" + summaryConfigured() + ", quiz=" + quizConfigured() + ", flashcard="
                + flashcardConfigured() + ", recommend=" + recommendConfigured() + ", threads=" + threads + "]";
    }
}
