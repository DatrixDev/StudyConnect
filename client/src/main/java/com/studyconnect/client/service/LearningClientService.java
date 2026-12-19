package com.studyconnect.client.service;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.AiSummaryDTO;
import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.dto.LearningStatsDTO;
import com.studyconnect.common.dto.LearningStatusDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Gọi các lệnh học tập với Nexora AI (giao thức v3, Giai đoạn 5): tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu,
 * thống kê. Chấm điểm, lịch ôn tập và kiểm tra quyền đều do Server làm; Client chỉ gửi lựa chọn và hiển thị kết quả.
 */
public class LearningClientService {
    private final TCPClient tcpClient;
    private final FileTransferClient fileClient;
    private final String authToken;

    public LearningClientService(TCPClient tcpClient, FileTransferClient fileClient, String authToken) {
        if (tcpClient == null || fileClient == null) throw new IllegalArgumentException("Thiếu kết nối tới Server");
        if (authToken == null || authToken.isBlank()) throw new IllegalArgumentException("Token đăng nhập không hợp lệ");
        this.tcpClient = tcpClient;
        this.fileClient = fileClient;
        this.authToken = authToken;
    }

    /** Server có tính năng học tập (giao thức v3 và database đã chạy V14). */
    public boolean isAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_AI_LEARNING);
    }

    public Response<LearningStatusDTO> status() throws IOException {
        return convert(send(ActionType.LEARNING_STATUS, null), LearningStatusDTO.class);
    }

    public Response<LearningStatsDTO> stats() throws IOException {
        return convert(send(ActionType.LEARNING_STATS, null), LearningStatsDTO.class);
    }

    public Response<LearningEventDTO> cancel(String kind, long id) throws IOException {
        LearningCommandDTO command = byId(id);
        command.setKind(kind);
        return convert(send(ActionType.LEARNING_CANCEL, command), LearningEventDTO.class);
    }

    /** Tải tệp lên làm nguồn riêng cho AI (nguồn ai_attachment), trả về mã tệp. */
    public long upload(File file, long maxBytes) throws IOException {
        return fileClient.uploadAiAttachment(file, authToken, maxBytes);
    }

    // ------------------------------------------------------------------ tạo nội dung

    public Response<LearningEventDTO> summarize(LearningCommandDTO command) throws IOException {
        return convert(send(ActionType.SUMMARY_CREATE, command), LearningEventDTO.class);
    }

    public Response<LearningEventDTO> generateQuiz(LearningCommandDTO command) throws IOException {
        return convert(send(ActionType.QUIZ_GENERATE, command), LearningEventDTO.class);
    }

    public Response<LearningEventDTO> generateFlashcards(LearningCommandDTO command) throws IOException {
        return convert(send(ActionType.FLASHCARD_GENERATE, command), LearningEventDTO.class);
    }

    // ------------------------------------------------------------------ tóm tắt

    public Response<List<AiSummaryDTO>> summaries(int offset, int limit) throws IOException {
        return list(ActionType.SUMMARY_LIST, page(offset, limit), AiSummaryDTO[].class);
    }

    public Response<AiSummaryDTO> summary(long id) throws IOException {
        return convert(send(ActionType.SUMMARY_GET, byId(id)), AiSummaryDTO.class);
    }

    public Response<Void> deleteSummary(long id) throws IOException {
        return copy(send(ActionType.SUMMARY_DELETE, byId(id)), null);
    }

    // ------------------------------------------------------------------ trắc nghiệm

    public Response<List<QuizDTO>> quizzes(int offset, int limit) throws IOException {
        return list(ActionType.QUIZ_LIST, page(offset, limit), QuizDTO[].class);
    }

    public Response<QuizDTO> quiz(long id) throws IOException {
        return convert(send(ActionType.QUIZ_GET, byId(id)), QuizDTO.class);
    }

    public Response<QuizDTO> renameQuiz(long id, String title) throws IOException {
        LearningCommandDTO command = byId(id);
        command.setTitle(title);
        return convert(send(ActionType.QUIZ_RENAME, command), QuizDTO.class);
    }

    public Response<Void> deleteQuiz(long id) throws IOException {
        return copy(send(ActionType.QUIZ_DELETE, byId(id)), null);
    }

    /** Bắt đầu (hoặc tiếp tục lần đang làm dở) với chế độ PRACTICE/EXAM. */
    public Response<QuizAttemptDTO> startAttempt(long quizId, String mode) throws IOException {
        LearningCommandDTO command = byId(quizId);
        command.setQuizMode(mode);
        return convert(send(ActionType.QUIZ_ATTEMPT_START, command), QuizAttemptDTO.class);
    }

    public Response<QuizAttemptDTO> answer(long attemptId, long questionId, int selectedIndex) throws IOException {
        LearningCommandDTO command = byId(attemptId);
        command.setQuestionId(questionId);
        command.setSelectedIndex(selectedIndex);
        return convert(send(ActionType.QUIZ_ATTEMPT_ANSWER, command), QuizAttemptDTO.class);
    }

    public Response<QuizAttemptDTO> submit(long attemptId) throws IOException {
        return convert(send(ActionType.QUIZ_ATTEMPT_SUBMIT, byId(attemptId)), QuizAttemptDTO.class);
    }

    public Response<QuizAttemptDTO> attempt(long attemptId) throws IOException {
        return convert(send(ActionType.QUIZ_ATTEMPT_GET, byId(attemptId)), QuizAttemptDTO.class);
    }

    /** Lịch sử làm bài; quizId null = mọi đề. */
    public Response<List<QuizAttemptDTO>> attempts(Long quizId, int offset, int limit) throws IOException {
        LearningCommandDTO command = page(offset, limit);
        command.setId(quizId);
        return list(ActionType.QUIZ_ATTEMPT_LIST, command, QuizAttemptDTO[].class);
    }

    // ------------------------------------------------------------------ thẻ ghi nhớ

    public Response<List<FlashcardDeckDTO>> decks(int offset, int limit) throws IOException {
        return list(ActionType.FLASHCARD_DECK_LIST, page(offset, limit), FlashcardDeckDTO[].class);
    }

    public Response<FlashcardDeckDTO> deck(long id) throws IOException {
        return convert(send(ActionType.FLASHCARD_DECK_GET, byId(id)), FlashcardDeckDTO.class);
    }

    public Response<FlashcardDeckDTO> createDeck(LearningCommandDTO command) throws IOException {
        return convert(send(ActionType.FLASHCARD_DECK_CREATE, command), FlashcardDeckDTO.class);
    }

    public Response<FlashcardDeckDTO> renameDeck(long id, String title) throws IOException {
        LearningCommandDTO command = byId(id);
        command.setTitle(title);
        return convert(send(ActionType.FLASHCARD_DECK_RENAME, command), FlashcardDeckDTO.class);
    }

    public Response<Void> deleteDeck(long id) throws IOException {
        return copy(send(ActionType.FLASHCARD_DECK_DELETE, byId(id)), null);
    }

    /** Thêm thẻ (id = bộ thẻ) hoặc sửa thẻ (cardId). */
    public Response<FlashcardDTO> saveCard(LearningCommandDTO command) throws IOException {
        return convert(send(ActionType.FLASHCARD_CARD_SAVE, command), FlashcardDTO.class);
    }

    public Response<Void> deleteCard(long cardId) throws IOException {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setCardId(cardId);
        return copy(send(ActionType.FLASHCARD_CARD_DELETE, command), null);
    }

    /** Ghi kết quả ôn một thẻ (REMEMBERED/FORGOT); Server tính lịch ôn tiếp theo. */
    public Response<FlashcardDTO> review(long cardId, String result) throws IOException {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setCardId(cardId);
        command.setResult(result);
        return convert(send(ActionType.FLASHCARD_REVIEW, command), FlashcardDTO.class);
    }

    // ------------------------------------------------------------------ gợi ý

    public Response<RecommendationDTO> recommendations() throws IOException {
        return convert(send(ActionType.RECOMMENDATION_LIST, null), RecommendationDTO.class);
    }

    public Response<LearningCommandDTO> preferences() throws IOException {
        return convert(send(ActionType.LEARNING_PREFERENCES_GET, null), LearningCommandDTO.class);
    }

    public Response<LearningCommandDTO> updatePreferences(boolean useHistory, String interests) throws IOException {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setUseHistory(useHistory);
        command.setInterests(interests == null ? "" : interests.trim());
        return convert(send(ActionType.LEARNING_PREFERENCES_UPDATE, command), LearningCommandDTO.class);
    }

    // ------------------------------------------------------------------ nội bộ

    private static LearningCommandDTO byId(long id) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setId(id);
        return command;
    }

    private static LearningCommandDTO page(int offset, int limit) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setOffset(Math.max(0, offset));
        command.setLimit(Math.max(1, Math.min(LearningCommandDTO.MAX_PAGE_SIZE, limit)));
        return command;
    }

    private <T> Response<List<T>> list(ActionType action, Object payload, Class<T[]> type) throws IOException {
        Response<String> raw = send(action, payload);
        List<T> data = new ArrayList<>();
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            T[] values = JsonUtils.fromJson(raw.getData(), type);
            if (values != null) data.addAll(Arrays.asList(values));
        }
        return copy(raw, data);
    }

    private Response<String> send(ActionType action, Object payload) throws IOException {
        Request<String> request = new Request<>(action, authToken, payload == null ? "" : JsonUtils.toJson(payload));
        return tcpClient.sendRequest(request);
    }

    private <T> Response<T> convert(Response<String> raw, Class<T> type) {
        T data = null;
        if (raw != null && raw.isSuccess() && hasData(raw)) data = JsonUtils.fromJson(raw.getData(), type);
        return copy(raw, data);
    }

    private static <T> Response<T> copy(Response<String> raw, T data) {
        if (raw == null) return new Response<>(null, null, "Server không trả về phản hồi", data);
        Response<T> response = new Response<>(raw.getRequestId(), raw.getStatusCode(), raw.getMessage(), data);
        response.setTimestamp(raw.getTimestamp());
        return response;
    }

    private static boolean hasData(Response<String> response) {
        return response.getData() != null && !response.getData().isBlank() && !"null".equals(response.getData());
    }
}
