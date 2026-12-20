package com.studyconnect.server.model.dao;

import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;





public interface LearningStore {
    String PENDING = "PENDING";
    String READY = "READY";
    String FAILED = "FAILED";
    String CANCELLED = "CANCELLED";

    String ATTEMPT_IN_PROGRESS = "IN_PROGRESS";
    String ATTEMPT_SUBMITTED = "SUBMITTED";

    String ACTIVITY_REVIEW = "REVIEW";
    String ACTIVITY_QUIZ = "QUIZ";

    record Summary(long id, long userId, String sourceType, long sourceId, String sourceName, String mode,
                   String language, String status, String content, Integer pagesTotal, Integer pagesCovered,
                   Integer sections, Integer ocrPages, boolean truncated, String model, String errorMessage,
                   Long jobId, String jobStatus, long createdAt, Long completedAt) {
    }

    record SummaryResult(String content, Integer pagesTotal, Integer pagesCovered, Integer sections,
                         Integer ocrPages, boolean truncated, String model) {
    }

    record NewQuiz(long userId, String title, String sourceType, Long sourceId, String sourceName, String topic,
                   String scope, Integer pageFrom, Integer pageTo, String difficulty, String language,
                   int requestedCount) {
    }

    record Quiz(long id, long userId, String title, String sourceType, Long sourceId, String sourceName,
                String topic, String scope, Integer pageFrom, Integer pageTo, String difficulty, String language,
                int requestedCount, int questionCount, String status, String model, String errorMessage, Long jobId,
                String jobStatus, long createdAt) {
    }

    record NewQuestion(String question, List<String> options, int correctIndex, String explanation,
                       String difficulty, Integer sourcePage) {
    }

    record Question(long id, long quizId, int position, String question, List<String> options, int correctIndex,
                    String explanation, String difficulty, Integer sourcePage) {
    }

    record Attempt(long id, long quizId, String quizTitle, long userId, String mode, String status, Integer score,
                   int total, long startedAt, Long submittedAt, Integer durationSeconds) {
    }

    record Answer(long questionId, int selectedIndex, boolean correct) {
    }


    record QuizScore(int attempts, Integer bestPercent, Integer lastPercent, Long openAttemptId) {
    }

    record NewDeck(long userId, String title, String kind, String sourceType, Long sourceId, String sourceName,
                   String topic, String language, String status) {
    }

    record Deck(long id, long userId, String title, String kind, String sourceType, Long sourceId,
                String sourceName, String topic, String language, String status, int cardCount, int dueCount,
                int newCount, int masteredCount, String model, String errorMessage, Long jobId, String jobStatus,
                long createdAt, long updatedAt) {
    }

    record NewCard(String front, String back, String topic, String difficulty, Integer sourcePage) {
    }

    record Progress(int streak, int intervalDays, long dueAt, String lastResult, int reviewCount, int lapseCount,
                    long lastReviewedAt) {
    }


    record Card(long id, long deckId, int position, String front, String back, String topic, String difficulty,
                Integer sourcePage, Progress progress) {
    }

    record Preferences(boolean useHistory, String interests) {
        public static final Preferences DEFAULT = new Preferences(false, null);
    }


    record Activity(long at, String kind, boolean positive) {
    }

    record Totals(int summaries, int quizzes, int attempts, Integer averagePercent, Integer bestPercent, int decks,
                  int cards, int masteredCards, int dueCards) {
    }



    Summary createSummary(long userId, String sourceType, long sourceId, String sourceName, String mode,
                          String language) throws SQLException;

    void setSummaryJob(long id, long jobId) throws SQLException;


    boolean completeSummary(long id, String status, SummaryResult result, String errorMessage) throws SQLException;

    Optional<Summary> findSummary(long id) throws SQLException;


    List<Summary> summaries(long userId, int offset, int limit) throws SQLException;

    boolean deleteSummary(long id, long userId) throws SQLException;



    Quiz createQuiz(NewQuiz quiz) throws SQLException;

    void setQuizJob(long id, long jobId) throws SQLException;


    boolean completeQuiz(long id, String status, String model, String errorMessage, List<NewQuestion> questions)
            throws SQLException;

    Optional<Quiz> findQuiz(long id) throws SQLException;

    List<Quiz> quizzes(long userId, int offset, int limit) throws SQLException;

    boolean renameQuiz(long id, long userId, String title) throws SQLException;

    boolean deleteQuiz(long id, long userId) throws SQLException;

    List<Question> questions(long quizId) throws SQLException;

    Map<Long, QuizScore> quizScores(long userId, Collection<Long> quizIds) throws SQLException;

    Attempt createAttempt(long quizId, long userId, String mode, int total) throws SQLException;

    Optional<Attempt> findAttempt(long id) throws SQLException;

    Optional<Attempt> openAttempt(long quizId, long userId) throws SQLException;

    List<Answer> answers(long attemptId) throws SQLException;





    boolean saveAnswer(long attemptId, long questionId, int selectedIndex, boolean correct, boolean allowChange)
            throws SQLException;


    boolean submitAttempt(long attemptId, int score, int durationSeconds, long submittedAt) throws SQLException;


    List<Attempt> attempts(long userId, Long quizId, int offset, int limit) throws SQLException;



    Deck createDeck(NewDeck deck) throws SQLException;

    void setDeckJob(long id, long jobId) throws SQLException;

    boolean completeDeck(long id, String status, String model, String errorMessage, List<NewCard> cards)
            throws SQLException;


    Optional<Deck> findDeck(long id, long now, int masteredIntervalDays) throws SQLException;

    List<Deck> decks(long userId, long now, int masteredIntervalDays, int offset, int limit) throws SQLException;

    boolean renameDeck(long id, long userId, String title) throws SQLException;

    boolean deleteDeck(long id, long userId) throws SQLException;

    List<Card> cards(long deckId, long userId) throws SQLException;

    Optional<Card> findCard(long cardId, long userId) throws SQLException;

    int countCards(long deckId) throws SQLException;

    Card addCard(long deckId, NewCard card, long userId) throws SQLException;

    boolean updateCard(long cardId, NewCard card) throws SQLException;

    boolean deleteCard(long cardId) throws SQLException;


    void recordReview(long cardId, long userId, Progress progress, String result) throws SQLException;



    Preferences preferences(long userId) throws SQLException;

    void savePreferences(long userId, Preferences preferences) throws SQLException;

    Totals totals(long userId, long now, int masteredIntervalDays) throws SQLException;

    List<Activity> activitySince(long userId, long sinceMillis) throws SQLException;


    List<String> recentTopics(long userId, int limit) throws SQLException;


    List<Long> recentDocuments(long userId, int limit) throws SQLException;


    int failPending(String message, long createdBeforeMillis) throws SQLException;
}
