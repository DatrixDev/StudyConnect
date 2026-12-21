package com.studyconnect.server.service.learning;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiSummaryDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.dto.LearningStatsDTO;
import com.studyconnect.common.dto.LearningStatusDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.dto.QuizQuestionDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.server.model.dao.AiConversationStore;
import com.studyconnect.server.model.dao.InMemoryAiConversationStore;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.model.dao.InMemoryLearningStore;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.service.ai.AiAccess;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.FakeAiTransport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LearningServiceTest {
    static final long AN = 1;
    static final long BINH = 2;
    static final String SUMMARY_URL = "http://n8n.test/summary";
    static final String QUIZ_URL = "http://n8n.test/quiz";
    static final String CARDS_URL = "http://n8n.test/flashcard";
    static final String RECOMMEND_URL = "http://n8n.test/recommend";


    static final class MutableClock extends Clock {
        private final AtomicLong millis;
        private final ZoneId zone;

        MutableClock(long millis, ZoneId zone) {
            this.millis = new AtomicLong(millis);
            this.zone = zone;
        }

        void advance(long delta) {
            millis.addAndGet(delta);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(millis.get(), zone);
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }
    }

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-20T03:00:00Z").toEpochMilli(),
            ZoneId.of("Asia/Ho_Chi_Minh"));
    private final FakeAiTransport transport = new FakeAiTransport();
    private final InMemoryLearningStore store = new InMemoryLearningStore(clock::millis);
    private final InMemoryAiJobStore jobs = new InMemoryAiJobStore();
    private final InMemoryAiConversationStore conversations = new InMemoryAiConversationStore();
    private final AiRequestGrants grants = AiRequestGrants.getDefault();
    private final List<long[]> eventUsers = new CopyOnWriteArrayList<>();
    private final List<LearningEventDTO> events = new CopyOnWriteArrayList<>();
    private final Map<String, String[]> allowed = new HashMap<>();
    private final Map<Long, DocumentDTO> library = new HashMap<>();
    private final Map<Long, Set<Long>> hiddenFrom = new HashMap<>();
    private AiGateway gateway;
    private LearningService service;

    private final AiAccess access = (userId, type, id) -> {
        String[] value = allowed.get(userId + "|" + type + "|" + id);
        return value == null ? Optional.empty() : Optional.of(new AiAccess.Source(type, id, value[0], value[1]));
    };

    private final RecommendationService.DocumentSource documents = new RecommendationService.DocumentSource() {
        @Override
        public List<DocumentDTO> search(long userId, String subject, String query, int limit) {
            List<DocumentDTO> result = new ArrayList<>();
            for (DocumentDTO document : library.values()) {
                if (!visibleTo(userId, document)) continue;
                if (subject != null && !subject.equalsIgnoreCase(document.getSubject())) continue;
                if (query != null && !document.getTitle().toLowerCase(Locale.ROOT)
                        .contains(query.toLowerCase(Locale.ROOT))) continue;
                result.add(document);
            }
            return result.size() > limit ? result.subList(0, limit) : result;
        }

        @Override
        public Optional<DocumentDTO> visible(long userId, long documentId) {
            DocumentDTO document = library.get(documentId);
            return document != null && visibleTo(userId, document) ? Optional.of(document) : Optional.empty();
        }
    };

    private boolean visibleTo(long userId, DocumentDTO document) {
        return !hiddenFrom.getOrDefault(document.getId(), Set.of()).contains(userId);
    }

    @BeforeEach
    void setUp() {
        allow(AN, LearningCommandDTO.SOURCE_DOCUMENT, 21, "Giáo trình CTDL.pdf", "application/pdf");
        allow(BINH, LearningCommandDTO.SOURCE_DOCUMENT, 22, "Ghi chú riêng của Bình.pdf", "application/pdf");
        service = service(LearningSettings.forTests(SUMMARY_URL, QUIZ_URL, CARDS_URL, ""));
    }

    @AfterEach
    void tearDown() {
        transport.release();
        if (gateway != null) gateway.shutdown();
    }

    private LearningService service(LearningSettings settings) {
        if (gateway != null) gateway.shutdown();
        AiSettings ai = AiSettings.forTests("http://n8n.test/chat", "");
        gateway = new AiGateway(ai, transport);
        LearningService created = LearningService.create(ai, settings, store, jobs, gateway, access, conversations,
                grants, null, documents, clock);
        created.setEventSink((userId, event) -> {
            eventUsers.add(new long[]{userId});
            events.add(event);
        });
        return created;
    }

    private void allow(long userId, String type, long id, String name, String mime) {
        allowed.put(userId + "|" + type + "|" + id, new String[]{name, mime});
    }

    private static <T> T await(Supplier<T> read, java.util.function.Predicate<T> done) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            T value = read.get();
            if (done.test(value)) {
                Thread.sleep(60);
                return read.get();
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Không kết thúc kịp");
    }

    private LearningStore.Summary awaitSummary(long id) throws Exception {
        return await(() -> store.findSummary(id).orElseThrow(), s -> !LearningStore.PENDING.equals(s.status()));
    }

    private LearningStore.Quiz awaitQuiz(long id) throws Exception {
        return await(() -> store.findQuiz(id).orElseThrow(), q -> !LearningStore.PENDING.equals(q.status()));
    }

    private LearningStore.Deck awaitDeck(long id) throws Exception {
        return await(() -> store.findDeck(id, clock.millis(), 21).orElseThrow(),
                d -> !LearningStore.PENDING.equals(d.status()));
    }

    private static JsonObject question(String text, int correct, String... options) {
        JsonObject item = new JsonObject();
        item.addProperty("question", text);
        JsonArray array = new JsonArray();
        for (String option : options) array.add(option);
        item.add("options", array);
        item.addProperty("correctIndex", correct);
        item.addProperty("explanation", "Vì " + options[correct]);
        item.addProperty("difficulty", "EASY");
        return item;
    }

    private static JsonObject quizReply(JsonObject... questions) {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("model", "qwen-test");
        JsonArray array = new JsonArray();
        for (JsonObject question : questions) array.add(question);
        json.add("questions", array);
        return json;
    }

    private static JsonObject cardsReply(int count) {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("model", "qwen-test");
        JsonArray array = new JsonArray();
        for (int index = 1; index <= count; index++) {
            JsonObject card = new JsonObject();
            card.addProperty("front", "Khái niệm " + index);
            card.addProperty("back", "Giải thích " + index);
            card.addProperty("topic", "Đệ quy");
            array.add(card);
        }
        json.add("cards", array);
        return json;
    }

    private static LearningCommandDTO fromDocument(long id) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setSourceType(LearningCommandDTO.SOURCE_DOCUMENT);
        command.setSourceId(id);
        return command;
    }

    private static LearningCommandDTO topic(String topic, int count) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setTopic(topic);
        command.setCount(count);
        return command;
    }



    @Test
    void summarizesADocumentThroughAShortLivedGrant() throws Exception {
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", true);
            json.addProperty("summary", "## Ý chính\n- Danh sách liên kết");
            json.addProperty("model", "qwen-test");
            JsonObject coverage = new JsonObject();
            coverage.addProperty("pagesTotal", 40);
            coverage.addProperty("pagesCovered", 40);
            coverage.addProperty("sections", 7);
            coverage.addProperty("ocrPages", 2);
            json.add("coverage", coverage);
            return json;
        });
        LearningCommandDTO command = fromDocument(21);
        command.setMode(LearningCommandDTO.SUMMARY_KEY_POINTS);
        LearningEventDTO queued = service.generator().summarize(AN, command);
        assertEquals(AiJobEventDTO.QUEUED, queued.getStatus());
        assertEquals(LearningCommandDTO.KIND_SUMMARY, queued.getKind());

        LearningStore.Summary summary = awaitSummary(queued.getId());
        assertEquals(LearningStore.READY, summary.status());
        AiSummaryDTO dto = service.summary(AN, summary.id());
        assertEquals("## Ý chính\n- Danh sách liên kết", dto.getContent());
        assertEquals(40, dto.getPagesCovered());
        assertEquals(2, dto.getOcrPages());
        assertEquals("Giáo trình CTDL.pdf", dto.getSource().getName());

        JsonObject payload = transport.bodies().get(0);
        assertEquals(SUMMARY_URL, transport.urls().get(0));
        assertEquals(3, payload.get("version").getAsInt());
        assertEquals("summary", payload.get("kind").getAsString());
        assertEquals("KEY_POINTS", payload.get("mode").getAsString());
        assertEquals("vi", payload.get("language").getAsString());
        assertEquals(21, payload.getAsJsonObject("source").get("id").getAsLong());
        assertFalse(payload.has("text"));
        String grant = payload.get("grantToken").getAsString();
        assertTrue(grants.find(grant).isEmpty(), "Grant bị thu hồi khi xong");

        assertTrue(events.stream().anyMatch(e -> AiJobEventDTO.RUNNING.equals(e.getStatus())));
        assertTrue(events.stream().anyMatch(e -> AiJobEventDTO.COMPLETED.equals(e.getStatus())
                && e.getId() == summary.id()));
        assertTrue(eventUsers.stream().allMatch(user -> user[0] == AN), "Sự kiện chỉ gửi cho chủ yêu cầu");
        assertEquals(1, jobs.usageOn(AN, LocalDate.now(clock)), "Tính vào hạn mức AI trong ngày");
        assertEquals("COMPLETED", jobs.find(summary.jobId()).orElseThrow().status());

        assertThrows(NoSuchElementException.class, () -> service.summary(BINH, summary.id()));
        assertThrows(NoSuchElementException.class, () -> service.deleteSummary(BINH, summary.id()));
        service.deleteSummary(AN, summary.id());
        assertTrue(service.summaries(AN, null).isEmpty());
    }

    @Test
    void refusesSourcesTheUserCannotUse() throws Exception {
        assertThrows(PermissionDeniedException.class, () -> service.generator().summarize(AN, fromDocument(22)));
        LearningCommandDTO badMode = fromDocument(21);
        badMode.setMode("EVERYTHING");
        assertThrows(IllegalArgumentException.class, () -> service.generator().summarize(AN, badMode));
        LearningCommandDTO noSource = new LearningCommandDTO();
        assertThrows(IllegalArgumentException.class, () -> service.generator().summarize(AN, noSource));
        LearningCommandDTO pages = topic("Đồ thị", 5);
        pages.setPageFrom(3);
        assertThrows(IllegalArgumentException.class, () -> service.generator().generateQuiz(AN, pages),
                "Chỉ chọn trang khi dùng tài liệu");
        LearningCommandDTO reversed = fromDocument(21);
        reversed.setPageFrom(9);
        reversed.setPageTo(2);
        assertThrows(IllegalArgumentException.class, () -> service.generator().generateQuiz(AN, reversed));
        assertThrows(IllegalArgumentException.class, () -> service.generator().generateQuiz(AN, topic("Đồ thị", 31)));
        assertThrows(IllegalArgumentException.class,
                () -> service.generator().generateQuiz(AN, topic("x".repeat(201), 5)));
        assertTrue(transport.bodies().isEmpty(), "Không gọi AI khi yêu cầu không hợp lệ");
        assertTrue(store.quizzes(AN, 0, 10).isEmpty());
        assertTrue(store.summaries(AN, 0, 10).isEmpty());
    }

    @Test
    void reportsWhichGeneratorsAreConfigured() throws Exception {
        service = service(LearningSettings.forTests(SUMMARY_URL, "", CARDS_URL, ""));
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.generator().generateQuiz(AN, topic("Đồ thị", 5)));
        assertTrue(error.getMessage().contains("chưa được cấu hình"));
        LearningStatusDTO status = service.status(AN);
        assertTrue(status.isSummaryAvailable());
        assertFalse(status.isQuizAvailable());
        assertTrue(status.isFlashcardAvailable());
        assertFalse(status.isSemanticRecommendations());
        assertNotNull(status.getMessage());
        assertEquals(200, status.getDailyLimit());
        assertEquals(0, status.getUsedToday());
    }

    @Test
    void dailyQuotaIsSharedWithChat() {
        for (int index = 0; index < 200; index++) jobs.recordRequest(AN, LocalDate.now(clock), "CHAT");
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.generator().generateFlashcards(AN, topic("Đệ quy", 5)));
        assertTrue(error.getMessage().contains("hết"));
        assertTrue(transport.bodies().isEmpty());
    }



    private QuizDTO readyQuiz(long userId) throws Exception {
        transport.then(body -> quizReply(
                question("Stack hoạt động theo nguyên tắc nào?", 0, "LIFO", "FIFO", "Ngẫu nhiên"),
                question("Queue lấy phần tử ở đâu?", 1, "Cuối", "Đầu"),
                question("Độ phức tạp truy cập mảng theo chỉ số?", 2, "O(n)", "O(log n)", "O(1)")));
        LearningCommandDTO command = topic("Cấu trúc dữ liệu", 3);
        command.setDifficulty(LearningCommandDTO.DIFFICULTY_EASY);
        LearningEventDTO queued = service.generator().generateQuiz(userId, command);
        assertEquals(LearningStore.READY, awaitQuiz(queued.getId()).status());
        return service.quizzes().get(userId, queued.getId());
    }

    @Test
    void examModeKeepsAnswersHiddenUntilSubmitAndGradesOnTheServer() throws Exception {
        QuizDTO quiz = readyQuiz(AN);
        JsonObject payload = transport.bodies().get(0);
        assertEquals(QUIZ_URL, transport.urls().get(0));
        assertEquals("Cấu trúc dữ liệu", payload.get("topic").getAsString());
        assertEquals(3, payload.get("count").getAsInt());
        assertEquals("EASY", payload.get("difficulty").getAsString());
        assertFalse(payload.has("grantToken"), "Tạo theo chủ đề không cần đọc tệp");
        assertEquals("Trắc nghiệm: Cấu trúc dữ liệu", quiz.getTitle());
        assertEquals(3, quiz.getQuestions().size());
        for (QuizQuestionDTO question : quiz.getQuestions()) {
            assertNull(question.getCorrectIndex(), "QUIZ_GET không gửi đáp án");
            assertNull(question.getExplanation());
        }
        long q1 = quiz.getQuestions().get(0).getId();
        long q2 = quiz.getQuestions().get(1).getId();

        QuizAttemptDTO attempt = service.quizzes().start(AN, quiz.getId(), LearningCommandDTO.QUIZ_EXAM);
        assertEquals(QuizAttemptDTO.IN_PROGRESS, attempt.getStatus());
        assertEquals(3, attempt.getTotal());
        assertNull(attempt.getScore());
        QuizAttemptDTO answered = service.quizzes().answer(AN, attempt.getId(), q1, 1);
        answered = service.quizzes().answer(AN, attempt.getId(), q1, 0);
        assertEquals(0, answered.answerFor(q1).getSelectedIndex(), "Chế độ kiểm tra cho đổi đáp án trước khi nộp");
        assertNull(answered.answerFor(q1).getCorrect(), "Chưa nộp thì không cho biết đúng/sai");
        assertTrue(answered.getQuestions().stream().allMatch(q -> q.getCorrectIndex() == null));
        service.quizzes().answer(AN, attempt.getId(), q2, 0);
        assertEquals(attempt.getId(), service.quizzes().start(AN, quiz.getId(), LearningCommandDTO.QUIZ_EXAM).getId(),
                "Bắt đầu lại khi chưa nộp thì tiếp tục lần đang làm");

        clock.advance(95_000);
        QuizAttemptDTO submitted = service.quizzes().submit(AN, attempt.getId());
        assertEquals(QuizAttemptDTO.SUBMITTED, submitted.getStatus());
        assertEquals(1, submitted.getScore(), "Câu 2 sai, câu 3 bỏ trống tính sai");
        assertEquals(33, submitted.percent());
        assertEquals(95, submitted.getDurationSeconds());
        assertTrue(submitted.getQuestions().stream().allMatch(q -> q.getCorrectIndex() != null && q.getExplanation() != null));
        assertTrue(submitted.answerFor(q1).getCorrect());
        assertFalse(submitted.answerFor(q2).getCorrect());

        assertThrows(IllegalStateException.class, () -> service.quizzes().submit(AN, attempt.getId()));
        assertThrows(IllegalStateException.class, () -> service.quizzes().answer(AN, attempt.getId(), q2, 1));

        QuizAttemptDTO retake = service.quizzes().start(AN, quiz.getId(), LearningCommandDTO.QUIZ_EXAM);
        assertNotEquals(attempt.getId(), retake.getId(), "Làm lại tạo lần làm mới");
        assertTrue(retake.getAnswers().isEmpty());
        QuizDTO listed = service.quizzes().list(AN, null).get(0);
        assertEquals(1, listed.getAttempts());
        assertEquals(33, listed.getBestPercent());
        assertEquals(retake.getId(), listed.getOpenAttemptId());
        LearningCommandDTO history = new LearningCommandDTO();
        history.setId(quiz.getId());
        assertEquals(2, service.quizzes().attempts(AN, history).size());

        assertThrows(NoSuchElementException.class, () -> service.quizzes().get(BINH, quiz.getId()));
        assertThrows(NoSuchElementException.class, () -> service.quizzes().attempt(BINH, attempt.getId()));
        assertThrows(NoSuchElementException.class, () -> service.quizzes().start(BINH, quiz.getId(), null));
        assertThrows(NoSuchElementException.class, () -> service.quizzes().attempts(BINH, history));
    }

    @Test
    void practiceModeRevealsOnlyAnsweredQuestionsAndLocksThem() throws Exception {
        QuizDTO quiz = readyQuiz(AN);
        long q1 = quiz.getQuestions().get(0).getId();
        long q2 = quiz.getQuestions().get(1).getId();
        QuizAttemptDTO attempt = service.quizzes().start(AN, quiz.getId(), LearningCommandDTO.QUIZ_PRACTICE);
        QuizAttemptDTO afterFirst = service.quizzes().answer(AN, attempt.getId(), q1, 2);
        QuizQuestionDTO first = afterFirst.getQuestions().get(0);
        assertEquals(0, first.getCorrectIndex(), "Luyện tập: xem đáp án ngay sau khi trả lời");
        assertEquals("Vì LIFO", first.getExplanation());
        assertFalse(afterFirst.answerFor(q1).getCorrect());
        assertNull(afterFirst.getQuestions().get(1).getCorrectIndex(), "Câu chưa trả lời vẫn ẩn đáp án");
        assertThrows(IllegalStateException.class, () -> service.quizzes().answer(AN, attempt.getId(), q1, 0),
                "Đã xem đáp án thì không đổi được");
        assertThrows(IllegalArgumentException.class, () -> service.quizzes().answer(AN, attempt.getId(), q2, 5));
        assertThrows(IllegalArgumentException.class, () -> service.quizzes().answer(AN, attempt.getId(), q2, null));
        assertThrows(NoSuchElementException.class, () -> service.quizzes().answer(AN, attempt.getId(), 99_999L, 0));
        assertThrows(IllegalArgumentException.class, () -> service.quizzes().start(AN, quiz.getId(), "OPEN_BOOK"));

        service.quizzes().rename(AN, quiz.getId(), "  Ôn tập giữa kỳ ");
        assertEquals("Ôn tập giữa kỳ", service.quizzes().get(AN, quiz.getId()).getTitle());
        assertThrows(IllegalArgumentException.class, () -> service.quizzes().rename(AN, quiz.getId(), " "));
        assertThrows(NoSuchElementException.class, () -> service.quizzes().rename(BINH, quiz.getId(), "x"));
        service.quizzes().delete(AN, quiz.getId());
        assertThrows(NoSuchElementException.class, () -> service.quizzes().attempt(AN, attempt.getId()));
    }

    @Test
    void quizFailsClearlyWhenTheModelReturnsTooFewValidQuestions() throws Exception {
        transport.then(body -> quizReply(question("Câu hợp lệ duy nhất?", 0, "Có", "Không")));
        LearningEventDTO queued = service.generator().generateQuiz(AN, topic("Đồ thị", 10));
        LearningStore.Quiz quiz = awaitQuiz(queued.getId());
        assertEquals(LearningStore.FAILED, quiz.status());
        assertTrue(quiz.errorMessage().contains("1/10"), quiz.errorMessage());
        assertEquals(0, quiz.questionCount());
        assertTrue(store.questions(quiz.id()).isEmpty(), "Không lưu đề thiếu câu");
        assertThrows(IllegalStateException.class, () -> service.quizzes().start(AN, quiz.id(), null));
        assertEquals("FAILED", jobs.find(quiz.jobId()).orElseThrow().status());
        assertTrue(events.stream().anyMatch(e -> AiJobEventDTO.FAILED.equals(e.getStatus())
                && e.getMessage().contains("1/10")));
    }



    @Test
    void flashcardsFromAConversationUseOnlyItsFinishedMessages() throws Exception {
        AiConversationStore.Conversation conversation = conversations.create(AN, "Đệ quy", null, null, null);
        conversations.addMessage(new AiConversationStore.NewMessage(conversation.id(), AiMessageDTO.ROLE_USER,
                "Đệ quy là gì?", AiMessageDTO.COMPLETED, null, null, null));
        conversations.addMessage(new AiConversationStore.NewMessage(conversation.id(), AiMessageDTO.ROLE_ASSISTANT,
                "Hàm tự gọi lại chính nó, cần điều kiện dừng.", AiMessageDTO.COMPLETED, null, null, null));
        conversations.addMessage(new AiConversationStore.NewMessage(conversation.id(), AiMessageDTO.ROLE_ASSISTANT,
                "đang soạn dở", AiMessageDTO.PENDING, null, null, null));
        transport.then(body -> cardsReply(3));

        LearningCommandDTO command = new LearningCommandDTO();
        command.setSourceType(LearningCommandDTO.SOURCE_CONVERSATION);
        command.setSourceId(conversation.id());
        command.setCount(3);
        LearningEventDTO queued = service.generator().generateFlashcards(AN, command);
        LearningStore.Deck deck = awaitDeck(queued.getId());
        assertEquals(LearningStore.READY, deck.status());
        assertEquals(LearningCommandDTO.CARDS_CONVERSATION, deck.kind());

        JsonObject payload = transport.bodies().get(0);
        assertEquals(CARDS_URL, transport.urls().get(0));
        String text = payload.get("text").getAsString();
        assertTrue(text.startsWith("Người học: Đệ quy là gì?"), text);
        assertTrue(text.contains("Nexora: Hàm tự gọi lại chính nó"));
        assertFalse(text.contains("đang soạn dở"));
        assertFalse(payload.has("grantToken"));
        assertEquals("CONVERSATION", payload.get("cardKind").getAsString());

        FlashcardDeckDTO dto = service.flashcards().get(AN, deck.id());
        assertEquals(3, dto.getCards().size());
        assertEquals(3, dto.getNewCount());
        assertEquals("Thẻ ghi nhớ: Đệ quy", dto.getTitle());

        assertThrows(NoSuchElementException.class, () -> service.generator().generateFlashcards(BINH, command),
                "Không dùng được hội thoại của người khác");
        LearningCommandDTO wrongKind = topic("Đệ quy", 5);
        wrongKind.setCardKind(LearningCommandDTO.CARDS_CONVERSATION);
        assertThrows(IllegalArgumentException.class, () -> service.generator().generateFlashcards(AN, wrongKind));
    }

    @Test
    void reviewsFollowTheScheduleAndOnlyTheOwnerCanStudy() throws Exception {
        LearningCommandDTO create = new LearningCommandDTO();
        create.setTitle("Từ vựng tiếng Nhật");
        create.setCardKind(LearningCommandDTO.CARDS_VOCABULARY);
        create.setLanguage("ja");
        FlashcardDeckDTO deck = service.flashcards().create(AN, create);
        assertEquals(LearningStore.READY, deck.getStatus());

        FlashcardDTO first = service.flashcards().save(AN, card(deck.getId(), null, "水", "nước"));
        FlashcardDTO second = service.flashcards().save(AN, card(deck.getId(), null, "火", "lửa"));
        assertEquals(2, second.getPosition());
        FlashcardDTO edited = service.flashcards().save(AN, card(null, second.getId(), "火 (ひ)", "lửa"));
        assertEquals("火 (ひ)", edited.getFront());

        long now = clock.millis();
        FlashcardDTO remembered = service.flashcards().review(AN, first.getId(), "remembered");
        assertEquals(1, remembered.getIntervalDays());
        assertEquals(now + SpacedRepetition.DAY_MILLIS, remembered.getDueAt());
        FlashcardDTO forgot = service.flashcards().review(AN, second.getId(), LearningCommandDTO.REVIEW_FORGOT);
        assertEquals(1, forgot.getLapseCount());
        FlashcardDeckDTO progress = service.flashcards().get(AN, deck.getId());
        assertEquals(0, progress.getNewCount());
        assertEquals(0, progress.getDueCount());
        clock.advance(SpacedRepetition.RELEARN_DELAY_MILLIS + 1);
        assertEquals(1, service.flashcards().get(AN, deck.getId()).getDueCount(), "Thẻ quên quay lại sau 10 phút");

        LearningStatsDTO stats = service.stats(AN);
        assertEquals(2, stats.getReviewsLast7Days());
        assertEquals(50, stats.getAccuracyLast7Days());
        assertEquals(1, stats.getActiveDaysStreak());
        assertEquals(2, stats.getCards());
        assertEquals(1, stats.getDecks());
        assertEquals(7, stats.getDays().size());
        assertEquals("Hôm nay", stats.getDays().get(6).getLabel());
        assertEquals(2, stats.getDays().get(6).getReviews());

        assertThrows(NoSuchElementException.class, () -> service.flashcards().review(BINH, first.getId(),
                LearningCommandDTO.REVIEW_REMEMBERED));
        assertThrows(NoSuchElementException.class, () -> service.flashcards().save(BINH, card(deck.getId(), null, "a", "b")));
        assertThrows(NoSuchElementException.class, () -> service.flashcards().get(BINH, deck.getId()));
        assertThrows(IllegalArgumentException.class, () -> service.flashcards().review(AN, first.getId(), "MAYBE"));
        assertThrows(IllegalArgumentException.class, () -> service.flashcards().save(AN, card(deck.getId(), null, " ", "b")));
        LearningCommandDTO mixed = card(deck.getId(), null, "a", "b");
        mixed.setDifficulty(LearningCommandDTO.DIFFICULTY_MIXED);
        assertThrows(IllegalArgumentException.class, () -> service.flashcards().save(AN, mixed));
        LearningCommandDTO documentDeck = new LearningCommandDTO();
        documentDeck.setTitle("x");
        documentDeck.setCardKind(LearningCommandDTO.CARDS_DOCUMENT);
        assertThrows(IllegalArgumentException.class, () -> service.flashcards().create(AN, documentDeck),
                "Bộ thẻ từ tài liệu chỉ tạo bằng AI");

        service.flashcards().deleteCard(AN, first.getId());
        assertEquals(1, service.flashcards().get(AN, deck.getId()).getCardCount());
        service.flashcards().delete(AN, deck.getId());
        assertTrue(service.flashcards().list(AN, null).isEmpty());
    }

    private static LearningCommandDTO card(Long deckId, Long cardId, String front, String back) {
        LearningCommandDTO command = new LearningCommandDTO();
        command.setId(deckId);
        command.setCardId(cardId);
        command.setFront(front);
        command.setBack(back);
        return command;
    }



    @Test
    void cancellingAPendingRequestClosesItsRecord() throws Exception {
        transport.hold();
        LearningEventDTO queued = service.generator().generateFlashcards(AN, topic("Đệ quy", 5));
        assertTrue(transport.awaitEntered(5000));
        assertThrows(NoSuchElementException.class,
                () -> service.generator().cancel(BINH, LearningCommandDTO.KIND_FLASHCARD, queued.getId()));
        LearningEventDTO cancelled = service.generator().cancel(AN, "flashcard", queued.getId());
        assertEquals(AiJobEventDTO.CANCELLED, cancelled.getStatus());
        LearningStore.Deck deck = awaitDeck(queued.getId());
        assertEquals(LearningStore.CANCELLED, deck.status());
        assertThrows(IllegalStateException.class,
                () -> service.generator().cancel(AN, LearningCommandDTO.KIND_FLASHCARD, queued.getId()));
        assertThrows(IllegalArgumentException.class, () -> service.generator().cancel(AN, "VIDEO", queued.getId()));
    }

    @Test
    void deletingAPendingQuizCancelsItsJob() throws Exception {
        transport.hold();
        LearningEventDTO queued = service.generator().generateQuiz(AN, topic("Đồ thị", 5));
        assertTrue(transport.awaitEntered(5000));
        service.quizzes().delete(AN, queued.getId());
        assertTrue(store.findQuiz(queued.getId()).isEmpty());
        String status = await(() -> jobs.find(queued.getJobId()).orElseThrow().status(),
                value -> "CANCELLED".equals(value));
        assertEquals("CANCELLED", status);
    }

    @Test
    void restartFailsOnlyRecordsFromThePreviousRun() throws Exception {
        LearningStore.Quiz old = store.createQuiz(new LearningStore.NewQuiz(AN, "Cũ", null, null, null, "Đồ thị", null,
                null, null, "EASY", "vi", 5));
        store.backdate(clock.millis() - 60_000);
        clock.advance(1_000);
        service = service(LearningSettings.forTests(SUMMARY_URL, QUIZ_URL, CARDS_URL, ""));
        LearningStore.Quiz fresh = store.createQuiz(new LearningStore.NewQuiz(AN, "Mới", null, null, null, "Cây", null,
                null, null, "EASY", "vi", 5));
        service.recover();
        assertEquals(LearningStore.FAILED, store.findQuiz(old.id()).orElseThrow().status());
        assertEquals(LearningGenerator.RESTART_MESSAGE, store.findQuiz(old.id()).orElseThrow().errorMessage());
        assertEquals(LearningStore.PENDING, store.findQuiz(fresh.id()).orElseThrow().status(),
                "Bản ghi tạo sau khi khởi động không bị đánh dấu lỗi");
    }

    @Test
    void streakCountsConsecutiveDays() {
        LocalDate today = LocalDate.of(2026, 12, 20);
        assertEquals(0, LearningService.streak(Set.of(), today));
        assertEquals(3, LearningService.streak(Set.of(today, today.minusDays(1), today.minusDays(2),
                today.minusDays(4)), today));
        assertEquals(2, LearningService.streak(Set.of(today.minusDays(1), today.minusDays(2)), today),
                "Hôm nay chưa học vẫn giữ chuỗi đến hôm qua");
        assertEquals(0, LearningService.streak(new HashSet<>(List.of(today.minusDays(2))), today));
    }



    private DocumentDTO document(long id, String title, String subject, long uploader, int downloads) {
        DocumentDTO document = new DocumentDTO();
        document.setId(id);
        document.setTitle(title);
        document.setSubject(subject);
        document.setUploaderId(uploader);
        document.setUploaderName("Người dùng " + uploader);
        document.setDownloadCount(downloads);
        document.setStatus(DocumentDTO.ACTIVE);
        document.setExtension("pdf");
        document.setCreatedAt(clock.millis() - 60L * 86_400_000L);
        library.put(id, document);
        return document;
    }

    private void seedLibrary() {
        document(101, "Danh sách liên kết", "CTDL", BINH, 50);
        document(102, "Bài giảng của An", "CTDL", AN, 80);
        document(103, "Giải tích 1", "Toán", BINH, 5);
        document(104, "Cây nhị phân", "CTDL", BINH, 1);
        document(105, "Tài liệu nhóm kín về đồ thị", "CTDL", BINH, 90);
        hiddenFrom.put(105L, Set.of(AN));
    }

    @Test
    void recommendationsRequireRelevantSubjectsOrInterestsWhenSemanticSearchIsOff() throws Exception {
        seedLibrary();
        document(106, "Tài liệu vật lý mới", "Vật lý", BINH, 10_000).setCreatedAt(clock.millis());
        RecommendationDTO result = service.recommendations().list(AN);
        assertEquals(RecommendationDTO.SEMANTIC_OFF, result.getSemanticState());
        List<Long> ids = result.getItems().stream().map(RecommendationDTO.Item::getDocumentId).toList();
        assertTrue(ids.isEmpty(), "Mới đăng hoặc phổ biến chưa đủ để gợi ý khi không có tín hiệu liên quan");

        LearningCommandDTO preferences = new LearningCommandDTO();
        preferences.setUseHistory(true);
        preferences.setInterests("giải tích");
        service.recommendations().updatePreferences(AN, preferences);
        store.setRecentDocuments(AN, List.of(104L, 105L));
        result = service.recommendations().list(AN);
        ids = result.getItems().stream().map(RecommendationDTO.Item::getDocumentId).toList();
        assertEquals(List.of(102L, 101L, 103L), ids,
                "Giữ tài liệu liên quan của chính mình; loại tài liệu đã xem, không có quyền xem hoặc không liên quan");
        assertEquals(RecommendationDTO.REASON_SUBJECT, result.getItems().get(0).getReason());
        assertTrue(result.getItems().get(0).getReasonText().contains("CTDL"));
        assertEquals(RecommendationDTO.REASON_INTEREST, result.getItems().get(2).getReason());
        assertTrue(transport.bodies().isEmpty(), "Không dùng AI cho phần thống kê");

        LearningCommandDTO tooLong = new LearningCommandDTO();
        tooLong.setInterests("x".repeat(301));
        assertThrows(IllegalArgumentException.class, () -> service.recommendations().updatePreferences(AN, tooLong));
    }

    @Test
    void semanticRecommendationsRunInTheBackgroundAndAreRecheckedForAccess() throws Exception {
        seedLibrary();
        service = service(LearningSettings.forTests(SUMMARY_URL, QUIZ_URL, CARDS_URL, RECOMMEND_URL));
        LearningCommandDTO preferences = new LearningCommandDTO();
        preferences.setUseHistory(false);
        preferences.setInterests("đồ thị; quy hoạch động");
        service.recommendations().updatePreferences(AN, preferences);
        store.setRecentDocuments(AN, List.of(104L));
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", true);
            JsonArray found = new JsonArray();
            for (long[] pair : new long[][]{{105, 95}, {103, 90}, {102, 80}}) {
                JsonObject item = new JsonObject();
                item.addProperty("id", pair[0]);
                item.addProperty("score", pair[1] / 100.0);
                found.add(item);
            }
            json.add("documents", found);
            return json;
        });

        RecommendationDTO first = service.recommendations().list(AN);
        assertEquals(RecommendationDTO.SEMANTIC_PENDING, first.getSemanticState());
        await(() -> events.stream().anyMatch(e -> LearningCommandDTO.KIND_RECOMMENDATION.equals(e.getKind())), done -> done);
        JsonObject payload = transport.bodies().get(0);
        assertEquals(RECOMMEND_URL, transport.urls().get(0));
        assertEquals("đồ thị; quy hoạch động", payload.get("profile").getAsString(),
                "Không bật dùng lịch sử thì không gửi tên tài liệu đã xem");
        assertTrue(grants.find(payload.get("grantToken").getAsString()).isEmpty());

        RecommendationDTO second = service.recommendations().list(AN);
        assertEquals(RecommendationDTO.SEMANTIC_READY, second.getSemanticState());
        List<Long> ids = second.getItems().stream().map(RecommendationDTO.Item::getDocumentId).toList();
        assertEquals(List.of(102L, 103L), ids,
                "Tài liệu của chính mình được xếp hạng theo cùng điểm semantic và độ phổ biến");
        assertEquals(RecommendationDTO.REASON_SIMILAR, second.getItems().get(0).getReason());
        assertFalse(ids.contains(105L), "Kết quả AI vẫn phải qua kiểm tra quyền xem");
        assertTrue(ids.contains(102L), "Tài liệu liên quan của chính mình vẫn được phép gợi ý");
        assertEquals(0, payload.getAsJsonArray("exclude").size(), "Không dùng lịch sử khi người dùng đã tắt");

        hiddenFrom.put(103L, Set.of(AN));
        RecommendationDTO accessChanged = service.recommendations().list(AN);
        assertEquals(List.of(102L), accessChanged.getItems().stream()
                .map(RecommendationDTO.Item::getDocumentId).toList(), "Kiểm tra lại quyền xem cả với cache semantic");
        library.get(102L).setStatus(DocumentDTO.HIDDEN);
        assertTrue(service.recommendations().list(AN).getItems().isEmpty(),
                "Tài liệu của chính mình cũng phải đang ACTIVE");
        assertEquals(1, transport.bodies().size(), "Dùng lại kết quả trong bộ nhớ");

        LearningStatusDTO status = service.status(AN);
        assertTrue(status.isSemanticRecommendations());
    }

    @Test
    void semanticScoresDoNotOverrideHistoryExclusionsOrDocumentStatus() throws Exception {
        seedLibrary();
        document(106, "Ghi chú CTDL đã xóa", "CTDL", AN, 100).setStatus(DocumentDTO.DELETED);
        service = service(LearningSettings.forTests(SUMMARY_URL, QUIZ_URL, CARDS_URL, RECOMMEND_URL));
        LearningCommandDTO preferences = new LearningCommandDTO();
        preferences.setUseHistory(true);
        preferences.setInterests("CTDL");
        service.recommendations().updatePreferences(AN, preferences);
        store.setRecentDocuments(AN, List.of(104L));
        transport.then(body -> {
            JsonObject response = new JsonObject();
            response.addProperty("success", true);
            JsonArray found = new JsonArray();
            for (long id : new long[]{104, 105, 106, 102}) {
                JsonObject item = new JsonObject();
                item.addProperty("id", id);
                item.addProperty("score", 1.0);
                found.add(item);
            }
            response.add("documents", found);
            return response;
        });
        assertEquals(RecommendationDTO.SEMANTIC_PENDING, service.recommendations().list(AN).getSemanticState());
        await(() -> events.stream().anyMatch(e -> LearningCommandDTO.KIND_RECOMMENDATION.equals(e.getKind())),
                done -> done);
        JsonArray excluded = transport.bodies().get(0).getAsJsonArray("exclude");
        assertEquals(1, excluded.size());
        assertEquals(104L, excluded.get(0).getAsLong());
        RecommendationDTO ready = service.recommendations().list(AN);
        assertEquals(RecommendationDTO.SEMANTIC_READY, ready.getSemanticState());
        assertEquals(List.of(102L, 101L), ready.getItems().stream()
                .map(RecommendationDTO.Item::getDocumentId).toList(),
                "Điểm AI cao không vượt qua danh sách loại trừ, quyền xem hoặc trạng thái tài liệu");
    }
}
