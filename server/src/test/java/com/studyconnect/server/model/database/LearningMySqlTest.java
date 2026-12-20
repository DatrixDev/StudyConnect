package com.studyconnect.server.model.database;

import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.server.model.dao.AiJobDAO;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.LearningDAO;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.util.ServerConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Kiểm tra SQL học tập (V14) trên MySQL thật, ghi rồi xóa dữ liệu thử (xóa người dùng thử thì các bảng V14 xóa theo).
 * <pre>
 * mvn test -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect
 *          -Dtest=LearningMySqlTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class LearningMySqlTest {
    private static final long DAY = 86_400_000L;
    private static final List<Long> users = new ArrayList<>();
    private static final String PREFIX = "lrn_" + UUID.randomUUID().toString().substring(0, 8);
    private final LearningDAO store = new LearningDAO();
    private final AiJobDAO jobs = new AiJobDAO();

    @BeforeAll
    static void configure() {
        ServerConfig config = ServerConfig.current().copy();
        config.set("db.url", System.getProperty("studyconnect.test.mysql.rbac.url"));
        config.set("db.username", System.getProperty("studyconnect.test.mysql.rbac.user", "root"));
        config.setDbPassword(null, true);
        DatabaseConnection.configure(config);
        SchemaFeatures.forget();
    }

    @AfterAll
    static void cleanup() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            for (long id : users) {
                run(connection, "DELETE FROM ai_jobs WHERE user_id = ?", id);
                run(connection, "DELETE FROM users WHERE id = ?", id);
            }
        } finally {
            DatabaseConnection.configure(ServerConfig.current());
            SchemaFeatures.forget();
        }
    }

    private static void run(Connection connection, String sql, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
    }

    private static long newUser(String suffix) throws SQLException {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(PREFIX + suffix);
        dto.setEmail(PREFIX + suffix + "@example.invalid");
        dto.setFullName("Learning test " + suffix);
        long id = new UserDAO().createUser(dto, "1:AAAA:AAAA").getId();
        users.add(id);
        return id;
    }

    private static int count(String sql, long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    @Test
    void schemaIsDetected() throws SQLException {
        assertTrue(SchemaFeatures.aiLearning(), "V14 đã áp dụng");
        assertTrue(SchemaStatus.read().version() >= 14);
    }

    @Test
    void summariesCompleteOnceAndStayPrivate() throws SQLException {
        long an = newUser("s_an");
        long binh = newUser("s_binh");
        LearningStore.Summary summary = store.createSummary(an, "document", 77, "Giáo trình CTDL.pdf", "KEY_POINTS", "vi");
        assertEquals(LearningStore.PENDING, summary.status());
        long job = jobs.create(new AiJobStore.NewJob(PREFIX + "-s1", an, AiJobStore.KIND_SUMMARY, null, null, "summary",
                summary.id()));
        store.setSummaryJob(summary.id(), job);
        String content = "## Ý chính 📘\n- Ngăn xếp: LIFO\n- Công thức: $O(\\log n)$";
        assertTrue(store.completeSummary(summary.id(), LearningStore.READY,
                new LearningStore.SummaryResult(content, 120, 90, 14, 3, true, "qwen"), null));
        assertFalse(store.completeSummary(summary.id(), LearningStore.FAILED, null, "muộn"), "Chỉ hoàn tất một lần");

        LearningStore.Summary found = store.findSummary(summary.id()).orElseThrow();
        assertEquals(content, found.content());
        assertEquals(90, found.pagesCovered());
        assertTrue(found.truncated());
        assertEquals("QUEUED", found.jobStatus());
        assertNotNull(found.completedAt());
        List<LearningStore.Summary> listed = store.summaries(an, 0, 10);
        assertEquals(1, listed.size());
        assertNull(listed.get(0).content(), "Danh sách không tải nội dung dài");
        assertTrue(store.summaries(binh, 0, 10).isEmpty());
        assertFalse(store.deleteSummary(summary.id(), binh));
        assertTrue(store.deleteSummary(summary.id(), an));
    }

    @Test
    void quizzesAttemptsAndAnswers() throws SQLException {
        long an = newUser("q_an");
        long binh = newUser("q_binh");
        LearningStore.Quiz quiz = store.createQuiz(new LearningStore.NewQuiz(an, "Trắc nghiệm: Đồ thị", null, null, null,
                "Đồ thị", "BFS, DFS", null, null, "MIXED", "vi", 3));
        assertTrue(store.completeQuiz(quiz.id(), LearningStore.READY, "qwen", null, List.of(
                new LearningStore.NewQuestion("BFS dùng cấu trúc nào?", List.of("Hàng đợi", "Ngăn xếp", "Cây \"đỏ-đen\""),
                        0, "BFS duyệt theo lớp.", "EASY", 4),
                new LearningStore.NewQuestion("DFS dùng cấu trúc nào?", List.of("Hàng đợi", "Ngăn xếp"), 1, "", "MEDIUM",
                        null))));
        assertFalse(store.completeQuiz(quiz.id(), LearningStore.FAILED, null, "muộn", List.of()));
        List<LearningStore.Question> questions = store.questions(quiz.id());
        assertEquals(2, questions.size());
        assertEquals(List.of("Hàng đợi", "Ngăn xếp", "Cây \"đỏ-đen\""), questions.get(0).options());
        assertEquals(4, questions.get(0).sourcePage());
        assertNull(questions.get(1).sourcePage());
        assertEquals(2, store.findQuiz(quiz.id()).orElseThrow().questionCount());

        LearningStore.Attempt exam = store.createAttempt(quiz.id(), an, "EXAM", 2);
        assertEquals("Trắc nghiệm: Đồ thị", exam.quizTitle());
        long q1 = questions.get(0).id();
        long q2 = questions.get(1).id();
        assertTrue(store.saveAnswer(exam.id(), q1, 1, false, true));
        assertTrue(store.saveAnswer(exam.id(), q1, 0, true, true), "Chế độ kiểm tra cho đổi đáp án");
        assertEquals(0, store.answers(exam.id()).get(0).selectedIndex());
        assertTrue(store.submitAttempt(exam.id(), 1, 75, System.currentTimeMillis()));
        assertFalse(store.submitAttempt(exam.id(), 2, 75, System.currentTimeMillis()), "Chỉ nộp một lần");
        assertFalse(store.saveAnswer(exam.id(), q2, 1, true, true), "Đã nộp thì không ghi đáp án");

        LearningStore.Attempt practice = store.createAttempt(quiz.id(), an, "PRACTICE", 2);
        assertTrue(store.saveAnswer(practice.id(), q2, 1, true, false));
        assertFalse(store.saveAnswer(practice.id(), q2, 0, false, false), "Luyện tập không đổi đáp án");
        assertEquals(practice.id(), store.openAttempt(quiz.id(), an).orElseThrow().id());
        assertTrue(store.openAttempt(quiz.id(), binh).isEmpty());

        Map<Long, LearningStore.QuizScore> scores = store.quizScores(an, List.of(quiz.id()));
        LearningStore.QuizScore score = scores.get(quiz.id());
        assertEquals(1, score.attempts());
        assertEquals(50, score.bestPercent());
        assertEquals(50, score.lastPercent());
        assertEquals(practice.id(), score.openAttemptId());
        assertEquals(2, store.attempts(an, quiz.id(), 0, 10).size());
        assertEquals(2, store.attempts(an, null, 0, 10).size());
        assertTrue(store.attempts(binh, null, 0, 10).isEmpty());

        assertFalse(store.renameQuiz(quiz.id(), binh, "Của Bình"));
        assertTrue(store.renameQuiz(quiz.id(), an, "Ôn tập đồ thị"));
        assertEquals("Ôn tập đồ thị", store.findAttempt(exam.id()).orElseThrow().quizTitle());
        assertFalse(store.deleteQuiz(quiz.id(), binh));
        assertTrue(store.deleteQuiz(quiz.id(), an));
        assertEquals(0, count("SELECT COUNT(*) FROM quiz_attempts WHERE quiz_id = ?", quiz.id()), "Xóa dây chuyền");
        assertEquals(0, count("SELECT COUNT(*) FROM quiz_questions WHERE quiz_id = ?", quiz.id()));
    }

    @Test
    void decksCardsProgressAndStatistics() throws SQLException {
        long an = newUser("d_an");
        long binh = newUser("d_binh");
        long now = System.currentTimeMillis();
        LearningStore.Deck deck = store.createDeck(new LearningStore.NewDeck(an, "Thẻ ghi nhớ: Đệ quy", "TOPIC", null,
                null, null, "Đệ quy", "vi", LearningStore.PENDING));
        assertTrue(store.completeDeck(deck.id(), LearningStore.READY, "qwen", null, List.of(
                new LearningStore.NewCard("Đệ quy", "Hàm tự gọi lại chính nó", "Đệ quy", "EASY", 2),
                new LearningStore.NewCard("Điều kiện dừng", "Trường hợp cơ sở", "Đệ quy", "MEDIUM", null))));
        LearningStore.Card added = store.addCard(deck.id(), new LearningStore.NewCard("Ngăn xếp lời gọi",
                "Call stack 📚", null, null, null), an);
        assertEquals(3, added.position());
        assertTrue(store.updateCard(added.id(), new LearningStore.NewCard("Ngăn xếp lời gọi (call stack)",
                "Lưu khung hàm", "Đệ quy", "HARD", null)));
        assertEquals(3, store.countCards(deck.id()));

        List<LearningStore.Card> cards = store.cards(deck.id(), an);
        assertEquals(3, cards.size());
        assertNull(cards.get(0).progress());
        assertTrue(store.cards(deck.id(), binh).isEmpty(), "Không đọc được bộ thẻ của người khác");
        assertTrue(store.findCard(cards.get(0).id(), binh).isEmpty());

        long first = cards.get(0).id();
        long second = cards.get(1).id();
        store.recordReview(first, an, new LearningStore.Progress(1, 1, now + DAY, "REMEMBERED", 1, 0, now), "REMEMBERED");
        store.recordReview(first, an, new LearningStore.Progress(2, 30, now + 30 * DAY, "REMEMBERED", 2, 0, now),
                "REMEMBERED");
        store.recordReview(second, an, new LearningStore.Progress(0, 0, now - 1000, "FORGOT", 1, 1, now), "FORGOT");
        LearningStore.Progress progress = store.findCard(first, an).orElseThrow().progress();
        assertEquals(30, progress.intervalDays(), "Ghi đè tiến độ, không tạo dòng mới");
        assertEquals(2, progress.reviewCount());

        LearningStore.Deck counted = store.findDeck(deck.id(), now, 21).orElseThrow();
        assertEquals(3, counted.cardCount());
        assertEquals(1, counted.dueCount());
        assertEquals(1, counted.newCount());
        assertEquals(1, counted.masteredCount());
        assertEquals(1, store.decks(an, now, 21, 0, 10).size());

        LearningStore.Totals totals = store.totals(an, now, 21);
        assertEquals(1, totals.decks());
        assertEquals(3, totals.cards());
        assertEquals(1, totals.masteredCards());
        assertEquals(1, totals.dueCards());
        List<LearningStore.Activity> activity = store.activitySince(an, now - DAY);
        assertEquals(3, activity.size());
        assertEquals(2, activity.stream().filter(LearningStore.Activity::positive).count());
        assertEquals(List.of("Đệ quy"), store.recentTopics(an, 5));
        assertTrue(store.recentDocuments(an, 5).isEmpty());

        assertEquals(LearningStore.Preferences.DEFAULT, store.preferences(an));
        store.savePreferences(an, new LearningStore.Preferences(true, "đồ thị, quy hoạch động"));
        store.savePreferences(an, new LearningStore.Preferences(false, "đồ thị"));
        assertEquals(new LearningStore.Preferences(false, "đồ thị"), store.preferences(an));

        assertTrue(store.deleteCard(added.id()));
        assertEquals(2, store.countCards(deck.id()));
        assertFalse(store.deleteDeck(deck.id(), binh));
        assertTrue(store.deleteDeck(deck.id(), an));
        assertEquals(0, count("SELECT COUNT(*) FROM flashcard_reviews WHERE user_id = ?", an), "Xóa dây chuyền");
    }

    @Test
    void restartFailsOnlyOlderPendingRecords() throws Exception {
        long an = newUser("r_an");
        LearningStore.Quiz old = store.createQuiz(new LearningStore.NewQuiz(an, "Cũ", null, null, null, "A", null, null,
                null, "EASY", "vi", 5));
        Thread.sleep(30);
        long boot = System.currentTimeMillis();
        Thread.sleep(30);
        LearningStore.Deck fresh = store.createDeck(new LearningStore.NewDeck(an, "Mới", "TOPIC", null, null, null, "B",
                "vi", LearningStore.PENDING));
        assertTrue(store.failPending("Server khởi động lại", boot) >= 1);
        assertEquals(LearningStore.FAILED, store.findQuiz(old.id()).orElseThrow().status());
        assertEquals(LearningStore.PENDING, store.findDeck(fresh.id(), boot, 21).orElseThrow().status());
    }
}
