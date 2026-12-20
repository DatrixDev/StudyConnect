package com.studyconnect.server.service.learning;

import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.dto.QuizQuestionDTO;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.model.dao.LearningStore.Answer;
import com.studyconnect.server.model.dao.LearningStore.Attempt;
import com.studyconnect.server.model.dao.LearningStore.Question;
import com.studyconnect.server.model.dao.LearningStore.Quiz;

import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Đề trắc nghiệm của người dùng và chấm điểm ở Server.
 *
 * <p>Đáp án đúng và lời giải không bao giờ gửi cho Client trước khi được phép: chế độ kiểm tra chỉ sau khi nộp bài;
 * chế độ luyện tập chỉ với câu đã trả lời (câu đã trả lời không đổi được nữa). Điểm chính thức do Server tính khi nộp,
 * câu chưa trả lời tính là sai.
 */
public final class QuizService {
    private final LearningStore store;
    private final LearningGenerator generator;
    private final Clock clock;

    public QuizService(LearningStore store, LearningGenerator generator, Clock clock) {
        this.store = store;
        this.generator = generator;
        this.clock = clock;
    }

    public List<QuizDTO> list(long userId, LearningCommandDTO command) throws SQLException {
        int[] page = LearningService.page(command);
        List<Quiz> quizzes = store.quizzes(userId, page[0], page[1]);
        Map<Long, LearningStore.QuizScore> scores = store.quizScores(userId, quizzes.stream().map(Quiz::id).toList());
        List<QuizDTO> result = new ArrayList<>();
        for (Quiz quiz : quizzes) result.add(toDto(quiz, scores.get(quiz.id()), null));
        return result;
    }

    /** Chi tiết đề kèm câu hỏi (không có đáp án). */
    public QuizDTO get(long userId, long quizId) throws SQLException {
        Quiz quiz = requireOwned(userId, quizId);
        Map<Long, LearningStore.QuizScore> scores = store.quizScores(userId, List.of(quizId));
        List<QuizQuestionDTO> questions = new ArrayList<>();
        for (Question question : store.questions(quizId)) questions.add(toDto(question, false));
        return toDto(quiz, scores.get(quizId), questions);
    }

    public QuizDTO rename(long userId, long quizId, String title) throws SQLException {
        String clean = LearningService.requiredTitle(title);
        requireOwned(userId, quizId);
        if (!store.renameQuiz(quizId, userId, clean)) throw new NoSuchElementException("Không tìm thấy đề trắc nghiệm");
        return get(userId, quizId);
    }

    public void delete(long userId, long quizId) throws SQLException {
        Quiz quiz = requireOwned(userId, quizId);
        if (LearningStore.PENDING.equals(quiz.status()) && generator != null) generator.cancelJob(quiz.jobId());
        if (!store.deleteQuiz(quizId, userId)) throw new NoSuchElementException("Không tìm thấy đề trắc nghiệm");
    }

    // ------------------------------------------------------------------ làm bài

    /** Bắt đầu làm bài; nếu còn lần làm chưa nộp của đề này thì tiếp tục lần đó. */
    public QuizAttemptDTO start(long userId, long quizId, String requestedMode) throws SQLException {
        Quiz quiz = requireOwned(userId, quizId);
        if (!LearningStore.READY.equals(quiz.status()) || quiz.questionCount() <= 0) {
            throw new IllegalStateException("Đề trắc nghiệm chưa sẵn sàng");
        }
        String mode = requestedMode == null || requestedMode.isBlank()
                ? LearningCommandDTO.QUIZ_EXAM : requestedMode.trim().toUpperCase(Locale.ROOT);
        if (!LearningCommandDTO.QUIZ_EXAM.equals(mode) && !LearningCommandDTO.QUIZ_PRACTICE.equals(mode)) {
            throw new IllegalArgumentException("Chế độ làm bài không hợp lệ");
        }
        Attempt attempt = store.openAttempt(quizId, userId).orElse(null);
        if (attempt == null) attempt = store.createAttempt(quizId, userId, mode, quiz.questionCount());
        return view(attempt);
    }

    public QuizAttemptDTO answer(long userId, long attemptId, Long questionId, Integer selectedIndex)
            throws SQLException {
        if (questionId == null || questionId <= 0) throw new IllegalArgumentException("Mã câu hỏi không hợp lệ");
        if (selectedIndex == null) throw new IllegalArgumentException("Hãy chọn một đáp án");
        Attempt attempt = requireAttempt(userId, attemptId);
        if (!LearningStore.ATTEMPT_IN_PROGRESS.equals(attempt.status())) throw new IllegalStateException("Bài đã nộp");
        Question question = store.questions(attempt.quizId()).stream()
                .filter(found -> found.id() == questionId).findFirst()
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy câu hỏi trong đề này"));
        if (selectedIndex < 0 || selectedIndex >= question.options().size()) {
            throw new IllegalArgumentException("Đáp án không hợp lệ");
        }
        boolean practice = LearningCommandDTO.QUIZ_PRACTICE.equals(attempt.mode());
        boolean saved = store.saveAnswer(attemptId, questionId, selectedIndex, selectedIndex == question.correctIndex(),
                !practice);
        if (!saved) {
            throw new IllegalStateException(practice ? "Câu này đã được trả lời trong chế độ luyện tập" : "Bài đã nộp");
        }
        return view(store.findAttempt(attemptId).orElseThrow());
    }

    public QuizAttemptDTO submit(long userId, long attemptId) throws SQLException {
        Attempt attempt = requireAttempt(userId, attemptId);
        if (!LearningStore.ATTEMPT_IN_PROGRESS.equals(attempt.status())) throw new IllegalStateException("Bài đã nộp");
        List<Question> questions = store.questions(attempt.quizId());
        Map<Long, Question> byId = new HashMap<>();
        for (Question question : questions) byId.put(question.id(), question);
        int score = 0;
        for (Answer answer : store.answers(attemptId)) {
            Question question = byId.get(answer.questionId());
            // Chấm lại theo đáp án đang lưu, không tin cờ đúng/sai đã ghi trước đó.
            if (question != null && answer.selectedIndex() == question.correctIndex()) score++;
        }
        long now = clock.millis();
        int duration = (int) Math.min(Integer.MAX_VALUE, Math.max(0, (now - attempt.startedAt()) / 1000));
        if (!store.submitAttempt(attemptId, score, duration, now)) throw new IllegalStateException("Bài đã nộp");
        return view(store.findAttempt(attemptId).orElseThrow());
    }

    public QuizAttemptDTO attempt(long userId, long attemptId) throws SQLException {
        return view(requireAttempt(userId, attemptId));
    }

    public List<QuizAttemptDTO> attempts(long userId, LearningCommandDTO command) throws SQLException {
        int[] page = LearningService.page(command);
        Long quizId = command == null ? null : command.getId();
        if (quizId != null) requireOwned(userId, quizId);
        List<QuizAttemptDTO> result = new ArrayList<>();
        for (Attempt attempt : store.attempts(userId, quizId, page[0], page[1])) result.add(summary(attempt));
        return result;
    }

    /** Lần làm bài kèm câu hỏi; đáp án chỉ có ở câu được phép xem. */
    QuizAttemptDTO view(Attempt attempt) throws SQLException {
        QuizAttemptDTO dto = summary(attempt);
        boolean submitted = LearningStore.ATTEMPT_SUBMITTED.equals(attempt.status());
        boolean practice = LearningCommandDTO.QUIZ_PRACTICE.equals(attempt.mode());
        Map<Long, Answer> answers = new HashMap<>();
        for (Answer answer : store.answers(attempt.id())) answers.put(answer.questionId(), answer);
        List<QuizQuestionDTO> questions = new ArrayList<>();
        List<QuizAttemptDTO.Answer> answerDtos = new ArrayList<>();
        for (Question question : store.questions(attempt.quizId())) {
            Answer answer = answers.get(question.id());
            boolean reveal = submitted || (practice && answer != null);
            questions.add(toDto(question, reveal));
            if (answer != null) {
                answerDtos.add(new QuizAttemptDTO.Answer(question.id(), answer.selectedIndex(),
                        reveal ? answer.selectedIndex() == question.correctIndex() : null));
            }
        }
        dto.setQuestions(questions);
        dto.setAnswers(answerDtos);
        return dto;
    }

    private static QuizAttemptDTO summary(Attempt attempt) {
        QuizAttemptDTO dto = new QuizAttemptDTO();
        dto.setId(attempt.id());
        dto.setQuizId(attempt.quizId());
        dto.setQuizTitle(attempt.quizTitle());
        dto.setMode(attempt.mode());
        dto.setStatus(attempt.status());
        dto.setStartedAt(attempt.startedAt());
        dto.setSubmittedAt(attempt.submittedAt());
        dto.setScore(LearningStore.ATTEMPT_SUBMITTED.equals(attempt.status()) ? attempt.score() : null);
        dto.setTotal(attempt.total());
        dto.setDurationSeconds(attempt.durationSeconds());
        return dto;
    }

    private Attempt requireAttempt(long userId, long attemptId) throws SQLException {
        if (attemptId <= 0) throw new IllegalArgumentException("Mã lần làm bài không hợp lệ");
        return store.findAttempt(attemptId).filter(found -> found.userId() == userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy lần làm bài"));
    }

    private Quiz requireOwned(long userId, long quizId) throws SQLException {
        if (quizId <= 0) throw new IllegalArgumentException("Mã đề trắc nghiệm không hợp lệ");
        return store.findQuiz(quizId).filter(found -> found.userId() == userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy đề trắc nghiệm"));
    }

    static QuizQuestionDTO toDto(Question question, boolean reveal) {
        QuizQuestionDTO dto = new QuizQuestionDTO();
        dto.setId(question.id());
        dto.setPosition(question.position());
        dto.setQuestion(question.question());
        dto.setOptions(new ArrayList<>(question.options()));
        dto.setDifficulty(question.difficulty());
        dto.setSourcePage(question.sourcePage());
        if (reveal) {
            dto.setCorrectIndex(question.correctIndex());
            dto.setExplanation(question.explanation());
        }
        return dto;
    }

    static QuizDTO toDto(Quiz quiz, LearningStore.QuizScore score, List<QuizQuestionDTO> questions) {
        QuizDTO dto = new QuizDTO();
        dto.setId(quiz.id());
        dto.setTitle(quiz.title());
        if (quiz.sourceType() != null) {
            dto.setSource(new LearningSourceDTO(quiz.sourceType(), quiz.sourceId(), quiz.sourceName()));
        }
        dto.setTopic(quiz.topic());
        dto.setScope(quiz.scope());
        dto.setDifficulty(quiz.difficulty());
        dto.setLanguage(quiz.language());
        dto.setRequestedCount(quiz.requestedCount());
        dto.setQuestionCount(quiz.questionCount());
        dto.setStatus(quiz.status());
        dto.setModel(quiz.model());
        dto.setErrorMessage(quiz.errorMessage());
        dto.setJobId(quiz.jobId());
        dto.setJobStatus(quiz.jobStatus());
        dto.setCreatedAt(quiz.createdAt());
        if (score != null) {
            dto.setAttempts(score.attempts());
            dto.setBestPercent(score.bestPercent());
            dto.setLastPercent(score.lastPercent());
            dto.setOpenAttemptId(score.openAttemptId());
        }
        if (questions != null) dto.setQuestions(questions);
        return dto;
    }
}
