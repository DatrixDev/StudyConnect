package com.studyconnect.server.service.insight;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.server.service.ai.AiException;
import com.studyconnect.server.service.ai.HttpAiTransport;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Kiểm tra phản hồi của workflow kiểm duyệt/bảo mật trước khi lưu. Model có thể trả nhãn lạ, độ tin cậy ngoài khoảng hoặc
 * đề xuất mâu thuẫn ("không vi phạm" nhưng đề nghị xóa): giá trị lạ bị từ chối, mâu thuẫn được đưa về an toàn
 * (không vi phạm thì không đề xuất xử lý).
 */
public final class InsightValidator {
    static final int MAX_SUMMARY = 1_000;
    static final int MAX_EXPLANATION = 4_000;
    static final int MAX_REPORT = 60_000;
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]");

    public record ModerationResult(String category, String severity, Integer confidence, String summary,
                                   String explanation, String suggestedAction, String coverage, String model) {
    }

    /** Nội dung báo cáo AI. Mức rủi ro không lấy từ AI mà tính bằng luật ở Server (SecuritySignals). */
    public record SecurityResult(String content, String model) {
    }

    private InsightValidator() {
    }

    public static ModerationResult moderation(JsonObject response) throws AiException {
        requireSuccess(response);
        String category = upper(text(response, "category", 20));
        if (category == null || !AiReviewDTO.categories().contains(category)) {
            throw bad("Workflow trả về loại vi phạm không hợp lệ");
        }
        String severity = upper(text(response, "severity", 10));
        if (severity == null || !AiReviewDTO.severities().contains(severity)) {
            throw bad("Workflow trả về mức độ không hợp lệ");
        }
        String action = upper(text(response, "suggestedAction", 12));
        if (action == null || !AiReviewDTO.actions().contains(action)) {
            throw bad("Workflow trả về đề xuất xử lý không hợp lệ");
        }
        Integer confidence = integer(response.get("confidence"));
        if (confidence != null && (confidence < 0 || confidence > 100)) confidence = null;
        String summary = text(response, "summary", MAX_SUMMARY);
        if (summary == null || summary.isBlank()) throw bad("Workflow không trả về tóm tắt nhận định");
        String explanation = text(response, "explanation", MAX_EXPLANATION);
        String coverage = upper(text(response, "coverage", 10));
        // Set.of(...).contains(null) ném NullPointerException: model có thể bỏ trống trường này.
        if (coverage != null && !Set.of(AiReviewDTO.COVERAGE_FULL, AiReviewDTO.COVERAGE_EXCERPT,
                AiReviewDTO.COVERAGE_METADATA).contains(coverage)) {
            coverage = null;
        }
        if (AiReviewDTO.CATEGORY_CLEAN.equals(category)) {
            severity = AiReviewDTO.SEVERITY_NONE;
            action = AiReviewDTO.ACTION_NONE;
        } else if (AiReviewDTO.SEVERITY_NONE.equals(severity)) {
            severity = "LOW";
        }
        return new ModerationResult(category, severity, confidence, summary, explanation, action, coverage,
                text(response, "model", 120));
    }

    public static SecurityResult security(JsonObject response) throws AiException {
        requireSuccess(response);
        String content = text(response, "report", MAX_REPORT);
        if (content == null || content.isBlank()) throw bad("Workflow không trả về nội dung báo cáo");
        return new SecurityResult(content, text(response, "model", 120));
    }

    static void requireSuccess(JsonObject response) throws AiException {
        if (response == null) throw bad("Workflow không trả về dữ liệu");
        if (response.has("success") && response.get("success").isJsonPrimitive()
                && !response.get("success").getAsBoolean()) {
            throw new AiException(AiException.Code.REJECTED, HttpAiTransport.workflowMessage(response));
        }
    }

    private static AiException bad(String message) {
        return new AiException(AiException.Code.BAD_RESPONSE, message);
    }

    private static String upper(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String text(JsonObject object, String key, int max) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) return null;
        String value = CONTROL.matcher(element.getAsString()).replaceAll("").trim();
        if (value.isEmpty()) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static Integer integer(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) return null;
        try {
            double value = element.getAsDouble();
            if (Double.isNaN(value) || Double.isInfinite(value)) return null;
            // Model đôi khi trả 0–1 thay cho 0–100.
            if (value > 0 && value <= 1 && element.getAsString().contains(".")) value *= 100;
            return (int) Math.round(value);
        } catch (NumberFormatException | UnsupportedOperationException exception) {
            return null;
        }
    }
}
