package com.studyconnect.server.service.learning;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.server.model.dao.LearningStore.NewCard;
import com.studyconnect.server.model.dao.LearningStore.NewQuestion;
import com.studyconnect.server.model.dao.LearningStore.SummaryResult;
import com.studyconnect.server.service.ai.AiException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LearningContentValidatorTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void keepsValidQuestionsAndDropsBrokenOnes() throws Exception {
        JsonObject response = json("""
                {"success": true, "model": "qwen", "questions": [
                  {"question": "Độ phức tạp tìm kiếm nhị phân?", "options": ["A. O(n)", "B. O(log n)", "C. O(1)", "D. O(n^2)"],
                   "correctIndex": 1, "explanation": "Mỗi bước chia đôi.", "difficulty": "easy", "sourcePage": 3},
                  {"question": "Câu thiếu đáp án đúng", "options": ["x", "y"]},
                  {"question": "Đáp án đúng ngoài phạm vi?", "options": ["x", "y"], "correctIndex": 5},
                  {"question": "Lựa chọn trùng nhau?", "options": ["x", "X "], "correctIndex": 0},
                  {"question": "Chỉ một lựa chọn?", "options": ["x"], "correctIndex": 0},
                  {"question": "độ phức tạp TÌM KIẾM nhị phân", "options": ["p", "q"], "correctIndex": 0},
                  {"question": "Stack hoạt động theo nguyên tắc nào?", "options": ["LIFO", "FIFO"], "correctIndex": 0.0,
                   "difficulty": "khó lắm", "sourcePage": -2}
                ]}""");
        List<NewQuestion> questions = LearningContentValidator.questions(response, 4, "MEDIUM");
        assertEquals(2, questions.size(), "Chỉ giữ câu hợp lệ, không trùng lặp");
        NewQuestion first = questions.get(0);
        assertEquals(List.of("O(n)", "O(log n)", "O(1)", "O(n^2)"), first.options(), "Bỏ tiền tố A./B./C./D.");
        assertEquals(1, first.correctIndex());
        assertEquals("EASY", first.difficulty());
        assertEquals(3, first.sourcePage());
        NewQuestion second = questions.get(1);
        assertEquals("MEDIUM", second.difficulty(), "Độ khó lạ thì dùng độ khó đã chọn");
        assertNull(second.sourcePage(), "Số trang âm bị bỏ");
        assertEquals("", second.explanation());
    }

    @Test
    void keepsLetterLikeOptionsWhenNotAllAreLettered() throws Exception {
        JsonObject response = json("""
                {"questions": [{"question": "Chọn biểu thức đúng", "options": ["A) là tập rỗng", "x + 1"], "correctIndex": 0}]}""");
        assertEquals(List.of("A) là tập rỗng", "x + 1"),
                LearningContentValidator.questions(response, 1, "EASY").get(0).options());
    }

    @Test
    void failsWithClearMessageWhenTooFewItemsAreValid() {
        JsonObject response = json("""
                {"questions": [{"question": "Một câu hợp lệ thôi", "options": ["a", "b"], "correctIndex": 0}]}""");
        AiException error = assertThrows(AiException.class,
                () -> LearningContentValidator.questions(response, 10, "MEDIUM"));
        assertEquals(AiException.Code.REJECTED, error.code());
        assertTrue(error.userMessage().contains("1/10"));
    }

    @Test
    void rejectsMissingListAndWorkflowErrors() {
        assertEquals(AiException.Code.BAD_RESPONSE, assertThrows(AiException.class,
                () -> LearningContentValidator.questions(json("{\"success\": true}"), 5, "EASY")).code());
        AiException rejected = assertThrows(AiException.class, () -> LearningContentValidator.cards(
                json("{\"success\": false, \"error\": {\"message\": \"Tài liệu không có chữ\"}}"), 5, "EASY"));
        assertEquals(AiException.Code.REJECTED, rejected.code());
        assertEquals("Tài liệu không có chữ", rejected.userMessage());
    }

    @Test
    void cleansCardsAndRespectsRequestedCount() throws Exception {
        JsonArray cards = new JsonArray();
        JsonObject empty = new JsonObject();
        empty.addProperty("front", "  ");
        empty.addProperty("back", "thiếu mặt trước");
        cards.add(empty);
        for (int index = 0; index < 8; index++) {
            JsonObject card = new JsonObject();
            card.addProperty("front", "Thuật ngữ\u0007 " + index);
            card.addProperty("back", "Định nghĩa\n\n\n\n\n" + index);
            card.addProperty("topic", "CTDL");
            cards.add(card);
        }
        JsonObject response = new JsonObject();
        response.add("cards", cards);
        List<NewCard> result = LearningContentValidator.cards(response, 5, "MIXED");
        assertEquals(5, result.size());
        assertEquals("Thuật ngữ 0", result.get(0).front(), "Bỏ ký tự điều khiển");
        assertEquals("Định nghĩa\n\n\n0", result.get(0).back(), "Gộp dòng trống thừa");
        assertEquals("MEDIUM", result.get(0).difficulty());
    }

    @Test
    void truncatesLongText() {
        String text = "a".repeat(600);
        String clean = LearningContentValidator.clean(text, 500, false);
        assertEquals(500, clean.length());
        assertTrue(clean.endsWith("…"));
    }

    @Test
    void summaryCoverageIsReportedHonestly() throws Exception {
        SummaryResult result = LearningContentValidator.summary(json("""
                {"success": true, "summary": "## Tóm tắt\\nNội dung", "model": "qwen",
                 "coverage": {"pagesTotal": 120, "pagesCovered": 130, "sections": 12, "ocrPages": 4}}"""));
        assertEquals(120, result.pagesTotal());
        assertEquals(120, result.pagesCovered(), "Không báo phủ quá số trang");
        assertFalse(result.truncated());
        SummaryResult partial = LearningContentValidator.summary(json("""
                {"summary": "Một phần", "coverage": {"pagesTotal": 300, "pagesCovered": 200}}"""));
        assertTrue(partial.truncated(), "Chưa phủ hết trang thì đánh dấu chưa đầy đủ");
        assertNull(partial.model());
        assertThrows(AiException.class, () -> LearningContentValidator.summary(json("{\"summary\": \"  \"}")));
    }
}
