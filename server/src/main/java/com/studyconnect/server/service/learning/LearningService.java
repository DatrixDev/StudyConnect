package com.studyconnect.server.service.learning;

import com.studyconnect.common.dto.AiSummaryDTO;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.LearningStatsDTO;
import com.studyconnect.common.dto.LearningStatusDTO;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.server.model.dao.AiConversationStore;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.service.DocumentService;
import com.studyconnect.server.service.ai.AiAccess;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiHealthMonitor;
import com.studyconnect.server.service.ai.AiSettings;

import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * Điểm vào của chức năng "Học tập với Nexora AI" (Giai đoạn 5): tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu và
 * thống kê học tập. Mọi nội dung là của riêng người tạo; Server kiểm tra chủ sở hữu ở từng thao tác.
 */
public final class LearningService {
    static final int DEFAULT_PAGE_SIZE = 30;
    static final int STATS_DAYS = 7;
    static final int STREAK_WINDOW_DAYS = 60;

    private final LearningStore store;
    private final LearningGenerator generator;
    private final QuizService quizzes;
    private final FlashcardService flashcards;
    private final RecommendationService recommendations;
    private final AiJobStore jobs;
    private final AiSettings ai;
    private final Clock clock;

    public LearningService(LearningStore store, LearningGenerator generator, RecommendationService recommendations,
                           AiJobStore jobs, AiSettings ai, Clock clock) {
        this.store = store;
        this.generator = generator;
        this.recommendations = recommendations;
        this.jobs = jobs;
        this.ai = ai;
        this.clock = clock;
        this.quizzes = new QuizService(store, generator, clock);
        this.flashcards = new FlashcardService(store, generator, clock);
    }

    /** Dựng đầy đủ: chia sẻ hàng đợi AI với hội thoại để giới hạn mỗi người dùng tính chung. */
    public static LearningService create(AiSettings ai, LearningSettings settings, LearningStore store, AiJobStore jobs,
                                         AiGateway gateway, AiAccess access, AiConversationStore conversations,
                                         AiRequestGrants grants, AiHealthMonitor health,
                                         RecommendationService.DocumentSource documents, Clock clock) {
        LearningGenerator generator = new LearningGenerator(ai, settings, store, jobs, gateway, access, conversations,
                grants, health, clock);
        RecommendationService recommendations = documents == null ? null
                : new RecommendationService(store, documents, settings, ai, gateway, jobs, grants, clock);
        return new LearningService(store, generator, recommendations, jobs, ai, clock);
    }

    /** Nguồn tài liệu cho gợi ý: đi qua DocumentService để dùng đúng quy tắc hiển thị của thư viện. */
    public static RecommendationService.DocumentSource documentSource(DocumentService documents) {
        return new RecommendationService.DocumentSource() {
            @Override
            public List<DocumentDTO> search(long userId, String subject, String query, int limit) throws SQLException {
                DocumentCommandDTO command = new DocumentCommandDTO();
                command.setScope(DocumentCommandDTO.SCOPE_ALL);
                command.setSubject(cut(subject, DocumentFormats.MAX_SUBJECT_LENGTH));
                command.setQuery(cut(query, DocumentService.MAX_QUERY_LENGTH));
                command.setLimit(limit);
                try {
                    return documents.search(userId, command);
                } catch (IllegalArgumentException invalid) {
                    return List.of();
                }
            }

            @Override
            public Optional<DocumentDTO> visible(long userId, long documentId) throws SQLException {
                try {
                    return Optional.of(documents.get(userId, documentId));
                } catch (NoSuchElementException | PermissionDeniedException | IllegalArgumentException hidden) {
                    return Optional.empty();
                }
            }
        };
    }

    private static String cut(String value, int max) {
        if (value == null) return null;
        String clean = value.strip();
        return clean.length() <= max ? clean : clean.substring(0, max);
    }

    public void setEventSink(LearningGenerator.EventSink sink) {
        generator.setEventSink(sink);
        if (recommendations != null) recommendations.setEventSink(sink);
    }

    public LearningGenerator generator() {
        return generator;
    }

    public QuizService quizzes() {
        return quizzes;
    }

    public FlashcardService flashcards() {
        return flashcards;
    }

    public RecommendationService recommendations() {
        if (recommendations == null) throw new IllegalStateException("Server chưa bật thư viện tài liệu");
        return recommendations;
    }

    public AiGateway gateway() {
        return generator.gateway();
    }

    public void recover() throws SQLException {
        generator.recover();
    }

    // ------------------------------------------------------------------ trạng thái, thống kê

    public LearningStatusDTO status(long userId) throws SQLException {
        LearningStatusDTO status = new LearningStatusDTO();
        String summary = generator.unavailableReason(LearningCommandDTO.KIND_SUMMARY);
        String quiz = generator.unavailableReason(LearningCommandDTO.KIND_QUIZ);
        String flashcard = generator.unavailableReason(LearningCommandDTO.KIND_FLASHCARD);
        status.setSummaryAvailable(summary == null);
        status.setQuizAvailable(quiz == null);
        status.setFlashcardAvailable(flashcard == null);
        status.setSemanticRecommendations(recommendations != null && generator.settings().recommendConfigured());
        status.setMessage(summary != null ? summary : quiz != null ? quiz : flashcard);
        status.setDailyLimit(ai.dailyRequestsPerUser());
        status.setUsedToday(jobs.usageOn(userId, LocalDate.now(clock)));
        status.setMaxPending(ai.maxPendingPerUser());
        return status;
    }

    public LearningStatsDTO stats(long userId) throws SQLException {
        long now = clock.millis();
        ZoneId zone = clock.getZone();
        LocalDate today = LocalDate.now(clock);
        LearningStore.Totals totals = store.totals(userId, now, SpacedRepetition.MASTERED_INTERVAL_DAYS);
        LearningStatsDTO stats = new LearningStatsDTO();
        stats.setSummaries(totals.summaries());
        stats.setQuizzes(totals.quizzes());
        stats.setQuizAttempts(totals.attempts());
        stats.setAveragePercent(totals.averagePercent());
        stats.setBestPercent(totals.bestPercent());
        stats.setDecks(totals.decks());
        stats.setCards(totals.cards());
        stats.setMasteredCards(totals.masteredCards());
        stats.setDueCards(totals.dueCards());

        LocalDate firstStatsDay = today.minusDays(STATS_DAYS - 1L);
        LocalDate firstStreakDay = today.minusDays(STREAK_WINDOW_DAYS - 1L);
        List<LearningStore.Activity> activity = store.activitySince(userId,
                firstStreakDay.atStartOfDay(zone).toInstant().toEpochMilli());
        List<LearningStatsDTO.Day> days = new ArrayList<>();
        for (int index = 0; index < STATS_DAYS; index++) {
            LocalDate day = firstStatsDay.plusDays(index);
            days.add(new LearningStatsDTO.Day(dayLabel(day, today), day.atStartOfDay(zone).toInstant().toEpochMilli()));
        }
        Set<LocalDate> activeDays = new HashSet<>();
        int reviews = 0;
        int remembered = 0;
        for (LearningStore.Activity item : activity) {
            LocalDate day = java.time.Instant.ofEpochMilli(item.at()).atZone(zone).toLocalDate();
            activeDays.add(day);
            if (day.isBefore(firstStatsDay) || day.isAfter(today)) continue;
            LearningStatsDTO.Day bucket = days.get((int) (day.toEpochDay() - firstStatsDay.toEpochDay()));
            if (LearningStore.ACTIVITY_REVIEW.equals(item.kind())) {
                bucket.setReviews(bucket.getReviews() + 1);
                reviews++;
                if (item.positive()) {
                    bucket.setRemembered(bucket.getRemembered() + 1);
                    remembered++;
                }
            } else {
                bucket.setQuizAttempts(bucket.getQuizAttempts() + 1);
            }
        }
        stats.setDays(days);
        stats.setReviewsLast7Days(reviews);
        stats.setAccuracyLast7Days(reviews == 0 ? null : Math.round(remembered * 100f / reviews));
        stats.setActiveDaysStreak(streak(activeDays, today));
        return stats;
    }

    /** Số ngày học liên tiếp tính đến hôm nay (hôm nay chưa học thì tính đến hôm qua). */
    static int streak(Set<LocalDate> activeDays, LocalDate today) {
        LocalDate day = activeDays.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (activeDays.contains(day)) {
            streak++;
            day = day.minusDays(1);
        }
        return streak;
    }

    private static String dayLabel(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Hôm nay";
        String weekday = day.getDayOfWeek() == DayOfWeek.SUNDAY ? "CN" : "T" + (day.getDayOfWeek().getValue() + 1);
        return weekday + " " + String.format("%02d/%02d", day.getDayOfMonth(), day.getMonthValue());
    }

    // ------------------------------------------------------------------ tóm tắt

    public List<AiSummaryDTO> summaries(long userId, LearningCommandDTO command) throws SQLException {
        int[] page = page(command);
        List<AiSummaryDTO> result = new ArrayList<>();
        for (LearningStore.Summary summary : store.summaries(userId, page[0], page[1])) result.add(toDto(summary));
        return result;
    }

    public AiSummaryDTO summary(long userId, long id) throws SQLException {
        return toDto(requireSummary(userId, id));
    }

    public void deleteSummary(long userId, long id) throws SQLException {
        LearningStore.Summary summary = requireSummary(userId, id);
        if (LearningStore.PENDING.equals(summary.status())) generator.cancelJob(summary.jobId());
        if (!store.deleteSummary(id, userId)) throw new NoSuchElementException("Không tìm thấy bản tóm tắt");
    }

    private LearningStore.Summary requireSummary(long userId, long id) throws SQLException {
        if (id <= 0) throw new IllegalArgumentException("Mã bản tóm tắt không hợp lệ");
        return store.findSummary(id).filter(found -> found.userId() == userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bản tóm tắt"));
    }

    static AiSummaryDTO toDto(LearningStore.Summary summary) {
        AiSummaryDTO dto = new AiSummaryDTO();
        dto.setId(summary.id());
        dto.setSource(new LearningSourceDTO(summary.sourceType(), summary.sourceId(), summary.sourceName()));
        dto.setMode(summary.mode());
        dto.setLanguage(summary.language());
        dto.setStatus(summary.status());
        dto.setContent(summary.content());
        dto.setPagesTotal(summary.pagesTotal());
        dto.setPagesCovered(summary.pagesCovered());
        dto.setSections(summary.sections());
        dto.setOcrPages(summary.ocrPages());
        dto.setTruncated(summary.truncated());
        dto.setModel(summary.model());
        dto.setErrorMessage(summary.errorMessage());
        dto.setJobId(summary.jobId());
        dto.setJobStatus(summary.jobStatus());
        dto.setCreatedAt(summary.createdAt());
        dto.setCompletedAt(summary.completedAt());
        return dto;
    }

    // ------------------------------------------------------------------ tiện ích chung

    /** [offset, limit] đã kiểm tra. */
    static int[] page(LearningCommandDTO command) {
        int offset = command == null ? 0 : command.getOffset();
        int limit = command == null || command.getLimit() == 0 ? DEFAULT_PAGE_SIZE : command.getLimit();
        if (offset < 0 || offset > 100_000) throw new IllegalArgumentException("Vị trí trang không hợp lệ");
        if (limit < 1 || limit > LearningCommandDTO.MAX_PAGE_SIZE) throw new IllegalArgumentException("Số mục mỗi trang không hợp lệ");
        return new int[]{offset, limit};
    }

    static String requiredTitle(String title) {
        String clean = LearningGenerator.optionalText(title, LearningCommandDTO.MAX_TITLE_LENGTH, "Tên");
        if (clean == null) throw new IllegalArgumentException("Tên không được để trống");
        return clean;
    }

    static long requireId(Long id, String label) {
        if (id == null || id <= 0) throw new IllegalArgumentException("Mã " + label + " không hợp lệ");
        return id;
    }
}
