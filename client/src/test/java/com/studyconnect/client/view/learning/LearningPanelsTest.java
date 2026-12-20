package com.studyconnect.client.view.learning;

import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiSummaryDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.LearningStatsDTO;
import com.studyconnect.common.dto.LearningStatusDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.dto.QuizQuestionDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.common.ui.StateView;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.studyconnect.client.view.StateViews.shown;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class LearningPanelsTest {
    /** Ghi lại các thao tác panel gửi cho controller. */
    static final class Recorder implements LearningPage.Actions {
        final List<String> calls = new ArrayList<>();
        List<DocumentDTO> documents = List.of();
        List<AiConversationDTO> conversations = List.of();

        @Override public void tabShown(int tab) { calls.add("tab:" + tab); }
        @Override public void generate(String kind, LearningCommandDTO command, File upload) { calls.add("generate:" + kind); }
        @Override public void cancel(String kind, long id) { calls.add("cancel:" + kind + ":" + id); }
        @Override public void openSummary(long id) { calls.add("openSummary:" + id); }
        @Override public void deleteSummary(long id) { calls.add("deleteSummary:" + id); }
        @Override public void openQuiz(long id) { calls.add("openQuiz:" + id); }
        @Override public void renameQuiz(long id, String title) { calls.add("renameQuiz:" + id); }
        @Override public void deleteQuiz(long id) { calls.add("deleteQuiz:" + id); }
        @Override public void startQuiz(long quizId, String mode) { calls.add("start:" + quizId + ":" + mode); }
        @Override public void answer(long attemptId, long questionId, int selectedIndex) {
            calls.add("answer:" + attemptId + ":" + questionId + ":" + selectedIndex);
        }
        @Override public void submit(long attemptId) { calls.add("submit:" + attemptId); }
        @Override public void openAttempt(long attemptId) { calls.add("openAttempt:" + attemptId); }
        @Override public void openDeck(long id) { calls.add("openDeck:" + id); }
        @Override public void createDeck(LearningCommandDTO command) { calls.add("createDeck"); }
        @Override public void renameDeck(long id, String title) { calls.add("renameDeck:" + id); }
        @Override public void deleteDeck(long id) { calls.add("deleteDeck:" + id); }
        @Override public void saveCard(LearningCommandDTO command) { calls.add("saveCard"); }
        @Override public void deleteCard(long deckId, long cardId) { calls.add("deleteCard:" + cardId); }
        @Override public void review(long cardId, String result) { calls.add("review:" + cardId + ":" + result); }
        @Override public void loadRecommendations() { calls.add("recommend"); }
        @Override public void savePreferences(boolean useHistory, String interests) {
            calls.add("preferences:" + useHistory + ":" + interests);
        }
        @Override public void previewDocument(long documentId) { calls.add("preview:" + documentId); }
        @Override public void searchDocuments(String query, Consumer<List<DocumentDTO>> target) {
            calls.add("search:" + query);
            target.accept(documents);
        }
        @Override public void loadConversations(Consumer<List<AiConversationDTO>> target) {
            calls.add("conversations");
            target.accept(conversations);
        }
    }

    private static LearningPage page(Recorder recorder) {
        LearningPage page = new LearningPage();
        page.setActions(recorder);
        LearningStatusDTO status = new LearningStatusDTO();
        status.setSummaryAvailable(true);
        status.setQuizAvailable(true);
        status.setFlashcardAvailable(false);
        status.setDailyLimit(50);
        status.setUsedToday(3);
        page.showStatus(status);
        return page;
    }

    // ------------------------------------------------------------------ trang & tóm tắt

    @Test
    void pageShowsQuotaAndDisablesUnconfiguredGenerators() {
        Recorder recorder = new Recorder();
        LearningPage page = page(recorder);
        assertTrue(page.quotaText().contains("3/50"), page.quotaText());
        assertTrue(page.summaries().createEnabled());
        page.selectTab(LearningPage.TAB_STATS);
        assertTrue(recorder.calls.contains("tab:" + LearningPage.TAB_STATS));
        page.openGenerator(LearningCommandDTO.KIND_FLASHCARD, null);
        assertTrue(page.noticeText().contains("chưa được cấu hình"), "Không mở hộp thoại cho tính năng chưa cấu hình");
        assertEquals(LearningPage.TAB_FLASHCARD, page.getSelectedTab());
    }

    private static AiSummaryDTO summary(long id, String status) {
        AiSummaryDTO summary = new AiSummaryDTO();
        summary.setId(id);
        summary.setSource(new LearningSourceDTO(LearningCommandDTO.SOURCE_DOCUMENT, 5L, "Cấu trúc dữ liệu"));
        summary.setMode(LearningCommandDTO.SUMMARY_DETAILED);
        summary.setLanguage("vi");
        summary.setStatus(status);
        summary.setCreatedAt(1_800_000_000_000L);
        return summary;
    }

    @Test
    void summaryShowsHonestCoverageAndOcrWarning() {
        Recorder recorder = new Recorder();
        LearningPage page = page(recorder);
        SummaryPanel panel = page.summaries();
        AiSummaryDTO ready = summary(1, AiSummaryDTO.READY);
        ready.setContent("## Ý chính\n- Ngăn xếp: LIFO");
        ready.setPagesTotal(120);
        ready.setPagesCovered(96);
        ready.setSections(24);
        ready.setOcrPages(3);
        ready.setTruncated(true);
        AiSummaryDTO pending = summary(2, AiSummaryDTO.PENDING);
        panel.setSummaries(List.of(ready, pending));
        assertEquals(2, panel.rows().size());
        assertTrue(panel.rows().get(1).contains("Đang chờ"), panel.rows().get(1));

        panel.showSummary(ready);
        assertEquals("Đã đọc 96/120 trang • 24 phần • 3 trang đọc bằng OCR", panel.coverageLabel());
        assertTrue(panel.warningLabel().contains("chỉ dựa trên phần đã đọc"));
        assertTrue(panel.warningLabel().contains("OCR"));
        assertFalse(panel.cancelVisible());

        AiSummaryDTO complete = summary(3, AiSummaryDTO.READY);
        complete.setContent("Ngắn");
        complete.setPagesTotal(4);
        complete.setPagesCovered(4);
        complete.setSections(1);
        assertEquals("Đã đọc 4/4 trang", SummaryPanel.coverageText(complete));
        assertEquals("", SummaryPanel.warningText(complete));

        panel.showSummary(pending);
        assertTrue(panel.cancelVisible());
        panel.summaryRemoved(2);
        assertEquals(1, panel.rows().size());
        panel.setSummaries(List.of());
        StateView empty = shown(panel);
        assertEquals(StateView.Kind.EMPTY, empty.kind());
        assertTrue(empty.titleText().contains("Chưa có bản tóm tắt"));
        assertTrue(empty.detailText().contains("tải tệp lên"));
    }

    @Test
    void learningListsShareStateViewAndRetryReloadsTheTab() {
        Recorder recorder = new Recorder();
        LearningPage page = page(recorder);

        page.summaries().showLoading();
        assertEquals(StateView.Kind.LOADING, shown(page.summaries()).kind());
        page.summaries().showError("Mất kết nối");
        StateView error = shown(page.summaries());
        assertEquals(StateView.Kind.ERROR, error.kind());
        assertEquals("Mất kết nối", error.detailText());
        error.actionButton().doClick();
        assertEquals("tab:" + LearningPage.TAB_SUMMARY, recorder.calls.get(recorder.calls.size() - 1));

        page.quizzes().showError("Mất kết nối");
        shown(page.quizzes()).actionButton().doClick();
        assertEquals("tab:" + LearningPage.TAB_QUIZ, recorder.calls.get(recorder.calls.size() - 1));
        page.quizzes().setQuizzes(List.of());
        assertEquals("Chưa có đề nào.", shown(page.quizzes()).titleText());

        page.flashcards().showError("Mất kết nối");
        shown(page.flashcards()).actionButton().doClick();
        assertEquals("tab:" + LearningPage.TAB_FLASHCARD, recorder.calls.get(recorder.calls.size() - 1));
        page.flashcards().setDecks(List.of());
        assertEquals("Chưa có bộ thẻ nào.", shown(page.flashcards()).titleText());

        page.recommendations().showError("Mất kết nối");
        shown(page.recommendations()).actionButton().doClick();
        assertEquals("recommend", recorder.calls.get(recorder.calls.size() - 1), "Thử lại dùng thao tác Làm mới");
        page.recommendations().setRecommendations(new RecommendationDTO());
        assertEquals(StateView.Kind.EMPTY, shown(page.recommendations()).kind());
        assertEquals("Chưa có gợi ý phù hợp.", shown(page.recommendations()).titleText());

        page.stats().showError("Mất kết nối");
        shown(page.stats()).actionButton().doClick();
        assertEquals("tab:" + LearningPage.TAB_STATS, recorder.calls.get(recorder.calls.size() - 1));

        AiSummaryDTO ready = summary(1, AiSummaryDTO.READY);
        page.summaries().setSummaries(List.of(ready));
        page.summaries().showError("Lỗi tạm thời");
        assertNull(shown(page.summaries()), "Đã có danh sách thì giữ nguyên, chỉ báo lỗi ở thông báo");
        assertTrue(page.noticeText().contains("Lỗi tạm thời"));
    }

    // ------------------------------------------------------------------ trắc nghiệm

    private static QuizQuestionDTO question(long id, String text, Integer correct) {
        QuizQuestionDTO question = new QuizQuestionDTO();
        question.setId(id);
        question.setQuestion(text);
        question.setOptions(List.of("LIFO", "FIFO", "Ngẫu nhiên", "Ưu tiên"));
        question.setDifficulty(LearningCommandDTO.DIFFICULTY_EASY);
        question.setCorrectIndex(correct);
        question.setExplanation(correct == null ? null : "Vào sau ra trước");
        return question;
    }

    private static QuizAttemptDTO attempt(String mode, String status, Integer firstCorrect, Integer selected) {
        QuizAttemptDTO attempt = new QuizAttemptDTO();
        attempt.setId(70);
        attempt.setQuizId(9);
        attempt.setQuizTitle("Trắc nghiệm: CTDL");
        attempt.setMode(mode);
        attempt.setStatus(status);
        attempt.setStartedAt(1_800_000_000_000L);
        attempt.setTotal(2);
        attempt.setQuestions(List.of(question(1, "Stack hoạt động theo nguyên tắc nào?", firstCorrect),
                question(2, "Queue hoạt động theo nguyên tắc nào?", firstCorrect == null ? null : 1)));
        List<QuizAttemptDTO.Answer> answers = new ArrayList<>();
        if (selected != null) {
            answers.add(new QuizAttemptDTO.Answer(1, selected, firstCorrect == null ? null : selected.equals(firstCorrect)));
        }
        attempt.setAnswers(answers);
        return attempt;
    }

    @Test
    void examHidesAnswersUntilSubmitAndSendsChoicesToServer() {
        Recorder recorder = new Recorder();
        QuizPanel panel = page(recorder).quizzes();
        QuizAttemptDTO exam = attempt(LearningCommandDTO.QUIZ_EXAM, QuizAttemptDTO.IN_PROGRESS, null, null);
        panel.showAttempt(exam);
        QuizPlayer player = panel.player();
        assertEquals(0, player.currentIndex());
        assertEquals("Đã trả lời 0/2", player.progressText());
        assertEquals(4, player.optionButtons().size());
        assertTrue(player.optionButtons().get(0).isEnabled());
        player.optionButtons().get(1).doClick();
        assertTrue(recorder.calls.contains("answer:70:1:1"));
        assertFalse(player.optionButtons().get(0).isEnabled(), "Khóa lựa chọn trong lúc chờ Server");

        QuizAttemptDTO saved = attempt(LearningCommandDTO.QUIZ_EXAM, QuizAttemptDTO.IN_PROGRESS, null, 1);
        panel.showAttempt(saved);
        assertEquals(0, player.currentIndex(), "Giữ câu đang xem khi cập nhật cùng lần làm bài");
        assertEquals("Đã trả lời 1/2", player.progressText());
        assertTrue(player.optionButtons().get(2).isEnabled(), "Chế độ kiểm tra được đổi đáp án trước khi nộp");
        assertTrue(player.feedbackText().contains("Đã lưu lựa chọn"));
        assertFalse(player.feedbackText().contains("Đáp án đúng"), "Không lộ đáp án trước khi nộp");

        panel.attemptFailed("Mất kết nối");
        assertTrue(player.optionButtons().get(0).isEnabled());
    }

    @Test
    void practiceRevealsServerAnswerAndResultListsMistakes() {
        Recorder recorder = new Recorder();
        QuizPanel panel = page(recorder).quizzes();
        QuizAttemptDTO practice = attempt(LearningCommandDTO.QUIZ_PRACTICE, QuizAttemptDTO.IN_PROGRESS, 0, 1);
        panel.showAttempt(practice);
        QuizPlayer player = panel.player();
        player.goTo(0);
        assertTrue(player.feedbackText().contains("Chưa đúng. Đáp án đúng là A."), player.feedbackText());
        assertTrue(player.feedbackText().contains("Vào sau ra trước"));
        assertFalse(player.optionButtons().get(0).isEnabled(), "Luyện tập không đổi được câu đã trả lời");

        QuizAttemptDTO submitted = attempt(LearningCommandDTO.QUIZ_EXAM, QuizAttemptDTO.SUBMITTED, 0, 0);
        submitted.setScore(1);
        submitted.setSubmittedAt(1_800_000_090_000L);
        submitted.setDurationSeconds(90);
        panel.showAttempt(submitted);
        assertEquals("1/2 (50%)", player.scoreText());
        assertEquals(2, player.reviewCount());
        player.showWrongOnly(true);
        assertEquals(1, player.reviewCount(), "Chỉ còn câu sai / chưa trả lời");
        assertEquals("1 phút 30 giây", QuizPlayer.duration(90));
    }

    @Test
    void quizDetailOffersResumeAndShowsHistory() {
        Recorder recorder = new Recorder();
        QuizPanel panel = page(recorder).quizzes();
        QuizDTO quiz = new QuizDTO();
        quiz.setId(9);
        quiz.setTitle("Trắc nghiệm: CTDL");
        quiz.setStatus(LearningUi.READY);
        quiz.setDifficulty(LearningCommandDTO.DIFFICULTY_MEDIUM);
        quiz.setLanguage("vi");
        quiz.setRequestedCount(10);
        quiz.setQuestionCount(8);
        quiz.setAttempts(1);
        quiz.setBestPercent(75);
        panel.setQuizzes(List.of(quiz));
        assertEquals(List.of("Trắc nghiệm: CTDL — 8 câu — cao nhất 75%"), panel.rows());
        QuizAttemptDTO done = attempt(LearningCommandDTO.QUIZ_EXAM, QuizAttemptDTO.SUBMITTED, 0, 0);
        done.setScore(6);
        done.setTotal(8);
        done.setSubmittedAt(1_800_000_100_000L);
        panel.showQuiz(quiz, List.of(done));
        assertTrue(panel.stateText().contains("8 câu hỏi (yêu cầu 10"), panel.stateText());
        assertTrue(panel.startVisible());
        assertFalse(panel.resumeVisible());
        assertTrue(panel.historyRows().get(0).contains("6/8 (75%)"), panel.historyRows().get(0));

        quiz.setOpenAttemptId(71L);
        panel.showQuiz(quiz, List.of());
        assertTrue(panel.resumeVisible());
        assertFalse(panel.startVisible());

        QuizDTO pending = new QuizDTO();
        pending.setId(10);
        pending.setTitle("Đang tạo");
        pending.setStatus(LearningUi.PENDING);
        panel.showQuiz(pending, List.of());
        assertTrue(panel.stateText().contains("đang soạn đề"));
        assertFalse(panel.startVisible());
    }

    // ------------------------------------------------------------------ thẻ ghi nhớ

    private static FlashcardDTO card(long id, String front, Long dueAt, String last, int reviews) {
        FlashcardDTO card = new FlashcardDTO();
        card.setId(id);
        card.setDeckId(3);
        card.setFront(front);
        card.setBack("Mặt sau " + id);
        card.setDueAt(dueAt);
        card.setLastResult(last);
        card.setReviewCount(reviews);
        return card;
    }

    private static FlashcardDeckDTO deck(long now) {
        FlashcardDeckDTO deck = new FlashcardDeckDTO();
        deck.setId(3);
        deck.setTitle("Từ vựng môi trường");
        deck.setKind(LearningCommandDTO.CARDS_VOCABULARY);
        deck.setStatus(LearningUi.READY);
        deck.setLanguage("vi");
        deck.setCards(new ArrayList<>(List.of(
                card(1, "pollution", null, null, 0),
                card(2, "recycle", now - 1000, LearningCommandDTO.REVIEW_FORGOT, 2),
                card(3, "habitat", now + 5L * 24 * 60 * 60 * 1000, LearningCommandDTO.REVIEW_REMEMBERED, 3))));
        deck.setCardCount(3);
        deck.setDueCount(2);
        deck.setNewCount(1);
        return deck;
    }

    @Test
    void studySessionFlipsRatesAndRepeatsForgottenCards() {
        long now = System.currentTimeMillis();
        Recorder recorder = new Recorder();
        FlashcardPanel panel = page(recorder).flashcards();
        FlashcardDeckDTO deck = deck(now);
        assertEquals(2, FlashcardStudy.select(deck, FlashcardStudy.MODE_DUE, now).size());
        assertEquals(1, FlashcardStudy.select(deck, FlashcardStudy.MODE_FORGOT, now).size());
        assertEquals(3, FlashcardStudy.select(deck, FlashcardStudy.MODE_ALL, now).size());

        panel.setDecks(List.of(deck));
        panel.showDeck(deck);
        assertTrue(panel.stateText().contains("Có 2 thẻ cần ôn"));
        assertEquals("pollution — Thẻ mới", panel.cardRows().get(0));
        assertEquals("habitat — Ôn lại sau 5 ngày", panel.cardRows().get(2));

        panel.study(FlashcardStudy.MODE_DUE);
        FlashcardStudy study = panel.study();
        assertTrue(panel.studying());
        assertEquals("pollution", study.faceText());
        assertFalse(study.rateEnabled(), "Phải lật thẻ trước khi tự đánh giá");
        study.rateCard(LearningCommandDTO.REVIEW_REMEMBERED);
        assertTrue(recorder.calls.stream().noneMatch(call -> call.startsWith("review:")));
        study.flipCard();
        assertEquals("Mặt sau 1", study.faceText());
        study.rateCard(LearningCommandDTO.REVIEW_REMEMBERED);
        assertTrue(recorder.calls.contains("review:1:REMEMBERED"));
        assertFalse(study.rateEnabled(), "Chờ Server ghi kết quả");
        panel.cardReviewed(card(1, "pollution", now + 86_400_000L, LearningCommandDTO.REVIEW_REMEMBERED, 1));
        assertEquals("recycle", study.faceText());
        study.flipCard();
        study.rateCard(LearningCommandDTO.REVIEW_FORGOT);
        panel.reviewFailed("Mất kết nối");
        assertTrue(study.rateEnabled(), "Lỗi mạng: giữ thẻ để thử lại");
        study.rateCard(LearningCommandDTO.REVIEW_FORGOT);
        panel.cardReviewed(card(2, "recycle", now + 600_000L, LearningCommandDTO.REVIEW_FORGOT, 3));
        assertFalse(panel.studying());
        assertTrue(study.summaryText().contains("Đã ôn 2 thẻ"), study.summaryText());
        assertTrue(study.summaryText().contains("Đã nhớ 1 • Chưa nhớ 1"), study.summaryText());
    }

    @Test
    void cardAndDeckInputIsCheckedBeforeSending() {
        assertNull(FlashcardPanel.cardError("Định lý Pytago", "$a^2+b^2=c^2$", ""));
        assertNotNull(FlashcardPanel.cardError(" ", "x", null));
        assertNotNull(FlashcardPanel.cardError("x".repeat(LearningCommandDTO.MAX_FRONT_LENGTH + 1), "y", null));
        assertNotNull(FlashcardPanel.cardError("x", "y".repeat(LearningCommandDTO.MAX_BACK_LENGTH + 1), null));
        assertNull(FlashcardPanel.deckError("Từ vựng", null));
        assertNotNull(FlashcardPanel.deckError("  ", null));
        assertNotNull(FlashcardPanel.deckError("x".repeat(LearningCommandDTO.MAX_TITLE_LENGTH + 1), null));
        FlashcardDTO fresh = card(1, "a", null, null, 0);
        assertEquals("Thẻ mới", FlashcardPanel.schedule(fresh, 0));
        FlashcardDTO due = card(2, "b", 1000L, LearningCommandDTO.REVIEW_FORGOT, 1);
        assertEquals("Đến hạn ôn", FlashcardPanel.schedule(due, 2000));
        assertEquals("Ôn lại hôm nay", FlashcardPanel.schedule(due, 0));
    }

    // ------------------------------------------------------------------ gợi ý & thống kê

    @Test
    void recommendationsExplainReasonsAndPrivacyChoice() {
        Recorder recorder = new Recorder();
        LearningPage page = page(recorder);
        RecommendationPanel panel = page.recommendations();
        RecommendationDTO value = new RecommendationDTO();
        RecommendationDTO.Item item = new RecommendationDTO.Item();
        item.setDocumentId(12);
        item.setTitle("Giáo trình Java");
        item.setReasonText("Cùng môn Lập trình bạn hay xem");
        value.setItems(List.of(item));
        value.setSemanticState(RecommendationDTO.SEMANTIC_OFF);
        value.setInterests("Java");
        value.setUseHistory(false);
        panel.setRecommendations(value);
        assertEquals(List.of("Giáo trình Java — Cùng môn Lập trình bạn hay xem"), panel.rows());
        assertFalse(panel.historyChecked(), "Mặc định không dùng lịch sử nếu người dùng chưa bật");
        assertTrue(panel.semanticLabel().contains("mức độ được tải"), panel.semanticLabel());
        value.setSemanticState(RecommendationDTO.SEMANTIC_PENDING);
        assertTrue(RecommendationPanel.semanticText(value).contains("Đang tìm thêm"));

        panel.setInterests("Java, mạng máy tính", true);
        panel.save();
        assertTrue(recorder.calls.contains("preferences:true:Java, mạng máy tính"));
        panel.setInterests("x".repeat(LearningCommandDTO.MAX_INTERESTS_LENGTH + 1), false);
        panel.save();
        assertTrue(page.noticeText().contains("tối đa"));
    }

    @Test
    void statsShowServerNumbersWithoutInventingData() {
        LearningStatsPanel panel = new LearningStatsPanel();
        assertEquals(StateView.Kind.EMPTY, shown(panel).kind());
        assertTrue(shown(panel).titleText().contains("Chưa tải"));
        panel.showLoading();
        assertEquals(StateView.Kind.LOADING, shown(panel).kind());
        panel.showError(null);
        assertEquals(StateView.Kind.ERROR, shown(panel).kind());
        assertEquals("Không tải được thống kê.", shown(panel).detailText());
        assertFalse(shown(panel).actionButton().isVisible(), "Ngoài trang Học tập thì không có thao tác tải lại");
        LearningStatsDTO stats = new LearningStatsDTO();
        stats.setActiveDaysStreak(4);
        stats.setReviewsLast7Days(25);
        stats.setAccuracyLast7Days(80);
        stats.setQuizzes(2);
        stats.setQuizAttempts(3);
        stats.setAveragePercent(null);
        List<LearningStatsDTO.Day> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LearningStatsDTO.Day day = new LearningStatsDTO.Day();
            day.setLabel(i == 6 ? "Hôm nay" : "T" + (i + 2));
            day.setReviews(i == 6 ? 25 : 0);
            day.setRemembered(i == 6 ? 20 : 0);
            days.add(day);
        }
        stats.setDays(days);
        panel.setStats(stats);
        assertNull(shown(panel), "Có số liệu thì ẩn khung trạng thái");
        List<String> values = panel.tileValues();
        assertEquals("4", values.get(0));
        assertEquals("80%", values.get(2));
        assertEquals("--", values.get(6), "Chưa nộp bài nào thì không hiện điểm trung bình giả");
        assertEquals(3, panel.chart().series().size());
        assertEquals("Hôm nay", panel.chart().labels().get(6));

        for (LearningStatsDTO.Day day : days) {
            day.setReviews(0);
            day.setRemembered(0);
        }
        panel.setStats(stats);
        assertTrue(panel.chart().series().isEmpty(), "Không có hoạt động thì biểu đồ trống");
    }

    // ------------------------------------------------------------------ hộp thoại tạo nội dung

    @Test
    void generatorBuildsCommandsForEachSource() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Cần màn hình để tạo JDialog");
        Recorder recorder = new Recorder();
        DocumentDTO document = new DocumentDTO();
        document.setId(5);
        document.setTitle("Cấu trúc dữ liệu");
        document.setStatus(DocumentDTO.ACTIVE);
        recorder.documents = List.of(document);
        AiConversationDTO conversation = new AiConversationDTO();
        conversation.setId(4);
        conversation.setTitle("Ôn tập đồ thị");
        recorder.conversations = List.of(conversation);

        LearningGenerateDialog summary = new LearningGenerateDialog(null, LearningCommandDTO.KIND_SUMMARY, null, recorder, null);
        assertEquals(List.of(LearningGenerateDialog.SOURCE_LIBRARY, LearningGenerateDialog.SOURCE_FILE), summary.sources(),
                "Tóm tắt chỉ nhận tài liệu hoặc tệp");
        assertThrows(IllegalArgumentException.class, summary::build, "Chưa chọn tài liệu");
        assertTrue(recorder.calls.contains("search:"));
        summary.dispose();

        LearningGenerateDialog preset = new LearningGenerateDialog(null, LearningCommandDTO.KIND_SUMMARY,
                new LearningSourceDTO(LearningCommandDTO.SOURCE_DOCUMENT, 5L, "Cấu trúc dữ liệu"), recorder, null);
        preset.setMode(LearningCommandDTO.SUMMARY_FORMULAS);
        LearningCommandDTO command = preset.build().command();
        assertEquals(LearningCommandDTO.SOURCE_DOCUMENT, command.getSourceType());
        assertEquals(5L, command.getSourceId());
        assertEquals(LearningCommandDTO.SUMMARY_FORMULAS, command.getMode());
        assertEquals("vi", command.getLanguage());
        preset.dispose();

        LearningGenerateDialog quiz = new LearningGenerateDialog(null, LearningCommandDTO.KIND_QUIZ, null, recorder, null);
        quiz.selectSource(LearningGenerateDialog.SOURCE_TOPIC);
        assertThrows(IllegalArgumentException.class, quiz::build, "Thiếu chủ đề");
        quiz.setTopic("Đệ quy");
        quiz.setCount(12);
        LearningCommandDTO topic = quiz.build().command();
        assertEquals("Đệ quy", topic.getTopic());
        assertNull(topic.getSourceType());
        assertEquals(12, topic.getCount());
        assertEquals(LearningCommandDTO.DIFFICULTY_MEDIUM, topic.getDifficulty());
        assertNull(topic.getPageFrom(), "Chủ đề không có khoảng trang");
        quiz.selectSource(LearningGenerateDialog.SOURCE_FILE);
        assertThrows(IllegalArgumentException.class, quiz::build, "Chưa chọn tệp");
        quiz.selectSource(LearningGenerateDialog.SOURCE_LIBRARY);
        quiz.dispose();

        LearningGenerateDialog cards = new LearningGenerateDialog(null, LearningCommandDTO.KIND_FLASHCARD,
                new LearningSourceDTO(LearningCommandDTO.SOURCE_CONVERSATION, 4L, "Ôn tập đồ thị"), recorder, null);
        LearningCommandDTO chat = cards.build().command();
        assertEquals(LearningCommandDTO.SOURCE_CONVERSATION, chat.getSourceType());
        assertEquals(4L, chat.getSourceId());
        assertEquals(LearningCommandDTO.DIFFICULTY_MIXED, chat.getDifficulty());
        assertNull(chat.getCardKind(), "Loại thẻ tự động theo nguồn");
        cards.selectSource(LearningGenerateDialog.SOURCE_LIBRARY);
        cards.setPages(5, 2);
        assertThrows(IllegalArgumentException.class, cards::build);
        cards.dispose();
    }
}
