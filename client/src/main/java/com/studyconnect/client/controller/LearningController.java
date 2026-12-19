package com.studyconnect.client.controller;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.DocumentClientService;
import com.studyconnect.client.service.LearningClientService;
import com.studyconnect.client.service.NexoraClientService;
import com.studyconnect.client.view.document.DocumentLibraryPanel;
import com.studyconnect.client.view.document.DocumentPreviewDialog;
import com.studyconnect.client.view.learning.LearningPage;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import java.awt.Window;
import java.io.File;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Trang Học tập: gọi Server ở luồng nền rồi cập nhật panel; nhận sự kiện LEARNING_UPDATED khi Nexora tạo xong
 * bản tóm tắt / đề / bộ thẻ. Kết quả của yêu cầu cũ (người dùng đã mở mục khác) bị bỏ qua.
 */
public class LearningController implements LearningPage.Actions, AutoCloseable {
    static final int PAGE_SIZE = 50;
    private static final int SEMANTIC_RETRIES = 3;

    private final Window owner;
    private final LearningPage page;
    private final LearningClientService service;
    private final DocumentClientService documents;
    private final NexoraClientService nexora;
    private final TCPClient tcpClient;
    private final Consumer<ServerEvent<String>> listener;
    private final Timer semanticRetry;
    private volatile boolean closed;
    private int summaryGeneration;
    private int quizGeneration;
    private int deckGeneration;
    private int semanticAttempts;

    public LearningController(Window owner, LearningPage page, LearningClientService service,
                              DocumentClientService documents, NexoraClientService nexora, TCPClient tcpClient) {
        this.owner = owner;
        this.page = page;
        this.service = service;
        this.documents = documents;
        this.nexora = nexora;
        this.tcpClient = tcpClient;
        semanticRetry = new Timer(15_000, event -> {
            if (!closed && page.getSelectedTab() == LearningPage.TAB_RECOMMEND) loadRecommendations(false);
        });
        semanticRetry.setRepeats(false);
        listener = event -> {
            LearningEventDTO dto;
            try {
                dto = event == null || event.getData() == null ? null
                        : JsonUtils.fromJson(event.getData(), LearningEventDTO.class);
            } catch (RuntimeException exception) {
                return;
            }
            if (dto == null) return;
            SwingUtilities.invokeLater(() -> onEvent(dto));
        };
        tcpClient.addServerEventListener(ServerEventType.LEARNING_UPDATED, listener);
    }

    /** Server có tính năng học tập: gắn thao tác cho trang. */
    public boolean start() {
        if (!service.isAvailable()) return false;
        page.setActions(this);
        return true;
    }

    /** Gọi mỗi lần mở trang Học tập. */
    public void onPageShown() {
        if (closed || !service.isAvailable()) return;
        loadStatus();
        tabShown(page.getSelectedTab());
    }

    void loadStatus() {
        background(service::status, response -> {
            if (ok(response) && response.getData() != null) page.showStatus(response.getData());
        }, error -> { });
    }

    @Override
    public void tabShown(int tab) {
        switch (tab) {
            case LearningPage.TAB_SUMMARY -> loadSummaries();
            case LearningPage.TAB_QUIZ -> loadQuizzes();
            case LearningPage.TAB_FLASHCARD -> loadDecks();
            case LearningPage.TAB_RECOMMEND -> loadRecommendations();
            case LearningPage.TAB_STATS -> loadStats();
            default -> { }
        }
    }

    // ------------------------------------------------------------------ sự kiện

    void onEvent(LearningEventDTO event) {
        if (closed) return;
        if (LearningCommandDTO.KIND_RECOMMENDATION.equals(event.getKind())) {
            // Phần tìm theo nội dung tương tự đã xong ở Server: tải lại nếu người dùng đang xem tab Gợi ý.
            semanticRetry.stop();
            if (page.getSelectedTab() == LearningPage.TAB_RECOMMEND) loadRecommendations(false);
            return;
        }
        boolean finished = AiJobEventDTO.COMPLETED.equals(event.getStatus()) || AiJobEventDTO.FAILED.equals(event.getStatus())
                || AiJobEventDTO.CANCELLED.equals(event.getStatus());
        String what = switch (event.getKind() == null ? "" : event.getKind()) {
            case LearningCommandDTO.KIND_SUMMARY -> "bản tóm tắt";
            case LearningCommandDTO.KIND_QUIZ -> "đề trắc nghiệm";
            case LearningCommandDTO.KIND_FLASHCARD -> "bộ thẻ ghi nhớ";
            default -> null;
        };
        if (what == null) return;
        if (AiJobEventDTO.COMPLETED.equals(event.getStatus())) page.showNotice("Nexora đã tạo xong " + what + ".", false);
        else if (AiJobEventDTO.FAILED.equals(event.getStatus())) {
            page.showNotice(event.getMessage() == null ? "Nexora không tạo được " + what + "." : event.getMessage(), true);
        }
        switch (event.getKind()) {
            case LearningCommandDTO.KIND_SUMMARY -> {
                loadSummaries();
                Long current = page.summaries().currentId();
                if (current != null && current == event.getId()) openSummary(event.getId());
            }
            case LearningCommandDTO.KIND_QUIZ -> {
                loadQuizzes();
                Long current = page.quizzes().currentId();
                if (current != null && current == event.getId() && page.quizzes().activeAttemptId() == null) {
                    openQuiz(event.getId());
                }
            }
            default -> {
                loadDecks();
                Long current = page.flashcards().currentId();
                if (current != null && current == event.getId() && !page.flashcards().studying()) openDeck(event.getId());
            }
        }
        if (finished) loadStatus();
    }

    // ------------------------------------------------------------------ tạo nội dung

    @Override
    public void generate(String kind, LearningCommandDTO command, File upload) {
        page.showNotice(upload == null ? "Đang gửi yêu cầu cho Nexora..." : "Đang tải tệp lên...", false);
        background(() -> {
            if (upload != null) command.setSourceId(service.upload(upload, 0));
            return switch (kind) {
                case LearningCommandDTO.KIND_SUMMARY -> service.summarize(command);
                case LearningCommandDTO.KIND_QUIZ -> service.generateQuiz(command);
                default -> service.generateFlashcards(command);
            };
        }, response -> {
            if (!ok(response) || response.getData() == null) {
                page.showNotice(message(response, "Nexora không nhận yêu cầu."), true);
                return;
            }
            LearningEventDTO event = response.getData();
            boolean failed = AiJobEventDTO.FAILED.equals(event.getStatus());
            page.showNotice(failed ? (event.getMessage() == null ? "Nexora đang quá tải, hãy thử lại sau." : event.getMessage())
                    : "Nexora đã nhận yêu cầu. Kết quả sẽ tự cập nhật khi xong.", failed);
            switch (kind) {
                case LearningCommandDTO.KIND_SUMMARY -> {
                    page.summaries().summaryCreated(event.getId());
                    loadSummaries();
                    openSummary(event.getId());
                }
                case LearningCommandDTO.KIND_QUIZ -> {
                    loadQuizzes();
                    openQuiz(event.getId());
                }
                default -> {
                    loadDecks();
                    openDeck(event.getId());
                }
            }
            loadStatus();
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void cancel(String kind, long id) {
        background(() -> service.cancel(kind, id), response -> {
            if (!ok(response)) {
                page.showNotice(message(response, "Không hủy được yêu cầu."), true);
                return;
            }
            page.showNotice("Đã hủy yêu cầu.", false);
            onEvent(response.getData() == null ? new LearningEventDTO(kind, id, null, AiJobEventDTO.CANCELLED, null)
                    : response.getData());
        }, error -> page.showNotice(error, true));
    }

    // ------------------------------------------------------------------ tóm tắt

    private void loadSummaries() {
        int generation = ++summaryGeneration;
        page.summaries().showLoading();
        background(() -> service.summaries(0, PAGE_SIZE), response -> {
            if (generation != summaryGeneration) return;
            if (ok(response)) page.summaries().setSummaries(response.getData());
            else page.summaries().showError(message(response, "Không tải được bản tóm tắt."));
        }, page.summaries()::showError);
    }

    @Override
    public void openSummary(long id) {
        background(() -> service.summary(id), response -> {
            if (ok(response) && response.getData() != null) page.summaries().showSummary(response.getData());
            else {
                page.showNotice(message(response, "Không mở được bản tóm tắt."), true);
                loadSummaries();
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void deleteSummary(long id) {
        background(() -> service.deleteSummary(id), response -> {
            if (ok(response)) {
                page.summaries().summaryRemoved(id);
                page.showNotice("Đã xóa bản tóm tắt.", false);
            } else {
                page.showNotice(message(response, "Không xóa được bản tóm tắt."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    // ------------------------------------------------------------------ trắc nghiệm

    private void loadQuizzes() {
        int generation = ++quizGeneration;
        page.quizzes().showLoading();
        background(() -> service.quizzes(0, PAGE_SIZE), response -> {
            if (generation != quizGeneration) return;
            if (ok(response)) page.quizzes().setQuizzes(response.getData());
            else page.quizzes().showError(message(response, "Không tải được đề trắc nghiệm."));
        }, page.quizzes()::showError);
    }

    @Override
    public void openQuiz(long id) {
        background(() -> {
            Response<QuizDTO> quiz = service.quiz(id);
            Response<List<QuizAttemptDTO>> attempts = ok(quiz) ? service.attempts(id, 0, PAGE_SIZE) : null;
            return new QuizDetail(quiz, attempts);
        }, detail -> {
            if (ok(detail.quiz()) && detail.quiz().getData() != null) {
                page.quizzes().showQuiz(detail.quiz().getData(),
                        detail.attempts() != null && ok(detail.attempts()) ? detail.attempts().getData() : List.of());
            } else {
                page.showNotice(message(detail.quiz(), "Không mở được đề."), true);
                loadQuizzes();
            }
        }, error -> page.showNotice(error, true));
    }

    private record QuizDetail(Response<QuizDTO> quiz, Response<List<QuizAttemptDTO>> attempts) {
    }

    @Override
    public void renameQuiz(long id, String title) {
        background(() -> service.renameQuiz(id, title), response -> {
            if (ok(response)) {
                loadQuizzes();
                openQuiz(id);
            } else {
                page.showNotice(message(response, "Không đổi được tên đề."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void deleteQuiz(long id) {
        background(() -> service.deleteQuiz(id), response -> {
            if (ok(response)) {
                page.quizzes().quizRemoved(id);
                page.showNotice("Đã xóa đề.", false);
            } else {
                page.showNotice(message(response, "Không xóa được đề."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void startQuiz(long quizId, String mode) {
        background(() -> service.startAttempt(quizId, mode), response -> {
            if (ok(response) && response.getData() != null) page.quizzes().showAttempt(response.getData());
            else page.showNotice(message(response, "Không bắt đầu được bài làm."), true);
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void answer(long attemptId, long questionId, int selectedIndex) {
        background(() -> service.answer(attemptId, questionId, selectedIndex), response -> {
            if (ok(response) && response.getData() != null) page.quizzes().showAttempt(response.getData());
            else page.quizzes().attemptFailed(message(response, "Không lưu được câu trả lời."));
        }, page.quizzes()::attemptFailed);
    }

    @Override
    public void submit(long attemptId) {
        background(() -> service.submit(attemptId), response -> {
            if (ok(response) && response.getData() != null) {
                page.quizzes().showAttempt(response.getData());
                loadQuizzes();
            } else {
                page.quizzes().attemptFailed(message(response, "Không nộp được bài."));
            }
        }, page.quizzes()::attemptFailed);
    }

    @Override
    public void openAttempt(long attemptId) {
        background(() -> service.attempt(attemptId), response -> {
            if (ok(response) && response.getData() != null) page.quizzes().showAttempt(response.getData());
            else page.showNotice(message(response, "Không mở được bài làm."), true);
        }, error -> page.showNotice(error, true));
    }

    // ------------------------------------------------------------------ thẻ ghi nhớ

    private void loadDecks() {
        int generation = ++deckGeneration;
        page.flashcards().showLoading();
        background(() -> service.decks(0, PAGE_SIZE), response -> {
            if (generation != deckGeneration) return;
            if (ok(response)) page.flashcards().setDecks(response.getData());
            else page.flashcards().showError(message(response, "Không tải được bộ thẻ."));
        }, page.flashcards()::showError);
    }

    @Override
    public void openDeck(long id) {
        background(() -> service.deck(id), response -> {
            if (ok(response) && response.getData() != null) page.flashcards().showDeck(response.getData());
            else {
                page.showNotice(message(response, "Không mở được bộ thẻ."), true);
                loadDecks();
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void createDeck(LearningCommandDTO command) {
        background(() -> service.createDeck(command), response -> {
            if (ok(response) && response.getData() != null) {
                FlashcardDeckDTO deck = response.getData();
                page.flashcards().showDeck(deck);
                loadDecks();
                page.showNotice("Đã tạo bộ thẻ. Bấm \"Thêm thẻ\" để thêm nội dung.", false);
            } else {
                page.showNotice(message(response, "Không tạo được bộ thẻ."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void renameDeck(long id, String title) {
        background(() -> service.renameDeck(id, title), response -> {
            if (ok(response)) {
                loadDecks();
                openDeck(id);
            } else {
                page.showNotice(message(response, "Không đổi được tên bộ thẻ."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void deleteDeck(long id) {
        background(() -> service.deleteDeck(id), response -> {
            if (ok(response)) {
                page.flashcards().deckRemoved(id);
                page.showNotice("Đã xóa bộ thẻ.", false);
            } else {
                page.showNotice(message(response, "Không xóa được bộ thẻ."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void saveCard(LearningCommandDTO command) {
        background(() -> service.saveCard(command), response -> {
            if (ok(response) && response.getData() != null) {
                page.showNotice("Đã lưu thẻ.", false);
                openDeck(response.getData().getDeckId());
                loadDecks();
            } else {
                page.showNotice(message(response, "Không lưu được thẻ."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void deleteCard(long deckId, long cardId) {
        background(() -> service.deleteCard(cardId), response -> {
            if (ok(response)) {
                page.flashcards().cardRemoved(cardId);
                openDeck(deckId);
                loadDecks();
            } else {
                page.showNotice(message(response, "Không xóa được thẻ."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    @Override
    public void review(long cardId, String result) {
        background(() -> service.review(cardId, result), response -> {
            if (ok(response) && response.getData() != null) page.flashcards().cardReviewed(response.getData());
            else page.flashcards().reviewFailed(message(response, "Không ghi được kết quả ôn tập."));
        }, page.flashcards()::reviewFailed);
    }

    // ------------------------------------------------------------------ gợi ý & thống kê

    @Override
    public void loadRecommendations() {
        semanticAttempts = 0;
        loadRecommendations(true);
    }

    private void loadRecommendations(boolean showLoading) {
        if (showLoading) page.recommendations().showLoading();
        background(service::recommendations, response -> {
            if (!ok(response) || response.getData() == null) {
                page.recommendations().showError(message(response, "Không tải được gợi ý."));
                return;
            }
            RecommendationDTO value = response.getData();
            page.recommendations().setRecommendations(value);
            // Phần tìm theo nội dung chạy nền trên Server: tải lại vài lần trong lúc chờ, không lặp vô hạn.
            if (RecommendationDTO.SEMANTIC_PENDING.equals(value.getSemanticState()) && semanticAttempts++ < SEMANTIC_RETRIES) {
                semanticRetry.restart();
            }
        }, page.recommendations()::showError);
    }

    @Override
    public void savePreferences(boolean useHistory, String interests) {
        background(() -> service.updatePreferences(useHistory, interests), response -> {
            if (ok(response)) {
                if (response.getData() != null) page.recommendations().setPreferences(response.getData());
                page.showNotice("Đã lưu tùy chọn gợi ý.", false);
                loadRecommendations();
            } else {
                page.showNotice(message(response, "Không lưu được tùy chọn."), true);
            }
        }, error -> page.showNotice(error, true));
    }

    private void loadStats() {
        page.stats().showLoading();
        background(service::stats, response -> {
            if (ok(response) && response.getData() != null) page.stats().setStats(response.getData());
            else page.stats().showError(message(response, "Không tải được thống kê."));
        }, page.stats()::showError);
    }

    @Override
    public void previewDocument(long documentId) {
        if (documents == null) return;
        background(() -> documents.get(documentId), response -> {
            if (!ok(response) || response.getData() == null) {
                page.showNotice(message(response, "Tài liệu không còn tồn tại hoặc bạn không còn quyền xem."), true);
                return;
            }
            DocumentDTO document = response.getData();
            if (!document.isPreviewable()) {
                page.showNotice(DocumentLibraryPanel.previewNoteText(document), false);
                return;
            }
            page.showNotice("Đang tải bản xem trước...", false);
            background(() -> new PreviewResponse(documents.preview(documentId)), preview -> {
                try {
                    DocumentPreviewDialog.open(owner, document, preview.value().mode(), preview.value().data());
                } catch (IllegalArgumentException exception) {
                    page.showNotice(exception.getMessage(), true);
                }
            }, error -> page.showNotice("Không thể xem trước: " + error, true));
        }, error -> page.showNotice(error, true));
    }

    private record PreviewResponse(FileTransferClient.Preview value) {
    }

    @Override
    public void searchDocuments(String query, Consumer<List<DocumentDTO>> target) {
        if (documents == null || !documents.isAvailable()) {
            target.accept(List.of());
            return;
        }
        DocumentCommandDTO command = DocumentCommandDTO.search(DocumentCommandDTO.SCOPE_ALL, 0,
                query == null || query.isBlank() ? null : query, null, null, 0, 30);
        background(() -> documents.search(command), response -> target.accept(ok(response) ? response.getData() : List.of()),
                error -> target.accept(List.of()));
    }

    @Override
    public void loadConversations(Consumer<List<AiConversationDTO>> target) {
        if (nexora == null || !nexora.isAvailable()) {
            target.accept(List.of());
            return;
        }
        background(() -> nexora.list(null, 0, PAGE_SIZE), response -> target.accept(ok(response) ? response.getData() : List.of()),
                error -> target.accept(List.of()));
    }

    // ------------------------------------------------------------------ nội bộ

    static boolean ok(Response<?> response) {
        return response != null && response.isSuccess();
    }

    static String message(Response<?> response, String fallback) {
        return response == null || response.getMessage() == null || response.getMessage().isBlank()
                ? fallback : response.getMessage();
    }

    private <T> void background(Callable<T> call, Consumer<T> onResult, Consumer<String> onError) {
        if (closed) return;
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return call.call();
            }

            @Override
            protected void done() {
                if (closed) return;
                try {
                    T result = get();
                    if (result == null) onError.accept("Server không phản hồi.");
                    else onResult.accept(result);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    onError.accept(cause instanceof IllegalArgumentException
                            ? cause.getMessage() : "Không thể kết nối Server: " + cause.getMessage());
                }
            }
        }.execute();
    }

    @Override
    public void close() {
        closed = true;
        semanticRetry.stop();
        tcpClient.removeServerEventListener(ServerEventType.LEARNING_UPDATED, listener);
    }
}
