package com.studyconnect.server.model.dao;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** InsightStore trong bộ nhớ cho test: dữ liệu bằng chứng và số liệu sự kiện do test đặt sẵn. */
public class InMemoryInsightStore implements InsightStore {
    private final LongSupplier clock;
    private final AtomicLong ids = new AtomicLong();
    public final Map<Long, ReportContext> reports = new HashMap<>();
    public final Map<String, ContentSnapshot> contents = new HashMap<>();
    public final Map<String, ReportStats> stats = new HashMap<>();
    public final Map<Long, OwnerProfile> owners = new HashMap<>();
    public final Map<Long, OwnerActivity> activities = new HashMap<>();
    public final Map<Long, List<OwnerItem>> items = new HashMap<>();
    public final Map<Long, Decision> decisions = new HashMap<>();
    private final Map<Long, Review> reviews = new LinkedHashMap<>();
    private final Map<Long, SecurityReport> securityReports = new LinkedHashMap<>();

    // Số liệu sự kiện: khóa là danh sách loại sự kiện nối bằng dấu phẩy.
    public final Map<String, List<SourceCount>> byIp = new HashMap<>();
    public final Map<String, List<SourceCount>> byLogin = new HashMap<>();
    public final Map<String, List<SourceCount>> byUser = new HashMap<>();
    public final Map<String, List<EventRow>> eventRows = new HashMap<>();
    public final List<SourceCount> successAfterFailures = new ArrayList<>();
    public final List<NewIpLogin> newIpLogins = new ArrayList<>();
    public final List<EventCount> eventCounts = new ArrayList<>();
    /** Ghi lại ngưỡng tối thiểu được hỏi cho từng truy vấn (để kiểm tra luật dùng đúng ngưỡng). */
    public final Map<String, Integer> minimums = new HashMap<>();
    public volatile long lastSince;

    public InMemoryInsightStore(LongSupplier clock) {
        this.clock = clock;
    }

    private static String key(List<String> types) {
        return String.join(",", types);
    }

    // ------------------------------------------------------------------ bằng chứng

    @Override
    public synchronized Optional<ReportContext> report(long reportId) {
        return Optional.ofNullable(reports.get(reportId));
    }

    @Override
    public synchronized ReportStats reportStats(String targetType, long targetId) {
        return stats.getOrDefault(targetType + "|" + targetId, new ReportStats(1, 1, 1, Map.of()));
    }

    @Override
    public synchronized Optional<OwnerProfile> owner(long userId) {
        return Optional.ofNullable(owners.get(userId));
    }

    @Override
    public synchronized OwnerActivity ownerActivity(long userId, String targetType, long targetId) {
        return activities.getOrDefault(userId, new OwnerActivity(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
    }

    @Override
    public synchronized Optional<ContentSnapshot> content(String targetType, long targetId) {
        return Optional.ofNullable(contents.get(targetType + "|" + targetId));
    }

    @Override
    public synchronized List<OwnerItem> recentItems(long userId, int limit) {
        List<OwnerItem> list = items.getOrDefault(userId, List.of());
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    // ------------------------------------------------------------------ đề xuất

    @Override
    public synchronized long createReview(NewReview review) {
        long id = ids.incrementAndGet();
        reviews.put(id, new Review(id, review.reportId(), review.targetType(), review.targetId(), review.requestedBy(),
                "user" + review.requestedBy(), PENDING, null, null, null, null, null, null, review.signalsJson(), null,
                null, null, null, clock.getAsLong(), null, null));
        return id;
    }

    @Override
    public synchronized void attachReviewJob(long reviewId, long jobId) {
        Review r = reviews.get(reviewId);
        reviews.put(reviewId, new Review(r.id(), r.reportId(), r.targetType(), r.targetId(), r.requestedBy(),
                r.requestedByName(), r.status(), r.category(), r.severity(), r.confidence(), r.summary(),
                r.explanation(), r.suggestedAction(), r.signalsJson(), r.coverage(), r.model(), r.errorMessage(), jobId,
                r.createdAt(), r.completedAt(), r.decision()));
    }

    @Override
    public synchronized boolean finishReview(long reviewId, String status, ReviewResult result, String errorMessage) {
        Review r = reviews.get(reviewId);
        if (r == null || !PENDING.equals(r.status())) return false;
        reviews.put(reviewId, new Review(r.id(), r.reportId(), r.targetType(), r.targetId(), r.requestedBy(),
                r.requestedByName(), status, result == null ? null : result.category(),
                result == null ? null : result.severity(), result == null ? null : result.confidence(),
                result == null ? null : result.summary(), result == null ? null : result.explanation(),
                result == null ? null : result.suggestedAction(), r.signalsJson(),
                result == null ? null : result.coverage(), result == null ? null : result.model(), errorMessage,
                r.jobId(), r.createdAt(), clock.getAsLong(), r.decision()));
        return true;
    }

    private Review withDecision(Review r) {
        Decision decision = decisions.get(r.reportId());
        if (decision == null) return r;
        return new Review(r.id(), r.reportId(), r.targetType(), r.targetId(), r.requestedBy(), r.requestedByName(),
                r.status(), r.category(), r.severity(), r.confidence(), r.summary(), r.explanation(),
                r.suggestedAction(), r.signalsJson(), r.coverage(), r.model(), r.errorMessage(), r.jobId(),
                r.createdAt(), r.completedAt(), decision);
    }

    @Override
    public synchronized Optional<Review> review(long reviewId) {
        return Optional.ofNullable(reviews.get(reviewId)).map(this::withDecision);
    }

    @Override
    public synchronized List<Review> reviewsForReport(long reportId, int limit) {
        return reviews.values().stream().filter(r -> r.reportId() == reportId)
                .sorted(Comparator.comparingLong(Review::id).reversed()).limit(limit).map(this::withDecision).toList();
    }

    @Override
    public synchronized List<Review> recentReviews(int limit) {
        return reviews.values().stream().sorted(Comparator.comparingLong(Review::id).reversed()).limit(limit)
                .map(this::withDecision).toList();
    }

    @Override
    public synchronized boolean hasPendingReview(long reportId) {
        return reviews.values().stream().anyMatch(r -> r.reportId() == reportId && PENDING.equals(r.status()));
    }

    @Override
    public synchronized int countReviewsSince(long userId, long sinceMillis) {
        return (int) reviews.values().stream()
                .filter(r -> r.requestedBy() != null && r.requestedBy() == userId && r.createdAt() >= sinceMillis)
                .count();
    }

    // ------------------------------------------------------------------ bảo mật

    @Override
    public synchronized List<EventCount> eventCounts(long sinceMillis) {
        lastSince = sinceMillis;
        return List.copyOf(eventCounts);
    }

    @Override
    public synchronized List<SourceCount> eventsByIp(List<String> eventTypes, long sinceMillis, int minimum) {
        minimums.put("ip:" + key(eventTypes), minimum);
        return byIp.getOrDefault(key(eventTypes), List.of()).stream().filter(s -> s.count() >= minimum).toList();
    }

    @Override
    public synchronized List<SourceCount> eventsByLogin(List<String> eventTypes, long sinceMillis, int minimum) {
        minimums.put("login:" + key(eventTypes), minimum);
        return byLogin.getOrDefault(key(eventTypes), List.of()).stream().filter(s -> s.count() >= minimum).toList();
    }

    @Override
    public synchronized List<SourceCount> eventsByUser(List<String> eventTypes, long sinceMillis, int minimum) {
        minimums.put("user:" + key(eventTypes), minimum);
        return byUser.getOrDefault(key(eventTypes), List.of()).stream().filter(s -> s.count() >= minimum).toList();
    }

    @Override
    public synchronized List<SourceCount> successAfterFailures(long sinceMillis, int minimumFailures) {
        minimums.put("successAfterFailures", minimumFailures);
        return successAfterFailures.stream().filter(s -> s.count() >= minimumFailures).toList();
    }

    @Override
    public synchronized List<NewIpLogin> adminLoginsFromNewIp(long sinceMillis, int lookbackDays) {
        minimums.put("newIpLookbackDays", lookbackDays);
        return List.copyOf(newIpLogins);
    }

    @Override
    public synchronized List<EventRow> events(List<String> eventTypes, long sinceMillis, int limit) {
        List<EventRow> result = new ArrayList<>();
        for (Map.Entry<String, List<EventRow>> entry : eventRows.entrySet()) {
            if (!eventTypes.contains(entry.getKey())) continue;
            result.addAll(entry.getValue());
        }
        result.sort(Comparator.comparingLong(EventRow::createdAt).reversed());
        return result.size() > limit ? result.subList(0, limit) : result;
    }

    @Override
    public synchronized long createSecurityReport(NewSecurityReport report) {
        long id = ids.incrementAndGet();
        securityReports.put(id, new SecurityReport(id, report.requestedBy(), report.requestedByName(),
                report.windowHours(), PENDING, report.findingsJson(), report.findingCount(), null, null, null, null,
                null, clock.getAsLong(), null));
        return id;
    }

    @Override
    public synchronized void attachSecurityJob(long reportId, long jobId) {
        SecurityReport r = securityReports.get(reportId);
        securityReports.put(reportId, new SecurityReport(r.id(), r.requestedBy(), r.requestedByName(), r.windowHours(),
                r.status(), r.findingsJson(), r.findingCount(), r.riskLevel(), r.content(), r.model(), r.errorMessage(),
                jobId, r.createdAt(), r.completedAt()));
    }

    @Override
    public synchronized boolean finishSecurityReport(long reportId, String status, String riskLevel, String content,
                                                     String model, String errorMessage) {
        SecurityReport r = securityReports.get(reportId);
        if (r == null || !PENDING.equals(r.status())) return false;
        securityReports.put(reportId, new SecurityReport(r.id(), r.requestedBy(), r.requestedByName(), r.windowHours(),
                status, r.findingsJson(), r.findingCount(), riskLevel, content, model, errorMessage, r.jobId(),
                r.createdAt(), clock.getAsLong()));
        return true;
    }

    @Override
    public synchronized Optional<SecurityReport> securityReport(long reportId) {
        return Optional.ofNullable(securityReports.get(reportId));
    }

    @Override
    public synchronized List<SecurityReport> securityReports(int limit) {
        return securityReports.values().stream().sorted(Comparator.comparingLong(SecurityReport::id).reversed())
                .limit(limit).toList();
    }

    @Override
    public synchronized int failInterrupted(String message, long createdBeforeMillis) {
        int count = 0;
        for (Review r : List.copyOf(reviews.values())) {
            if (PENDING.equals(r.status()) && r.createdAt() < createdBeforeMillis) {
                finishReview(r.id(), FAILED, null, message);
                count++;
            }
        }
        for (SecurityReport r : List.copyOf(securityReports.values())) {
            if (PENDING.equals(r.status()) && r.createdAt() < createdBeforeMillis) {
                finishSecurityReport(r.id(), FAILED, null, null, null, message);
                count++;
            }
        }
        return count;
    }

    @Override
    public LearningTotals learningTotals() {
        return null;
    }

    /** Thêm một đề xuất có sẵn (ví dụ đề xuất PENDING của lần chạy trước). */
    public synchronized long seedPendingReview(long reportId, long requestedBy, long createdAt) {
        long id = ids.incrementAndGet();
        reviews.put(id, new Review(id, reportId, "POST", 1, requestedBy, "user" + requestedBy, PENDING, null, null,
                null, null, null, null, "[]", null, null, null, null, createdAt, null, null));
        return id;
    }
}
