package com.studyconnect.server.model.dao;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Kho học tập trong bộ nhớ cho test: cùng hành vi với LearningDAO (chủ sở hữu, điều kiện trạng thái, xóa dây chuyền). */
public class InMemoryLearningStore implements LearningStore {
    private final LongSupplier clock;
    private long nextId = 1;
    private final Map<Long, Summary> summaries = new LinkedHashMap<>();
    private final Map<Long, Quiz> quizzes = new LinkedHashMap<>();
    private final Map<Long, List<Question>> questions = new HashMap<>();
    private final Map<Long, Attempt> attempts = new LinkedHashMap<>();
    private final Map<Long, Map<Long, Answer>> answers = new HashMap<>();
    private final Map<Long, Deck> decks = new LinkedHashMap<>();
    private final Map<Long, NewCardRow> cards = new LinkedHashMap<>();
    /** "cardId|userId" */
    private final Map<String, Progress> progress = new HashMap<>();
    private final List<long[]> reviews = new ArrayList<>();
    private final List<String> reviewResults = new ArrayList<>();
    private final Map<Long, Preferences> preferences = new HashMap<>();
    private final Map<Long, List<Long>> recentDocuments = new HashMap<>();

    private record NewCardRow(long id, long deckId, int position, NewCard card) {
    }

    public InMemoryLearningStore(LongSupplier clock) {
        this.clock = clock;
    }

    public InMemoryLearningStore() {
        this(System::currentTimeMillis);
    }

    /** Test đặt lịch sử xem/tải tài liệu (bảng của V12). */
    public synchronized void setRecentDocuments(long userId, List<Long> documentIds) {
        recentDocuments.put(userId, new ArrayList<>(documentIds));
    }

    /** Test giả lập bản ghi tạo ở lần chạy trước. */
    public synchronized void backdate(long createdAt) {
        summaries.replaceAll((id, s) -> new Summary(s.id(), s.userId(), s.sourceType(), s.sourceId(), s.sourceName(),
                s.mode(), s.language(), s.status(), s.content(), s.pagesTotal(), s.pagesCovered(), s.sections(),
                s.ocrPages(), s.truncated(), s.model(), s.errorMessage(), s.jobId(), s.jobStatus(), createdAt,
                s.completedAt()));
        quizzes.replaceAll((id, q) -> withQuiz(q, q.status(), q.model(), q.errorMessage(), q.questionCount(), q.jobId(),
                q.title(), createdAt));
        decks.replaceAll((id, d) -> withDeck(d, d.status(), d.model(), d.errorMessage(), d.jobId(), d.title(), createdAt));
    }

    // ------------------------------------------------------------------ tóm tắt

    @Override
    public synchronized Summary createSummary(long userId, String sourceType, long sourceId, String sourceName,
                                              String mode, String language) {
        long id = nextId++;
        Summary summary = new Summary(id, userId, sourceType, sourceId, sourceName, mode, language, PENDING, null, null,
                null, null, null, false, null, null, null, null, clock.getAsLong(), null);
        summaries.put(id, summary);
        return summary;
    }

    @Override
    public synchronized void setSummaryJob(long id, long jobId) {
        Summary s = summaries.get(id);
        if (s == null) return;
        summaries.put(id, new Summary(s.id(), s.userId(), s.sourceType(), s.sourceId(), s.sourceName(), s.mode(),
                s.language(), s.status(), s.content(), s.pagesTotal(), s.pagesCovered(), s.sections(), s.ocrPages(),
                s.truncated(), s.model(), s.errorMessage(), jobId, s.jobStatus(), s.createdAt(), s.completedAt()));
    }

    @Override
    public synchronized boolean completeSummary(long id, String status, SummaryResult result, String errorMessage) {
        Summary s = summaries.get(id);
        if (s == null || !PENDING.equals(s.status())) return false;
        summaries.put(id, new Summary(s.id(), s.userId(), s.sourceType(), s.sourceId(), s.sourceName(), s.mode(),
                s.language(), status, result == null ? null : result.content(),
                result == null ? null : result.pagesTotal(), result == null ? null : result.pagesCovered(),
                result == null ? null : result.sections(), result == null ? null : result.ocrPages(),
                result != null && result.truncated(), result == null ? null : result.model(), errorMessage, s.jobId(),
                s.jobStatus(), s.createdAt(), clock.getAsLong()));
        return true;
    }

    @Override
    public synchronized Optional<Summary> findSummary(long id) {
        return Optional.ofNullable(summaries.get(id));
    }

    @Override
    public synchronized List<Summary> summaries(long userId, int offset, int limit) {
        return page(summaries.values().stream().filter(s -> s.userId() == userId)
                .sorted(Comparator.comparingLong(Summary::id).reversed()).toList(), offset, limit);
    }

    @Override
    public synchronized boolean deleteSummary(long id, long userId) {
        Summary s = summaries.get(id);
        if (s == null || s.userId() != userId) return false;
        summaries.remove(id);
        return true;
    }

    // ------------------------------------------------------------------ trắc nghiệm

    @Override
    public synchronized Quiz createQuiz(NewQuiz q) {
        long id = nextId++;
        Quiz quiz = new Quiz(id, q.userId(), q.title(), q.sourceType(), q.sourceId(), q.sourceName(), q.topic(),
                q.scope(), q.pageFrom(), q.pageTo(), q.difficulty(), q.language(), q.requestedCount(), 0, PENDING, null,
                null, null, null, clock.getAsLong());
        quizzes.put(id, quiz);
        return quiz;
    }

    private static Quiz withQuiz(Quiz q, String status, String model, String error, int count, Long jobId, String title,
                                 long createdAt) {
        return new Quiz(q.id(), q.userId(), title, q.sourceType(), q.sourceId(), q.sourceName(), q.topic(), q.scope(),
                q.pageFrom(), q.pageTo(), q.difficulty(), q.language(), q.requestedCount(), count, status, model, error,
                jobId, q.jobStatus(), createdAt);
    }

    @Override
    public synchronized void setQuizJob(long id, long jobId) {
        Quiz q = quizzes.get(id);
        if (q != null) quizzes.put(id, withQuiz(q, q.status(), q.model(), q.errorMessage(), q.questionCount(), jobId,
                q.title(), q.createdAt()));
    }

    @Override
    public synchronized boolean completeQuiz(long id, String status, String model, String errorMessage,
                                             List<NewQuestion> items) {
        Quiz q = quizzes.get(id);
        if (q == null || !PENDING.equals(q.status())) return false;
        List<NewQuestion> list = items == null ? List.of() : items;
        quizzes.put(id, withQuiz(q, status, model, errorMessage, list.size(), q.jobId(), q.title(), q.createdAt()));
        List<Question> stored = new ArrayList<>();
        int position = 1;
        for (NewQuestion item : list) {
            stored.add(new Question(nextId++, id, position++, item.question(), List.copyOf(item.options()),
                    item.correctIndex(), item.explanation(), item.difficulty(), item.sourcePage()));
        }
        questions.put(id, stored);
        return true;
    }

    @Override
    public synchronized Optional<Quiz> findQuiz(long id) {
        return Optional.ofNullable(quizzes.get(id));
    }

    @Override
    public synchronized List<Quiz> quizzes(long userId, int offset, int limit) {
        return page(quizzes.values().stream().filter(q -> q.userId() == userId)
                .sorted(Comparator.comparingLong(Quiz::id).reversed()).toList(), offset, limit);
    }

    @Override
    public synchronized boolean renameQuiz(long id, long userId, String title) {
        Quiz q = quizzes.get(id);
        if (q == null || q.userId() != userId) return false;
        quizzes.put(id, withQuiz(q, q.status(), q.model(), q.errorMessage(), q.questionCount(), q.jobId(), title,
                q.createdAt()));
        return true;
    }

    @Override
    public synchronized boolean deleteQuiz(long id, long userId) {
        Quiz q = quizzes.get(id);
        if (q == null || q.userId() != userId) return false;
        quizzes.remove(id);
        questions.remove(id);
        attempts.values().removeIf(a -> {
            if (a.quizId() != id) return false;
            answers.remove(a.id());
            return true;
        });
        return true;
    }

    @Override
    public synchronized List<Question> questions(long quizId) {
        return new ArrayList<>(questions.getOrDefault(quizId, List.of()));
    }

    @Override
    public synchronized Map<Long, QuizScore> quizScores(long userId, Collection<Long> quizIds) {
        Map<Long, QuizScore> result = new HashMap<>();
        for (Long quizId : quizIds) {
            List<Attempt> mine = attempts.values().stream()
                    .filter(a -> a.userId() == userId && a.quizId() == quizId)
                    .sorted(Comparator.comparingLong(Attempt::id).reversed()).toList();
            int count = 0;
            Integer best = null;
            Integer last = null;
            Long open = null;
            for (Attempt attempt : mine) {
                if (ATTEMPT_IN_PROGRESS.equals(attempt.status())) {
                    if (open == null) open = attempt.id();
                    continue;
                }
                int percent = attempt.total() <= 0 ? 0 : Math.round(attempt.score() * 100f / attempt.total());
                count++;
                best = best == null ? percent : Math.max(best, percent);
                if (last == null) last = percent;
            }
            result.put(quizId, new QuizScore(count, best, last, open));
        }
        return result;
    }

    @Override
    public synchronized Attempt createAttempt(long quizId, long userId, String mode, int total) {
        long id = nextId++;
        Attempt attempt = new Attempt(id, quizId, quizzes.get(quizId).title(), userId, mode, ATTEMPT_IN_PROGRESS, null,
                total, clock.getAsLong(), null, null);
        attempts.put(id, attempt);
        answers.put(id, new LinkedHashMap<>());
        return attempt;
    }

    @Override
    public synchronized Optional<Attempt> findAttempt(long id) {
        Attempt a = attempts.get(id);
        if (a == null) return Optional.empty();
        Quiz quiz = quizzes.get(a.quizId());
        return Optional.of(new Attempt(a.id(), a.quizId(), quiz == null ? a.quizTitle() : quiz.title(), a.userId(),
                a.mode(), a.status(), a.score(), a.total(), a.startedAt(), a.submittedAt(), a.durationSeconds()));
    }

    @Override
    public synchronized Optional<Attempt> openAttempt(long quizId, long userId) {
        return attempts.values().stream()
                .filter(a -> a.quizId() == quizId && a.userId() == userId && ATTEMPT_IN_PROGRESS.equals(a.status()))
                .max(Comparator.comparingLong(Attempt::id));
    }

    @Override
    public synchronized List<Answer> answers(long attemptId) {
        return new ArrayList<>(answers.getOrDefault(attemptId, Map.of()).values());
    }

    @Override
    public synchronized boolean saveAnswer(long attemptId, long questionId, int selectedIndex, boolean correct,
                                           boolean allowChange) {
        Attempt a = attempts.get(attemptId);
        if (a == null || !ATTEMPT_IN_PROGRESS.equals(a.status())) return false;
        Map<Long, Answer> map = answers.get(attemptId);
        if (map.containsKey(questionId) && !allowChange) return false;
        map.put(questionId, new Answer(questionId, selectedIndex, correct));
        return true;
    }

    @Override
    public synchronized boolean submitAttempt(long attemptId, int score, int durationSeconds, long submittedAt) {
        Attempt a = attempts.get(attemptId);
        if (a == null || !ATTEMPT_IN_PROGRESS.equals(a.status())) return false;
        attempts.put(attemptId, new Attempt(a.id(), a.quizId(), a.quizTitle(), a.userId(), a.mode(), ATTEMPT_SUBMITTED,
                score, a.total(), a.startedAt(), submittedAt, durationSeconds));
        return true;
    }

    @Override
    public synchronized List<Attempt> attempts(long userId, Long quizId, int offset, int limit) {
        List<Attempt> list = new ArrayList<>();
        for (Attempt a : attempts.values()) {
            if (a.userId() == userId && (quizId == null || a.quizId() == quizId)) list.add(findAttempt(a.id()).orElseThrow());
        }
        list.sort(Comparator.comparingLong(Attempt::id).reversed());
        return page(list, offset, limit);
    }

    // ------------------------------------------------------------------ thẻ ghi nhớ

    @Override
    public synchronized Deck createDeck(NewDeck d) {
        long id = nextId++;
        long now = clock.getAsLong();
        Deck deck = new Deck(id, d.userId(), d.title(), d.kind(), d.sourceType(), d.sourceId(), d.sourceName(), d.topic(),
                d.language(), d.status(), 0, 0, 0, 0, null, null, null, null, now, now);
        decks.put(id, deck);
        return deck;
    }

    private static Deck withDeck(Deck d, String status, String model, String error, Long jobId, String title,
                                 long createdAt) {
        return new Deck(d.id(), d.userId(), title, d.kind(), d.sourceType(), d.sourceId(), d.sourceName(), d.topic(),
                d.language(), status, d.cardCount(), d.dueCount(), d.newCount(), d.masteredCount(), model, error, jobId,
                d.jobStatus(), createdAt, d.updatedAt());
    }

    @Override
    public synchronized void setDeckJob(long id, long jobId) {
        Deck d = decks.get(id);
        if (d != null) decks.put(id, withDeck(d, d.status(), d.model(), d.errorMessage(), jobId, d.title(), d.createdAt()));
    }

    @Override
    public synchronized boolean completeDeck(long id, String status, String model, String errorMessage,
                                             List<NewCard> items) {
        Deck d = decks.get(id);
        if (d == null || !PENDING.equals(d.status())) return false;
        decks.put(id, withDeck(d, status, model, errorMessage, d.jobId(), d.title(), d.createdAt()));
        int position = 1;
        for (NewCard card : items == null ? List.<NewCard>of() : items) {
            long cardId = nextId++;
            cards.put(cardId, new NewCardRow(cardId, id, position++, card));
        }
        return true;
    }

    @Override
    public synchronized Optional<Deck> findDeck(long id, long now, int masteredIntervalDays) {
        Deck d = decks.get(id);
        return d == null ? Optional.empty() : Optional.of(counted(d, now, masteredIntervalDays));
    }

    private Deck counted(Deck d, long now, int masteredIntervalDays) {
        int total = 0;
        int due = 0;
        int fresh = 0;
        int mastered = 0;
        for (NewCardRow row : cards.values()) {
            if (row.deckId() != d.id()) continue;
            total++;
            Progress p = progress.get(row.id() + "|" + d.userId());
            if (p == null) fresh++;
            else {
                if (p.dueAt() <= now) due++;
                if (p.intervalDays() >= masteredIntervalDays) mastered++;
            }
        }
        return new Deck(d.id(), d.userId(), d.title(), d.kind(), d.sourceType(), d.sourceId(), d.sourceName(), d.topic(),
                d.language(), d.status(), total, due, fresh, mastered, d.model(), d.errorMessage(), d.jobId(),
                d.jobStatus(), d.createdAt(), d.updatedAt());
    }

    @Override
    public synchronized List<Deck> decks(long userId, long now, int masteredIntervalDays, int offset, int limit) {
        List<Deck> list = new ArrayList<>();
        for (Deck d : decks.values()) if (d.userId() == userId) list.add(counted(d, now, masteredIntervalDays));
        list.sort(Comparator.comparingLong(Deck::id).reversed());
        return page(list, offset, limit);
    }

    @Override
    public synchronized boolean renameDeck(long id, long userId, String title) {
        Deck d = decks.get(id);
        if (d == null || d.userId() != userId) return false;
        decks.put(id, withDeck(d, d.status(), d.model(), d.errorMessage(), d.jobId(), title, d.createdAt()));
        return true;
    }

    @Override
    public synchronized boolean deleteDeck(long id, long userId) {
        Deck d = decks.get(id);
        if (d == null || d.userId() != userId) return false;
        decks.remove(id);
        cards.values().removeIf(row -> {
            if (row.deckId() != id) return false;
            progress.keySet().removeIf(key -> key.startsWith(row.id() + "|"));
            return true;
        });
        return true;
    }

    private Card card(NewCardRow row, long userId) {
        NewCard c = row.card();
        return new Card(row.id(), row.deckId(), row.position(), c.front(), c.back(), c.topic(), c.difficulty(),
                c.sourcePage(), progress.get(row.id() + "|" + userId));
    }

    @Override
    public synchronized List<Card> cards(long deckId, long userId) {
        Deck d = decks.get(deckId);
        if (d == null || d.userId() != userId) return List.of();
        List<Card> list = new ArrayList<>();
        for (NewCardRow row : cards.values()) if (row.deckId() == deckId) list.add(card(row, userId));
        list.sort(Comparator.comparingInt(Card::position).thenComparingLong(Card::id));
        return list;
    }

    @Override
    public synchronized Optional<Card> findCard(long cardId, long userId) {
        NewCardRow row = cards.get(cardId);
        if (row == null) return Optional.empty();
        Deck d = decks.get(row.deckId());
        if (d == null || d.userId() != userId) return Optional.empty();
        return Optional.of(card(row, userId));
    }

    @Override
    public synchronized int countCards(long deckId) {
        return (int) cards.values().stream().filter(row -> row.deckId() == deckId).count();
    }

    @Override
    public synchronized Card addCard(long deckId, NewCard card, long userId) {
        int position = cards.values().stream().filter(row -> row.deckId() == deckId)
                .mapToInt(NewCardRow::position).max().orElse(0) + 1;
        long id = nextId++;
        NewCardRow row = new NewCardRow(id, deckId, position, card);
        cards.put(id, row);
        return card(row, userId);
    }

    @Override
    public synchronized boolean updateCard(long cardId, NewCard card) {
        NewCardRow row = cards.get(cardId);
        if (row == null) return false;
        cards.put(cardId, new NewCardRow(cardId, row.deckId(), row.position(), card));
        return true;
    }

    @Override
    public synchronized boolean deleteCard(long cardId) {
        progress.keySet().removeIf(key -> key.startsWith(cardId + "|"));
        return cards.remove(cardId) != null;
    }

    @Override
    public synchronized void recordReview(long cardId, long userId, Progress next, String result) {
        progress.put(cardId + "|" + userId, next);
        reviews.add(new long[]{cardId, userId, next.lastReviewedAt()});
        reviewResults.add(result);
    }

    // ------------------------------------------------------------------ tùy chọn, thống kê

    @Override
    public synchronized Preferences preferences(long userId) {
        return preferences.getOrDefault(userId, Preferences.DEFAULT);
    }

    @Override
    public synchronized void savePreferences(long userId, Preferences value) {
        preferences.put(userId, value);
    }

    @Override
    public synchronized Totals totals(long userId, long now, int masteredIntervalDays) {
        int summaryCount = (int) summaries.values().stream().filter(s -> s.userId() == userId && READY.equals(s.status())).count();
        int quizCount = (int) quizzes.values().stream().filter(q -> q.userId() == userId && READY.equals(q.status())).count();
        List<Attempt> submitted = attempts.values().stream()
                .filter(a -> a.userId() == userId && ATTEMPT_SUBMITTED.equals(a.status()) && a.total() > 0).toList();
        Integer average = submitted.isEmpty() ? null : Math.round((float) submitted.stream()
                .mapToDouble(a -> a.score() * 100.0 / a.total()).average().orElse(0));
        Integer best = submitted.isEmpty() ? null : (int) Math.round(submitted.stream()
                .mapToDouble(a -> a.score() * 100.0 / a.total()).max().orElse(0));
        int deckCount = (int) decks.values().stream().filter(d -> d.userId() == userId && READY.equals(d.status())).count();
        int cardCount = (int) cards.values().stream()
                .filter(row -> decks.containsKey(row.deckId()) && decks.get(row.deckId()).userId() == userId).count();
        int mastered = 0;
        int due = 0;
        for (Map.Entry<String, Progress> entry : progress.entrySet()) {
            if (!entry.getKey().endsWith("|" + userId)) continue;
            if (entry.getValue().intervalDays() >= masteredIntervalDays) mastered++;
            if (entry.getValue().dueAt() <= now) due++;
        }
        int attemptCount = (int) attempts.values().stream()
                .filter(a -> a.userId() == userId && ATTEMPT_SUBMITTED.equals(a.status())).count();
        return new Totals(summaryCount, quizCount, attemptCount, average, best, deckCount, cardCount, mastered, due);
    }

    @Override
    public synchronized List<Activity> activitySince(long userId, long sinceMillis) {
        List<Activity> result = new ArrayList<>();
        for (int index = 0; index < reviews.size(); index++) {
            long[] review = reviews.get(index);
            if (review[1] == userId && review[2] >= sinceMillis) {
                result.add(new Activity(review[2], ACTIVITY_REVIEW, "REMEMBERED".equals(reviewResults.get(index))));
            }
        }
        for (Attempt a : attempts.values()) {
            if (a.userId() == userId && ATTEMPT_SUBMITTED.equals(a.status()) && a.submittedAt() != null
                    && a.submittedAt() >= sinceMillis) {
                result.add(new Activity(a.submittedAt(), ACTIVITY_QUIZ, a.total() > 0 && a.score() * 2 >= a.total()));
            }
        }
        return result;
    }

    @Override
    public synchronized List<String> recentTopics(long userId, int limit) {
        List<Object[]> items = new ArrayList<>();
        for (Quiz q : quizzes.values()) {
            if (q.userId() == userId && READY.equals(q.status())) {
                items.add(new Object[]{q.createdAt(), q.topic() == null || q.topic().isBlank() ? q.title() : q.topic()});
            }
        }
        for (Deck d : decks.values()) {
            if (d.userId() == userId && READY.equals(d.status())) {
                items.add(new Object[]{d.createdAt(), d.topic() == null || d.topic().isBlank() ? d.title() : d.topic()});
            }
        }
        items.sort((a, b) -> Long.compare((long) b[0], (long) a[0]));
        return items.stream().limit(limit).map(item -> (String) item[1]).toList();
    }

    @Override
    public synchronized List<Long> recentDocuments(long userId, int limit) {
        return recentDocuments.getOrDefault(userId, List.of()).stream().limit(limit).toList();
    }

    @Override
    public synchronized int failPending(String message, long createdBeforeMillis) {
        int changed = 0;
        for (Summary s : new ArrayList<>(summaries.values())) {
            if (PENDING.equals(s.status()) && s.createdAt() < createdBeforeMillis) {
                completeSummary(s.id(), FAILED, null, message);
                changed++;
            }
        }
        for (Quiz q : new ArrayList<>(quizzes.values())) {
            if (PENDING.equals(q.status()) && q.createdAt() < createdBeforeMillis) {
                completeQuiz(q.id(), FAILED, null, message, List.of());
                changed++;
            }
        }
        for (Deck d : new ArrayList<>(decks.values())) {
            if (PENDING.equals(d.status()) && d.createdAt() < createdBeforeMillis) {
                completeDeck(d.id(), FAILED, null, message, List.of());
                changed++;
            }
        }
        return changed;
    }

    private static <T> List<T> page(List<T> list, int offset, int limit) {
        if (offset >= list.size()) return new ArrayList<>();
        return new ArrayList<>(list.subList(offset, Math.min(list.size(), offset + limit)));
    }
}
