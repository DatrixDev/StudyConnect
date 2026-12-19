package com.studyconnect.server.model.dao;

import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.database.DatabaseTime;
import com.studyconnect.server.model.database.SchemaFeatures;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Nội dung học tập trong MySQL (các bảng của V14). */
public class LearningDAO implements LearningStore {
    private static final String SUMMARY_COLUMNS = "SELECT s.id, s.user_id, s.source_type, s.source_id, s.source_name,"
            + " s.mode, s.language, s.status, %s AS content, s.pages_total, s.pages_covered, s.sections, s.ocr_pages,"
            + " s.truncated, s.model, s.error_message, s.job_id, j.status AS job_status, s.created_at, s.completed_at"
            + " FROM ai_summaries s LEFT JOIN ai_jobs j ON j.id = s.job_id";
    private static final String QUIZ_COLUMNS = "SELECT q.id, q.user_id, q.title, q.source_type, q.source_id,"
            + " q.source_name, q.topic, q.scope, q.page_from, q.page_to, q.difficulty, q.language, q.requested_count,"
            + " q.question_count, q.status, q.model, q.error_message, q.job_id, j.status AS job_status, q.created_at"
            + " FROM quiz_sets q LEFT JOIN ai_jobs j ON j.id = q.job_id";
    private static final String ATTEMPT_COLUMNS = "SELECT a.id, a.quiz_id, q.title, a.user_id, a.mode, a.status,"
            + " a.score, a.total, a.started_at, a.submitted_at, a.duration_seconds FROM quiz_attempts a"
            + " JOIN quiz_sets q ON q.id = a.quiz_id";
    private static final String DECK_COLUMNS = "SELECT d.id, d.user_id, d.title, d.kind, d.source_type, d.source_id,"
            + " d.source_name, d.topic, d.language, d.status, d.model, d.error_message, d.job_id, j.status AS job_status,"
            + " d.created_at, d.updated_at,"
            + " (SELECT COUNT(*) FROM flashcards c WHERE c.deck_id = d.id) AS card_count,"
            + " (SELECT COUNT(*) FROM flashcards c JOIN flashcard_progress p ON p.card_id = c.id AND p.user_id = d.user_id"
            + "   WHERE c.deck_id = d.id AND p.due_at <= ?) AS due_count,"
            + " (SELECT COUNT(*) FROM flashcards c LEFT JOIN flashcard_progress p ON p.card_id = c.id AND p.user_id = d.user_id"
            + "   WHERE c.deck_id = d.id AND p.card_id IS NULL) AS new_count,"
            + " (SELECT COUNT(*) FROM flashcards c JOIN flashcard_progress p ON p.card_id = c.id AND p.user_id = d.user_id"
            + "   WHERE c.deck_id = d.id AND p.interval_days >= ?) AS mastered_count"
            + " FROM flashcard_decks d LEFT JOIN ai_jobs j ON j.id = d.job_id";
    private static final String CARD_COLUMNS = "SELECT c.id, c.deck_id, c.position, c.front, c.back, c.topic,"
            + " c.difficulty, c.source_page, p.streak, p.interval_days, p.due_at, p.last_result, p.review_count,"
            + " p.lapse_count, p.last_reviewed_at FROM flashcards c JOIN flashcard_decks d ON d.id = c.deck_id"
            + " LEFT JOIN flashcard_progress p ON p.card_id = c.id AND p.user_id = ?";

    // ------------------------------------------------------------------ tóm tắt

    @Override
    public Summary createSummary(long userId, String sourceType, long sourceId, String sourceName, String mode,
                                 String language) throws SQLException {
        String sql = "INSERT INTO ai_summaries (user_id, source_type, source_id, source_name, mode, language)"
                + " VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setString(2, sourceType);
            statement.setLong(3, sourceId);
            statement.setString(4, truncate(sourceName, 255));
            statement.setString(5, mode);
            statement.setString(6, language);
            statement.executeUpdate();
            long id = generatedId(statement);
            return findSummary(connection, id, true).orElseThrow();
        }
    }

    @Override
    public void setSummaryJob(long id, long jobId) throws SQLException {
        update("UPDATE ai_summaries SET job_id = ? WHERE id = ?", jobId, id);
    }

    @Override
    public boolean completeSummary(long id, String status, SummaryResult result, String errorMessage)
            throws SQLException {
        String sql = "UPDATE ai_summaries SET status = ?, content = ?, pages_total = ?, pages_covered = ?, sections = ?,"
                + " ocr_pages = ?, truncated = ?, model = ?, error_message = ?, completed_at = CURRENT_TIMESTAMP(3)"
                + " WHERE id = ? AND status = 'PENDING'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setString(2, result == null ? null : result.content());
            setInt(statement, 3, result == null ? null : result.pagesTotal());
            setInt(statement, 4, result == null ? null : result.pagesCovered());
            setInt(statement, 5, result == null ? null : result.sections());
            setInt(statement, 6, result == null ? null : result.ocrPages());
            statement.setBoolean(7, result != null && result.truncated());
            statement.setString(8, result == null ? null : truncate(result.model(), 120));
            statement.setString(9, truncate(errorMessage, 500));
            statement.setLong(10, id);
            return statement.executeUpdate() == 1;
        }
    }

    @Override
    public Optional<Summary> findSummary(long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findSummary(connection, id, true);
        }
    }

    private Optional<Summary> findSummary(Connection connection, long id, boolean withContent) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                String.format(SUMMARY_COLUMNS, withContent ? "s.content" : "NULL") + " WHERE s.id = ?")) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(summary(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Summary> summaries(long userId, int offset, int limit) throws SQLException {
        String sql = String.format(SUMMARY_COLUMNS, "NULL")
                + " WHERE s.user_id = ? ORDER BY s.created_at DESC, s.id DESC LIMIT ? OFFSET ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setInt(2, limit);
            statement.setInt(3, Math.max(0, offset));
            List<Summary> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(summary(rows));
            }
            return result;
        }
    }

    @Override
    public boolean deleteSummary(long id, long userId) throws SQLException {
        return update("DELETE FROM ai_summaries WHERE id = ? AND user_id = ?", id, userId) == 1;
    }

    private static Summary summary(ResultSet rows) throws SQLException {
        return new Summary(rows.getLong("id"), rows.getLong("user_id"), rows.getString("source_type"),
                rows.getLong("source_id"), rows.getString("source_name"), rows.getString("mode"),
                rows.getString("language"), rows.getString("status"), rows.getString("content"),
                intOrNull(rows, "pages_total"), intOrNull(rows, "pages_covered"), intOrNull(rows, "sections"),
                intOrNull(rows, "ocr_pages"), rows.getBoolean("truncated"), rows.getString("model"),
                rows.getString("error_message"), longOrNull(rows, "job_id"), rows.getString("job_status"),
                time(rows, "created_at"), timeOrNull(rows, "completed_at"));
    }

    // ------------------------------------------------------------------ trắc nghiệm

    @Override
    public Quiz createQuiz(NewQuiz quiz) throws SQLException {
        String sql = "INSERT INTO quiz_sets (user_id, title, source_type, source_id, source_name, topic, scope,"
                + " page_from, page_to, difficulty, language, requested_count) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, quiz.userId());
            statement.setString(2, truncate(quiz.title(), 120));
            statement.setString(3, quiz.sourceType());
            setLong(statement, 4, quiz.sourceId());
            statement.setString(5, truncate(quiz.sourceName(), 255));
            statement.setString(6, quiz.topic());
            statement.setString(7, quiz.scope());
            setInt(statement, 8, quiz.pageFrom());
            setInt(statement, 9, quiz.pageTo());
            statement.setString(10, quiz.difficulty());
            statement.setString(11, quiz.language());
            statement.setInt(12, quiz.requestedCount());
            statement.executeUpdate();
            return findQuiz(connection, generatedId(statement)).orElseThrow();
        }
    }

    @Override
    public void setQuizJob(long id, long jobId) throws SQLException {
        update("UPDATE quiz_sets SET job_id = ? WHERE id = ?", jobId, id);
    }

    @Override
    public boolean completeQuiz(long id, String status, String model, String errorMessage, List<NewQuestion> questions)
            throws SQLException {
        List<NewQuestion> items = questions == null ? List.of() : questions;
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                int changed;
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE quiz_sets SET status = ?, model = ?, error_message = ?, question_count = ?,"
                                + " updated_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND status = 'PENDING'")) {
                    statement.setString(1, status);
                    statement.setString(2, truncate(model, 120));
                    statement.setString(3, truncate(errorMessage, 500));
                    statement.setInt(4, items.size());
                    statement.setLong(5, id);
                    changed = statement.executeUpdate();
                }
                if (changed == 1 && !items.isEmpty()) {
                    try (PreparedStatement insert = connection.prepareStatement(
                            "INSERT INTO quiz_questions (quiz_id, position, question, options_json, correct_index,"
                                    + " explanation, difficulty, source_page) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                        int position = 1;
                        for (NewQuestion question : items) {
                            insert.setLong(1, id);
                            insert.setInt(2, position++);
                            insert.setString(3, question.question());
                            insert.setString(4, JsonUtils.toJson(question.options()));
                            insert.setInt(5, question.correctIndex());
                            insert.setString(6, question.explanation());
                            insert.setString(7, question.difficulty());
                            setInt(insert, 8, question.sourcePage());
                            insert.addBatch();
                        }
                        insert.executeBatch();
                    }
                }
                connection.commit();
                return changed == 1;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    @Override
    public Optional<Quiz> findQuiz(long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findQuiz(connection, id);
        }
    }

    private Optional<Quiz> findQuiz(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(QUIZ_COLUMNS + " WHERE q.id = ?")) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(quiz(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Quiz> quizzes(long userId, int offset, int limit) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(QUIZ_COLUMNS
                     + " WHERE q.user_id = ? ORDER BY q.created_at DESC, q.id DESC LIMIT ? OFFSET ?")) {
            statement.setLong(1, userId);
            statement.setInt(2, limit);
            statement.setInt(3, Math.max(0, offset));
            List<Quiz> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(quiz(rows));
            }
            return result;
        }
    }

    @Override
    public boolean renameQuiz(long id, long userId, String title) throws SQLException {
        return update("UPDATE quiz_sets SET title = ?, updated_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND user_id = ?",
                title, id, userId) == 1;
    }

    @Override
    public boolean deleteQuiz(long id, long userId) throws SQLException {
        return update("DELETE FROM quiz_sets WHERE id = ? AND user_id = ?", id, userId) == 1;
    }

    @Override
    public List<Question> questions(long quizId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, quiz_id, position, question, options_json, correct_index, explanation, difficulty,"
                             + " source_page FROM quiz_questions WHERE quiz_id = ? ORDER BY position, id")) {
            statement.setLong(1, quizId);
            List<Question> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String[] options = JsonUtils.fromJson(rows.getString("options_json"), String[].class);
                    result.add(new Question(rows.getLong("id"), rows.getLong("quiz_id"), rows.getInt("position"),
                            rows.getString("question"), options == null ? List.of() : List.of(options),
                            rows.getInt("correct_index"), rows.getString("explanation"), rows.getString("difficulty"),
                            intOrNull(rows, "source_page")));
                }
            }
            return result;
        }
    }

    @Override
    public Map<Long, QuizScore> quizScores(long userId, Collection<Long> quizIds) throws SQLException {
        Map<Long, QuizScore> result = new HashMap<>();
        if (quizIds == null || quizIds.isEmpty()) return result;
        String in = quizIds.stream().map(id -> "?").collect(Collectors.joining(", "));
        Map<Long, int[]> counts = new HashMap<>();
        Map<Long, Integer> best = new HashMap<>();
        Map<Long, Integer> last = new HashMap<>();
        Map<Long, Long> open = new HashMap<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT quiz_id, status, score, total, id FROM quiz_attempts WHERE user_id = ? AND quiz_id IN (" + in
                            + ") ORDER BY COALESCE(submitted_at, started_at) DESC, id DESC")) {
                int index = 1;
                statement.setLong(index++, userId);
                for (Long id : quizIds) statement.setLong(index++, id);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        long quizId = rows.getLong("quiz_id");
                        if (ATTEMPT_IN_PROGRESS.equals(rows.getString("status"))) {
                            open.putIfAbsent(quizId, rows.getLong("id"));
                            continue;
                        }
                        int total = rows.getInt("total");
                        int percent = total <= 0 ? 0 : Math.round(rows.getInt("score") * 100f / total);
                        counts.computeIfAbsent(quizId, key -> new int[1])[0]++;
                        best.merge(quizId, percent, Math::max);
                        last.putIfAbsent(quizId, percent);
                    }
                }
            }
        }
        for (Long id : quizIds) {
            int[] count = counts.get(id);
            result.put(id, new QuizScore(count == null ? 0 : count[0], best.get(id), last.get(id), open.get(id)));
        }
        return result;
    }

    @Override
    public Attempt createAttempt(long quizId, long userId, String mode, int total) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO quiz_attempts (quiz_id, user_id, mode, total) VALUES (?, ?, ?, ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, quizId);
            statement.setLong(2, userId);
            statement.setString(3, mode);
            statement.setInt(4, total);
            statement.executeUpdate();
            return findAttempt(connection, generatedId(statement)).orElseThrow();
        }
    }

    @Override
    public Optional<Attempt> findAttempt(long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findAttempt(connection, id);
        }
    }

    private Optional<Attempt> findAttempt(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(ATTEMPT_COLUMNS + " WHERE a.id = ?")) {
            statement.setLong(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(attempt(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public Optional<Attempt> openAttempt(long quizId, long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(ATTEMPT_COLUMNS
                     + " WHERE a.quiz_id = ? AND a.user_id = ? AND a.status = 'IN_PROGRESS' ORDER BY a.id DESC LIMIT 1")) {
            statement.setLong(1, quizId);
            statement.setLong(2, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(attempt(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Answer> answers(long attemptId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT question_id, selected_index, is_correct FROM quiz_attempt_answers WHERE attempt_id = ?")) {
            statement.setLong(1, attemptId);
            List<Answer> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new Answer(rows.getLong("question_id"), rows.getInt("selected_index"),
                            rows.getBoolean("is_correct")));
                }
            }
            return result;
        }
    }

    @Override
    public boolean saveAnswer(long attemptId, long questionId, int selectedIndex, boolean correct, boolean allowChange)
            throws SQLException {
        String insert = "INSERT INTO quiz_attempt_answers (attempt_id, question_id, selected_index, is_correct)"
                + " SELECT ?, ?, ?, ? FROM quiz_attempts WHERE id = ? AND status = 'IN_PROGRESS'";
        String sql = allowChange
                ? insert + " ON DUPLICATE KEY UPDATE selected_index = ?, is_correct = ?, answered_at = CURRENT_TIMESTAMP(3)"
                : insert;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, attemptId);
            statement.setLong(2, questionId);
            statement.setInt(3, selectedIndex);
            statement.setBoolean(4, correct);
            statement.setLong(5, attemptId);
            if (allowChange) {
                statement.setInt(6, selectedIndex);
                statement.setBoolean(7, correct);
            }
            return statement.executeUpdate() > 0;
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            if (allowChange) throw duplicate;
            return false;
        }
    }

    @Override
    public boolean submitAttempt(long attemptId, int score, int durationSeconds, long submittedAt) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE quiz_attempts SET status = 'SUBMITTED', score = ?, duration_seconds = ?, submitted_at = ?"
                             + " WHERE id = ? AND status = 'IN_PROGRESS'")) {
            statement.setInt(1, score);
            statement.setInt(2, Math.max(0, durationSeconds));
            statement.setTimestamp(3, new Timestamp(submittedAt));
            statement.setLong(4, attemptId);
            return statement.executeUpdate() == 1;
        }
    }

    @Override
    public List<Attempt> attempts(long userId, Long quizId, int offset, int limit) throws SQLException {
        String sql = ATTEMPT_COLUMNS + " WHERE a.user_id = ?" + (quizId == null ? "" : " AND a.quiz_id = ?")
                + " ORDER BY a.started_at DESC, a.id DESC LIMIT ? OFFSET ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setLong(index++, userId);
            if (quizId != null) statement.setLong(index++, quizId);
            statement.setInt(index++, limit);
            statement.setInt(index, Math.max(0, offset));
            List<Attempt> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(attempt(rows));
            }
            return result;
        }
    }

    private static Quiz quiz(ResultSet rows) throws SQLException {
        return new Quiz(rows.getLong("id"), rows.getLong("user_id"), rows.getString("title"),
                rows.getString("source_type"), longOrNull(rows, "source_id"), rows.getString("source_name"),
                rows.getString("topic"), rows.getString("scope"), intOrNull(rows, "page_from"),
                intOrNull(rows, "page_to"), rows.getString("difficulty"), rows.getString("language"),
                rows.getInt("requested_count"), rows.getInt("question_count"), rows.getString("status"),
                rows.getString("model"), rows.getString("error_message"), longOrNull(rows, "job_id"),
                rows.getString("job_status"), time(rows, "created_at"));
    }

    private static Attempt attempt(ResultSet rows) throws SQLException {
        return new Attempt(rows.getLong("id"), rows.getLong("quiz_id"), rows.getString("title"),
                rows.getLong("user_id"), rows.getString("mode"), rows.getString("status"), intOrNull(rows, "score"),
                rows.getInt("total"), time(rows, "started_at"), timeOrNull(rows, "submitted_at"),
                intOrNull(rows, "duration_seconds"));
    }

    // ------------------------------------------------------------------ thẻ ghi nhớ

    @Override
    public Deck createDeck(NewDeck deck) throws SQLException {
        String sql = "INSERT INTO flashcard_decks (user_id, title, kind, source_type, source_id, source_name, topic,"
                + " language, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, deck.userId());
            statement.setString(2, truncate(deck.title(), 120));
            statement.setString(3, deck.kind());
            statement.setString(4, deck.sourceType());
            setLong(statement, 5, deck.sourceId());
            statement.setString(6, truncate(deck.sourceName(), 255));
            statement.setString(7, deck.topic());
            statement.setString(8, deck.language());
            statement.setString(9, deck.status());
            statement.executeUpdate();
            return findDeck(connection, generatedId(statement), System.currentTimeMillis(), Integer.MAX_VALUE).orElseThrow();
        }
    }

    @Override
    public void setDeckJob(long id, long jobId) throws SQLException {
        update("UPDATE flashcard_decks SET job_id = ? WHERE id = ?", jobId, id);
    }

    @Override
    public boolean completeDeck(long id, String status, String model, String errorMessage, List<NewCard> cards)
            throws SQLException {
        List<NewCard> items = cards == null ? List.of() : cards;
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                int changed;
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE flashcard_decks SET status = ?, model = ?, error_message = ?,"
                                + " updated_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND status = 'PENDING'")) {
                    statement.setString(1, status);
                    statement.setString(2, truncate(model, 120));
                    statement.setString(3, truncate(errorMessage, 500));
                    statement.setLong(4, id);
                    changed = statement.executeUpdate();
                }
                if (changed == 1 && !items.isEmpty()) {
                    try (PreparedStatement insert = connection.prepareStatement(
                            "INSERT INTO flashcards (deck_id, position, front, back, topic, difficulty, source_page)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                        int position = 1;
                        for (NewCard card : items) {
                            insert.setLong(1, id);
                            insert.setInt(2, position++);
                            insert.setString(3, card.front());
                            insert.setString(4, card.back());
                            insert.setString(5, card.topic());
                            insert.setString(6, card.difficulty());
                            setInt(insert, 7, card.sourcePage());
                            insert.addBatch();
                        }
                        insert.executeBatch();
                    }
                }
                connection.commit();
                return changed == 1;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    @Override
    public Optional<Deck> findDeck(long id, long now, int masteredIntervalDays) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findDeck(connection, id, now, masteredIntervalDays);
        }
    }

    private Optional<Deck> findDeck(Connection connection, long id, long now, int masteredIntervalDays)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(DECK_COLUMNS + " WHERE d.id = ?")) {
            statement.setTimestamp(1, new Timestamp(now));
            statement.setInt(2, masteredIntervalDays);
            statement.setLong(3, id);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(deck(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Deck> decks(long userId, long now, int masteredIntervalDays, int offset, int limit)
            throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(DECK_COLUMNS
                     + " WHERE d.user_id = ? ORDER BY d.updated_at DESC, d.id DESC LIMIT ? OFFSET ?")) {
            statement.setTimestamp(1, new Timestamp(now));
            statement.setInt(2, masteredIntervalDays);
            statement.setLong(3, userId);
            statement.setInt(4, limit);
            statement.setInt(5, Math.max(0, offset));
            List<Deck> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(deck(rows));
            }
            return result;
        }
    }

    @Override
    public boolean renameDeck(long id, long userId, String title) throws SQLException {
        return update("UPDATE flashcard_decks SET title = ?, updated_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND user_id = ?",
                title, id, userId) == 1;
    }

    @Override
    public boolean deleteDeck(long id, long userId) throws SQLException {
        return update("DELETE FROM flashcard_decks WHERE id = ? AND user_id = ?", id, userId) == 1;
    }

    @Override
    public List<Card> cards(long deckId, long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(CARD_COLUMNS
                     + " WHERE c.deck_id = ? AND d.user_id = ? ORDER BY c.position, c.id")) {
            statement.setLong(1, userId);
            statement.setLong(2, deckId);
            statement.setLong(3, userId);
            List<Card> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(card(rows));
            }
            return result;
        }
    }

    @Override
    public Optional<Card> findCard(long cardId, long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findCard(connection, cardId, userId);
        }
    }

    private Optional<Card> findCard(Connection connection, long cardId, long userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(CARD_COLUMNS
                + " WHERE c.id = ? AND d.user_id = ?")) {
            statement.setLong(1, userId);
            statement.setLong(2, cardId);
            statement.setLong(3, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(card(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public int countCards(long deckId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM flashcards WHERE deck_id = ?")) {
            statement.setLong(1, deckId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getInt(1) : 0;
            }
        }
    }

    @Override
    public Card addCard(long deckId, NewCard card, long userId) throws SQLException {
        // INSERT ... SELECT để lấy vị trí kế tiếp trong cùng câu lệnh (bảng rỗng: MAX = NULL -> 1).
        String sql = "INSERT INTO flashcards (deck_id, position, front, back, topic, difficulty, source_page)"
                + " SELECT ?, COALESCE(MAX(position), 0) + 1, ?, ?, ?, ?, ? FROM flashcards WHERE deck_id = ?";
        try (Connection connection = DatabaseConnection.getConnection()) {
            long id;
            try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                statement.setLong(1, deckId);
                statement.setString(2, card.front());
                statement.setString(3, card.back());
                statement.setString(4, card.topic());
                statement.setString(5, card.difficulty());
                setInt(statement, 6, card.sourcePage());
                statement.setLong(7, deckId);
                statement.executeUpdate();
                id = generatedId(statement);
            }
            touchDeck(connection, deckId);
            return findCard(connection, id, userId).orElseThrow();
        }
    }

    @Override
    public boolean updateCard(long cardId, NewCard card) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE flashcards SET front = ?, back = ?, topic = ?, difficulty = ?,"
                             + " updated_at = CURRENT_TIMESTAMP(3) WHERE id = ?")) {
            statement.setString(1, card.front());
            statement.setString(2, card.back());
            statement.setString(3, card.topic());
            statement.setString(4, card.difficulty());
            statement.setLong(5, cardId);
            boolean changed = statement.executeUpdate() == 1;
            if (changed) touchDeckOfCard(connection, cardId);
            return changed;
        }
    }

    @Override
    public boolean deleteCard(long cardId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            touchDeckOfCard(connection, cardId);
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM flashcards WHERE id = ?")) {
                statement.setLong(1, cardId);
                return statement.executeUpdate() == 1;
            }
        }
    }

    @Override
    public void recordReview(long cardId, long userId, Progress progress, String result) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement upsert = connection.prepareStatement(
                        "INSERT INTO flashcard_progress (card_id, user_id, streak, interval_days, due_at, last_result,"
                                + " review_count, lapse_count, last_reviewed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)"
                                + " AS incoming ON DUPLICATE KEY UPDATE streak = incoming.streak,"
                                + " interval_days = incoming.interval_days, due_at = incoming.due_at,"
                                + " last_result = incoming.last_result, review_count = incoming.review_count,"
                                + " lapse_count = incoming.lapse_count, last_reviewed_at = incoming.last_reviewed_at")) {
                    upsert.setLong(1, cardId);
                    upsert.setLong(2, userId);
                    upsert.setInt(3, progress.streak());
                    upsert.setInt(4, progress.intervalDays());
                    upsert.setTimestamp(5, new Timestamp(progress.dueAt()));
                    upsert.setString(6, progress.lastResult());
                    upsert.setInt(7, progress.reviewCount());
                    upsert.setInt(8, progress.lapseCount());
                    upsert.setTimestamp(9, new Timestamp(progress.lastReviewedAt()));
                    upsert.executeUpdate();
                }
                try (PreparedStatement log = connection.prepareStatement(
                        "INSERT INTO flashcard_reviews (card_id, user_id, result, reviewed_at) VALUES (?, ?, ?, ?)")) {
                    log.setLong(1, cardId);
                    log.setLong(2, userId);
                    log.setString(3, result);
                    log.setTimestamp(4, new Timestamp(progress.lastReviewedAt()));
                    log.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    private static void touchDeck(Connection connection, long deckId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE flashcard_decks SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = ?")) {
            statement.setLong(1, deckId);
            statement.executeUpdate();
        }
    }

    private static void touchDeckOfCard(Connection connection, long cardId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE flashcard_decks SET updated_at = CURRENT_TIMESTAMP(3)"
                        + " WHERE id = (SELECT deck_id FROM flashcards WHERE id = ?)")) {
            statement.setLong(1, cardId);
            statement.executeUpdate();
        }
    }

    private static Deck deck(ResultSet rows) throws SQLException {
        return new Deck(rows.getLong("id"), rows.getLong("user_id"), rows.getString("title"), rows.getString("kind"),
                rows.getString("source_type"), longOrNull(rows, "source_id"), rows.getString("source_name"),
                rows.getString("topic"), rows.getString("language"), rows.getString("status"),
                rows.getInt("card_count"), rows.getInt("due_count"), rows.getInt("new_count"),
                rows.getInt("mastered_count"), rows.getString("model"), rows.getString("error_message"),
                longOrNull(rows, "job_id"), rows.getString("job_status"), time(rows, "created_at"),
                time(rows, "updated_at"));
    }

    private static Card card(ResultSet rows) throws SQLException {
        Progress progress = null;
        if (rows.getString("last_result") != null) {
            progress = new Progress(rows.getInt("streak"), rows.getInt("interval_days"), time(rows, "due_at"),
                    rows.getString("last_result"), rows.getInt("review_count"), rows.getInt("lapse_count"),
                    time(rows, "last_reviewed_at"));
        }
        return new Card(rows.getLong("id"), rows.getLong("deck_id"), rows.getInt("position"), rows.getString("front"),
                rows.getString("back"), rows.getString("topic"), rows.getString("difficulty"),
                intOrNull(rows, "source_page"), progress);
    }

    // ------------------------------------------------------------------ tùy chọn, thống kê

    @Override
    public Preferences preferences(long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT use_history, interests FROM learning_preferences WHERE user_id = ?")) {
            statement.setLong(1, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? new Preferences(rows.getBoolean("use_history"), rows.getString("interests"))
                        : Preferences.DEFAULT;
            }
        }
    }

    @Override
    public void savePreferences(long userId, Preferences preferences) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO learning_preferences (user_id, use_history, interests) VALUES (?, ?, ?)"
                             + " AS incoming ON DUPLICATE KEY UPDATE use_history = incoming.use_history,"
                             + " interests = incoming.interests, updated_at = CURRENT_TIMESTAMP(3)")) {
            statement.setLong(1, userId);
            statement.setBoolean(2, preferences.useHistory());
            statement.setString(3, preferences.interests());
            statement.executeUpdate();
        }
    }

    @Override
    public Totals totals(long userId, long now, int masteredIntervalDays) throws SQLException {
        String sql = "SELECT"
                + " (SELECT COUNT(*) FROM ai_summaries WHERE user_id = ? AND status = 'READY') AS summaries,"
                + " (SELECT COUNT(*) FROM quiz_sets WHERE user_id = ? AND status = 'READY') AS quizzes,"
                + " (SELECT COUNT(*) FROM quiz_attempts WHERE user_id = ? AND status = 'SUBMITTED') AS attempts,"
                + " (SELECT AVG(score * 100 / total) FROM quiz_attempts WHERE user_id = ? AND status = 'SUBMITTED'"
                + "   AND total > 0) AS average_percent,"
                + " (SELECT MAX(score * 100 / total) FROM quiz_attempts WHERE user_id = ? AND status = 'SUBMITTED'"
                + "   AND total > 0) AS best_percent,"
                + " (SELECT COUNT(*) FROM flashcard_decks WHERE user_id = ? AND status = 'READY') AS decks,"
                + " (SELECT COUNT(*) FROM flashcards c JOIN flashcard_decks d ON d.id = c.deck_id WHERE d.user_id = ?)"
                + "   AS cards,"
                + " (SELECT COUNT(*) FROM flashcard_progress WHERE user_id = ? AND interval_days >= ?) AS mastered,"
                + " (SELECT COUNT(*) FROM flashcard_progress WHERE user_id = ? AND due_at <= ?) AS due";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 1; index <= 8; index++) statement.setLong(index, userId);
            statement.setInt(9, masteredIntervalDays);
            statement.setLong(10, userId);
            statement.setTimestamp(11, new Timestamp(now));
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return new Totals(rows.getInt("summaries"), rows.getInt("quizzes"), rows.getInt("attempts"),
                        percent(rows.getBigDecimal("average_percent")), percent(rows.getBigDecimal("best_percent")),
                        rows.getInt("decks"), rows.getInt("cards"), rows.getInt("mastered"), rows.getInt("due"));
            }
        }
    }

    @Override
    public List<Activity> activitySince(long userId, long sinceMillis) throws SQLException {
        List<Activity> result = new ArrayList<>();
        Timestamp since = new Timestamp(sinceMillis);
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT reviewed_at, result FROM flashcard_reviews WHERE user_id = ? AND reviewed_at >= ?")) {
                statement.setLong(1, userId);
                statement.setTimestamp(2, since);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        result.add(new Activity(time(rows, "reviewed_at"), ACTIVITY_REVIEW,
                                "REMEMBERED".equals(rows.getString("result"))));
                    }
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT submitted_at, score, total FROM quiz_attempts WHERE user_id = ? AND status = 'SUBMITTED'"
                            + " AND submitted_at >= ?")) {
                statement.setLong(1, userId);
                statement.setTimestamp(2, since);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        int total = rows.getInt("total");
                        result.add(new Activity(time(rows, "submitted_at"), ACTIVITY_QUIZ,
                                total > 0 && rows.getInt("score") * 2 >= total));
                    }
                }
            }
        }
        return result;
    }

    @Override
    public List<String> recentTopics(long userId, int limit) throws SQLException {
        String sql = "SELECT label FROM ("
                + " SELECT COALESCE(NULLIF(topic, ''), title) AS label, created_at FROM quiz_sets"
                + "   WHERE user_id = ? AND status = 'READY'"
                + " UNION ALL SELECT COALESCE(NULLIF(topic, ''), title) AS label, created_at FROM flashcard_decks"
                + "   WHERE user_id = ? AND status = 'READY') recent ORDER BY created_at DESC LIMIT ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.setInt(3, limit);
            List<String> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(rows.getString("label"));
            }
            return result;
        }
    }

    @Override
    public List<Long> recentDocuments(long userId, int limit) throws SQLException {
        if (!SchemaFeatures.documentStats()) return List.of();
        String sql = "SELECT document_id, MAX(created_at) AS last_seen FROM ("
                + " SELECT document_id, created_at FROM document_views WHERE user_id = ?"
                + " UNION ALL SELECT document_id, created_at FROM document_downloads WHERE user_id = ?) history"
                + " GROUP BY document_id ORDER BY last_seen DESC LIMIT ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.setInt(3, limit);
            List<Long> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(rows.getLong("document_id"));
            }
            return result;
        } catch (SQLException exception) {
            if (SchemaFeatures.isMissingSchema(exception)) return List.of();
            throw exception;
        }
    }

    @Override
    public int failPending(String message, long createdBeforeMillis) throws SQLException {
        long ago = DatabaseTime.agoMicros(createdBeforeMillis);
        String reason = truncate(message, 500);
        int changed = 0;
        try (Connection connection = DatabaseConnection.getConnection()) {
            for (String sql : Arrays.asList(
                    "UPDATE ai_summaries SET status = 'FAILED', error_message = ?, completed_at = CURRENT_TIMESTAMP(3)"
                            + " WHERE status = 'PENDING' AND created_at < " + DatabaseTime.MOMENT,
                    "UPDATE quiz_sets SET status = 'FAILED', error_message = ?, updated_at = CURRENT_TIMESTAMP(3)"
                            + " WHERE status = 'PENDING' AND created_at < " + DatabaseTime.MOMENT,
                    "UPDATE flashcard_decks SET status = 'FAILED', error_message = ?, updated_at = CURRENT_TIMESTAMP(3)"
                            + " WHERE status = 'PENDING' AND created_at < " + DatabaseTime.MOMENT)) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setString(1, reason);
                    statement.setLong(2, ago);
                    changed += statement.executeUpdate();
                }
            }
        }
        return changed;
    }

    // ------------------------------------------------------------------ tiện ích

    private static int update(String sql, Object... values) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                Object value = values[index];
                if (value instanceof Long number) statement.setLong(index + 1, number);
                else if (value instanceof Integer number) statement.setInt(index + 1, number);
                else statement.setString(index + 1, (String) value);
            }
            return statement.executeUpdate();
        }
    }

    private static long generatedId(PreparedStatement statement) throws SQLException {
        try (ResultSet keys = statement.getGeneratedKeys()) {
            if (!keys.next()) throw new SQLException("Không lấy được mã bản ghi vừa tạo");
            return keys.getLong(1);
        }
    }

    private static Integer percent(BigDecimal value) {
        return value == null ? null : Math.round(value.floatValue());
    }

    private static long time(ResultSet rows, String column) throws SQLException {
        Timestamp value = rows.getTimestamp(column);
        return value == null ? 0 : value.getTime();
    }

    private static Long timeOrNull(ResultSet rows, String column) throws SQLException {
        Timestamp value = rows.getTimestamp(column);
        return value == null ? null : value.getTime();
    }

    private static Long longOrNull(ResultSet rows, String column) throws SQLException {
        long value = rows.getLong(column);
        return rows.wasNull() ? null : value;
    }

    private static Integer intOrNull(ResultSet rows, String column) throws SQLException {
        int value = rows.getInt(column);
        return rows.wasNull() ? null : value;
    }

    private static void setLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) statement.setNull(index, Types.BIGINT);
        else statement.setLong(index, value);
    }

    private static void setInt(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) statement.setNull(index, Types.INTEGER);
        else statement.setInt(index, value);
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
