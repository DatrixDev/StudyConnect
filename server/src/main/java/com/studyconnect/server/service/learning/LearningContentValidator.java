package com.studyconnect.server.service.learning;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.server.model.dao.LearningStore.NewCard;
import com.studyconnect.server.model.dao.LearningStore.NewQuestion;
import com.studyconnect.server.model.dao.LearningStore.SummaryResult;
import com.studyconnect.server.service.ai.AiException;
import com.studyconnect.server.service.ai.HttpAiTransport;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Kiểm tra dữ liệu model trả về trước khi lưu database. Model có thể trả JSON thiếu trường, đáp án ngoài phạm vi,
 * lựa chọn trùng hoặc câu hỏi lặp: những mục sai bị loại; còn quá ít mục hợp lệ thì cả yêu cầu thất bại với thông báo rõ
 * (mã REJECTED để người dùng thấy đúng nguyên nhân).
 * Mọi văn bản bị loại ký tự điều khiển và cắt theo giới hạn của database.
 */
public final class LearningContentValidator {
    static final int MAX_QUESTION_CHARS = 1_000;
    static final int MAX_OPTION_CHARS = 300;
    static final int MAX_EXPLANATION_CHARS = 2_000;
    static final int MIN_OPTIONS = 2;
    static final int MAX_OPTIONS = 6;
    static final int MAX_SUMMARY_CHARS = 60_000;
    static final int MAX_PAGE = 100_000;
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]");
    private static final Pattern LETTER_PREFIX = Pattern.compile("^\\s*\\(?([A-Fa-f])[.):]\\s+");

    private LearningContentValidator() {
    }

    /** Ít nhất một nửa số mục được yêu cầu phải hợp lệ. */
    static int minimumAccepted(int requested) {
        return Math.max(1, (requested + 1) / 2);
    }

    public static List<NewQuestion> questions(JsonObject response, int requested, String fallbackDifficulty)
            throws AiException {
        JsonArray items = array(response, "questions", "câu hỏi");
        List<NewQuestion> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonElement element : items) {
            if (result.size() >= requested) break;
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String question = text(item, "question", MAX_QUESTION_CHARS, false);
            if (question == null || question.length() < 5) continue;
            List<String> options = options(item.get("options"));
            if (options == null) continue;
            Integer correct = integer(item.get("correctIndex"));
            if (correct == null || correct < 0 || correct >= options.size()) continue;
            if (!seen.add(normalize(question))) continue;
            String explanation = text(item, "explanation", MAX_EXPLANATION_CHARS, true);
            result.add(new NewQuestion(question, options, correct, explanation == null ? "" : explanation,
                    difficulty(item, fallbackDifficulty), page(item.get("sourcePage"))));
        }
        if (result.size() < minimumAccepted(requested)) {
            throw new AiException(AiException.Code.REJECTED, "Model chỉ tạo được " + result.size() + "/" + requested
                    + " câu hỏi hợp lệ. Hãy thử lại hoặc giảm số câu.");
        }
        return result;
    }

    public static List<NewCard> cards(JsonObject response, int requested, String fallbackDifficulty)
            throws AiException {
        JsonArray items = array(response, "cards", "thẻ ghi nhớ");
        List<NewCard> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonElement element : items) {
            if (result.size() >= requested) break;
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String front = text(item, "front", LearningCommandDTO.MAX_FRONT_LENGTH, false);
            String back = text(item, "back", LearningCommandDTO.MAX_BACK_LENGTH, true);
            if (front == null || front.isEmpty() || back == null || back.isEmpty()) continue;
            if (!seen.add(normalize(front))) continue;
            String topic = text(item, "topic", LearningCommandDTO.MAX_TOPIC_LENGTH, false);
            result.add(new NewCard(front, back, topic, difficulty(item, fallbackDifficulty), page(item.get("sourcePage"))));
        }
        if (result.size() < minimumAccepted(requested)) {
            throw new AiException(AiException.Code.REJECTED, "Model chỉ tạo được " + result.size() + "/" + requested
                    + " thẻ hợp lệ. Hãy thử lại hoặc giảm số thẻ.");
        }
        return result;
    }

    public static SummaryResult summary(JsonObject response) throws AiException {
        requireSuccess(response);
        String content = text(response, "summary", MAX_SUMMARY_CHARS, true);
        if (content == null || content.isBlank()) {
            throw new AiException(AiException.Code.BAD_RESPONSE, "Workflow không trả về nội dung tóm tắt");
        }
        JsonObject coverage = response.has("coverage") && response.get("coverage").isJsonObject()
                ? response.getAsJsonObject("coverage") : new JsonObject();
        Integer total = nonNegative(coverage.get("pagesTotal"));
        Integer covered = nonNegative(coverage.get("pagesCovered"));
        if (total != null && covered != null && covered > total) covered = total;
        boolean truncated = coverage.has("truncated") && coverage.get("truncated").isJsonPrimitive()
                && coverage.get("truncated").getAsBoolean();
        if (total != null && covered != null && covered < total) truncated = true;
        return new SummaryResult(content, total, covered, nonNegative(coverage.get("sections")),
                nonNegative(coverage.get("ocrPages")), truncated, model(response));
    }

    public static String model(JsonObject response) {
        String model = text(response, "model", 120, false);
        return model == null || model.isBlank() ? null : model;
    }

    static void requireSuccess(JsonObject response) throws AiException {
        if (response == null) throw new AiException(AiException.Code.BAD_RESPONSE, "Workflow không trả về dữ liệu");
        if (response.has("success") && response.get("success").isJsonPrimitive()
                && !response.get("success").getAsBoolean()) {
            throw new AiException(AiException.Code.REJECTED, HttpAiTransport.workflowMessage(response));
        }
    }

    private static JsonArray array(JsonObject response, String key, String label) throws AiException {
        requireSuccess(response);
        JsonElement element = response.get(key);
        if (element == null || !element.isJsonArray()) {
            throw new AiException(AiException.Code.BAD_RESPONSE, "Workflow không trả về danh sách " + label);
        }
        return element.getAsJsonArray();
    }

    private static List<String> options(JsonElement element) {
        if (element == null || !element.isJsonArray()) return null;
        List<String> raw = new ArrayList<>();
        for (JsonElement option : element.getAsJsonArray()) {
            if (!option.isJsonPrimitive()) return null;
            raw.add(clean(option.getAsString(), MAX_OPTION_CHARS, false));
        }
        if (raw.size() < MIN_OPTIONS || raw.size() > MAX_OPTIONS) return null;
        // "A. ...", "B) ..." chỉ bỏ khi mọi lựa chọn đều có tiền tố theo đúng thứ tự.
        boolean lettered = true;
        for (int index = 0; index < raw.size() && lettered; index++) {
            var matcher = LETTER_PREFIX.matcher(raw.get(index));
            lettered = matcher.find() && Character.toUpperCase(matcher.group(1).charAt(0)) == 'A' + index;
        }
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String option : raw) {
            String value = lettered ? LETTER_PREFIX.matcher(option).replaceFirst("").strip() : option;
            if (value.isEmpty() || !seen.add(normalize(value))) return null;
            result.add(value);
        }
        return result;
    }

    private static String difficulty(JsonObject item, String fallback) {
        String value = text(item, "difficulty", 16, false);
        if (value != null) {
            value = value.toUpperCase(Locale.ROOT);
            if (LearningCommandDTO.DIFFICULTY_EASY.equals(value) || LearningCommandDTO.DIFFICULTY_MEDIUM.equals(value)
                    || LearningCommandDTO.DIFFICULTY_HARD.equals(value)) {
                return value;
            }
        }
        return LearningCommandDTO.DIFFICULTY_MIXED.equals(fallback) || fallback == null
                ? LearningCommandDTO.DIFFICULTY_MEDIUM : fallback;
    }

    private static Integer page(JsonElement element) {
        Integer value = integer(element);
        return value == null || value < 1 || value > MAX_PAGE ? null : value;
    }

    private static Integer nonNegative(JsonElement element) {
        Integer value = integer(element);
        return value == null || value < 0 ? null : value;
    }

    private static Integer integer(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) return null;
        try {
            double value = element.getAsDouble();
            if (!Double.isFinite(value) || value != Math.rint(value) || Math.abs(value) > Integer.MAX_VALUE) return null;
            return (int) value;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static String text(JsonObject object, String key, int max, boolean multiline) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()) return null;
        return clean(element.getAsString(), max, multiline);
    }

    /** Bỏ ký tự điều khiển; một dòng thì gộp khoảng trắng; nhiều dòng thì giữ xuống dòng. Cắt theo {@code max}. */
    public static String clean(String value, int max, boolean multiline) {
        if (value == null) return null;
        String result = CONTROL.matcher(value).replaceAll("");
        result = multiline ? result.replace("\t", "    ").replaceAll("\\n{4,}", "\n\n\n").strip()
                : result.replaceAll("\\s+", " ").strip();
        if (result.length() > max) result = result.substring(0, max - 1).strip() + "…";
        return result;
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}]+", " ").strip();
    }
}
