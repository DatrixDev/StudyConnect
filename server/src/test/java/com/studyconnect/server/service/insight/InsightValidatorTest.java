package com.studyconnect.server.service.insight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.studyconnect.server.service.ai.AiException;
import org.junit.jupiter.api.Test;

class InsightValidatorTest {

    private static JsonObject moderation(String category, String severity, Object confidence, String action) {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("category", category);
        json.addProperty("severity", severity);
        if (confidence instanceof Number number) json.addProperty("confidence", number);
        else if (confidence != null) json.addProperty("confidence", confidence.toString());
        json.addProperty("summary", "Quảng cáo lặp lại nhiều lần.");
        json.addProperty("explanation", "Ba người báo cáo, nội dung chứa 4 liên kết.");
        json.addProperty("suggestedAction", action);
        json.addProperty("coverage", "full");
        json.addProperty("model", "qwen-test");
        return json;
    }

    @Test
    void acceptsValidModerationAndNormalizesCase() throws AiException {
        InsightValidator.ModerationResult result = InsightValidator.moderation(moderation("spam", "high", 82, "hide"));
        assertEquals("SPAM", result.category());
        assertEquals("HIGH", result.severity());
        assertEquals(82, result.confidence());
        assertEquals("HIDE", result.suggestedAction());
        assertEquals("FULL", result.coverage());
        assertEquals("qwen-test", result.model());
    }

    @Test
    void confidenceFractionIsScaledAndOutOfRangeDropped() throws AiException {
        assertEquals(75, InsightValidator.moderation(moderation("SPAM", "LOW", 0.75, "WARN")).confidence());
        assertNull(InsightValidator.moderation(moderation("SPAM", "LOW", 140, "WARN")).confidence());
        assertNull(InsightValidator.moderation(moderation("SPAM", "LOW", "cao", "WARN")).confidence());
    }

    @Test
    void cleanMeansNoActionAndViolationNeverHasNoSeverity() throws AiException {
        InsightValidator.ModerationResult clean = InsightValidator.moderation(moderation("CLEAN", "HIGH", 60, "DELETE"));
        assertEquals("NONE", clean.severity());
        assertEquals("NONE", clean.suggestedAction());
        InsightValidator.ModerationResult spam = InsightValidator.moderation(moderation("SPAM", "NONE", 60, "WARN"));
        assertEquals("LOW", spam.severity());
    }

    @Test
    void rejectsUnknownLabelsMissingSummaryAndFailedWorkflow() {
        assertThrows(AiException.class, () -> InsightValidator.moderation(moderation("VIRUS", "LOW", 1, "WARN")));
        assertThrows(AiException.class, () -> InsightValidator.moderation(moderation("SPAM", "EXTREME", 1, "WARN")));
        assertThrows(AiException.class, () -> InsightValidator.moderation(moderation("SPAM", "LOW", 1, "BAN_FOREVER")));
        JsonObject noSummary = moderation("SPAM", "LOW", 1, "WARN");
        noSummary.addProperty("summary", "   ");
        assertThrows(AiException.class, () -> InsightValidator.moderation(noSummary));
        JsonObject failed = new JsonObject();
        failed.addProperty("success", false);
        JsonObject error = new JsonObject();
        error.addProperty("code", "MODEL_NOT_FOUND");
        error.addProperty("message", "Model chưa được cài");
        failed.add("error", error);
        AiException exception = assertThrows(AiException.class, () -> InsightValidator.moderation(failed));
        assertEquals(AiException.Code.REJECTED, exception.code());
        assertThrows(AiException.class, () -> InsightValidator.moderation(null));
    }

    @Test
    void unknownCoverageIsIgnored() throws AiException {
        JsonObject json = moderation("SPAM", "LOW", 50, "WARN");
        json.addProperty("coverage", "EVERYTHING");
        assertNull(InsightValidator.moderation(json).coverage());
        json.remove("coverage");
        assertNull(InsightValidator.moderation(json).coverage(), "Thiếu phạm vi không làm hỏng đề xuất");
    }

    @Test
    void securityReportNeedsText() throws AiException {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("report", "## Tóm tắt\nKhông có dấu hiệu vượt ngưỡng.\u0000");
        json.addProperty("model", "qwen-test");
        InsightValidator.SecurityResult result = InsightValidator.security(json);
        assertEquals("## Tóm tắt\nKhông có dấu hiệu vượt ngưỡng.", result.content());
        json.addProperty("report", " ");
        assertThrows(AiException.class, () -> InsightValidator.security(json));
    }
}
