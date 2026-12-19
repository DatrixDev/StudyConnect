package com.studyconnect.server.service.insight;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.InsightStore;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.security.UserAccess;
import com.studyconnect.server.service.ai.AiException;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.CircuitBreaker;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nexora hỗ trợ quản trị (Giai đoạn 6): đề xuất kiểm duyệt cho một báo cáo vi phạm và báo cáo phân tích bảo mật.
 *
 * <p>AI chỉ đọc bằng chứng do Server chuẩn bị và trả lời bằng văn bản. Dịch vụ này không ẩn, xóa, cảnh báo, hạn chế
 * hay khóa gì: các thao tác đó vẫn chỉ đi qua ModerationService khi kiểm duyệt viên tự bấm. Bằng chứng gửi đi không có
 * email, mật khẩu hay token; mọi văn bản tự do đều qua {@link SecretRedactor}.
 */
public final class InsightService {
    public static final int HOURLY_LIMIT = 30;
    static final int MAX_BODY_CHARS = 6_000;
    static final int MAX_DETAIL_CHARS = 1_000;
    static final String RESTART_MESSAGE = "Server khởi động lại khi đang phân tích. Hãy yêu cầu lại.";
    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:https?://|www\\.)\\S+");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    /** Báo cho người yêu cầu khi đề xuất đổi trạng thái. */
    public interface ReviewSink {
        void reviewUpdated(long userId, AiReviewDTO review);
    }

    private final InsightSettings settings;
    private final String model;
    private final InsightStore store;
    private final AiJobStore jobs;
    private final AiGateway gateway;
    private final AuditService audit;
    private final Clock clock;
    private final SecuritySignals signals;
    private final long bootMillis;
    private final AtomicBoolean recovered = new AtomicBoolean();
    private volatile ReviewSink reviewSink = (userId, review) -> { };
    private volatile Runnable changeListener = () -> { };

    public InsightService(InsightSettings settings, String model, InsightStore store, AiJobStore jobs,
                          AiGateway gateway, AuditService audit, Clock clock) {
        this.settings = settings;
        this.model = model == null ? "" : model.trim();
        this.store = store;
        this.jobs = jobs;
        this.gateway = gateway;
        this.audit = audit;
        this.clock = clock;
        this.signals = new SecuritySignals(store, clock::millis);
        this.bootMillis = clock.millis();
    }

    public InsightSettings settings() {
        return settings;
    }

    public void setReviewSink(ReviewSink sink) {
        this.reviewSink = sink == null ? (userId, review) -> { } : sink;
    }

    /** GUI Server làm mới danh sách khi một đề xuất hoặc báo cáo bảo mật kết thúc (gọi trên luồng của AiGateway). */
    public void setChangeListener(Runnable listener) {
        this.changeListener = listener == null ? () -> { } : listener;
    }

    /** Một lần sau khi khởi động: yêu cầu PENDING của lần chạy trước không còn luồng xử lý. */
    public void recover() throws SQLException {
        if (!recovered.compareAndSet(false, true)) return;
        try {
            int failed = store.failInterrupted(RESTART_MESSAGE, bootMillis);
            if (failed > 0) System.out.println("[NEXORA] Đã đánh dấu " + failed + " phân tích quản trị dang dở là thất bại");
        } catch (SQLException exception) {
            recovered.set(false);
            throw exception;
        }
    }

    /** null nếu dùng được; nếu không, lý do hiển thị cho người dùng. */
    public String moderationUnavailableReason() {
        if (!settings.moderationConfigured()) return "Server chưa cấu hình workflow gợi ý kiểm duyệt (NEXORA_MODERATION_URL).";
        return circuitReason();
    }

    public String securityUnavailableReason() {
        if (!settings.securityConfigured()) return "Server chưa cấu hình workflow phân tích bảo mật (NEXORA_SECURITY_URL).";
        return circuitReason();
    }

    private String circuitReason() {
        CircuitBreaker breaker = gateway.breaker(AiGateway.Target.INSIGHT);
        if (breaker.state() == CircuitBreaker.State.OPEN) {
            return "Nexora AI đang tạm ngắt do lỗi liên tiếp, thử lại sau "
                    + Math.max(1, breaker.retryAfterMillis() / 1000) + " giây.";
        }
        return null;
    }

    // ------------------------------------------------------------------ kiểm duyệt

    public AiReviewDTO analyzeReport(UserAccess actor, AuditService.Actor who, long reportId) throws SQLException {
        requirePermission(actor, Permission.REPORT_HANDLE);
        String unavailable = moderationUnavailableReason();
        if (unavailable != null) throw new IllegalStateException(unavailable);
        recover();
        InsightStore.ReportContext report = store.report(reportId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy báo cáo"));
        if (!report.open()) throw new IllegalStateException("Báo cáo đã được xử lý, không cần phân tích thêm");
        if (store.hasPendingReview(reportId)) {
            throw new IllegalStateException("Nexora đang phân tích báo cáo này, vui lòng chờ kết quả");
        }
        int recent = store.countReviewsSince(actor.userId(), clock.millis() - 3_600_000L);
        if (recent >= HOURLY_LIMIT) {
            throw new IllegalStateException("Bạn đã yêu cầu " + HOURLY_LIMIT + " phân tích trong 1 giờ qua. Hãy thử lại sau.");
        }
        Evidence evidence = evidence(report);
        long reviewId = store.createReview(new InsightStore.NewReview(reportId, report.targetType(), report.targetId(),
                actor.userId(), stringArray(evidence.signals()).toString()));
        String correlationId = UUID.randomUUID().toString();
        long jobId = jobs.create(new AiJobStore.NewJob(correlationId, actor.userId(), AiJobStore.KIND_MODERATION, null,
                null, "report", reportId));
        store.attachReviewJob(reviewId, jobId);
        JsonObject payload = evidence.payload();
        payload.addProperty("correlationId", correlationId);
        if (!model.isEmpty()) payload.addProperty("model", model);
        audit.success(who, "MODERATION_AI_ANALYZE", "REPORT", reportId,
                "Yêu cầu Nexora gợi ý cho báo cáo " + ReportDTO.targetLabel(report.targetType()).toLowerCase()
                        + " #" + report.targetId());
        ReviewJob job = new ReviewJob(actor.userId(), reviewId, jobId, report.targetType(), evidence.coverage(),
                evidence.indexed(), payload);
        try {
            gateway.submit(AiGateway.Lane.INTERACTIVE, actor.userId(), correlationId, job);
        } catch (AiException busy) {
            job.finished(new AiGateway.Outcome(AiGateway.Status.FAILED, busy, 0, 0));
        }
        return toDTO(store.review(reviewId).orElseThrow());
    }

    public List<AiReviewDTO> reviewsForReport(UserAccess actor, long reportId) throws SQLException {
        requirePermission(actor, Permission.REPORT_VIEW);
        if (store.report(reportId).isEmpty()) throw new NoSuchElementException("Không tìm thấy báo cáo");
        List<AiReviewDTO> result = new ArrayList<>();
        for (InsightStore.Review review : store.reviewsForReport(reportId, 20)) result.add(toDTO(review));
        return result;
    }

    /** Cho GUI Server (đã kiểm tra quyền REPORT_VIEW của phiên quản trị). */
    public List<AiReviewDTO> recentReviews(int limit) throws SQLException {
        List<AiReviewDTO> result = new ArrayList<>();
        for (InsightStore.Review review : store.recentReviews(limit)) result.add(toDTO(review));
        return result;
    }

    record Evidence(JsonObject payload, List<String> signals, String coverage, boolean indexed) {
    }

    Evidence evidence(InsightStore.ReportContext report) throws SQLException {
        InsightStore.ContentSnapshot content = store.content(report.targetType(), report.targetId())
                .orElseThrow(() -> new NoSuchElementException("Nội dung bị báo cáo không còn tồn tại"));
        InsightStore.ReportStats stats = store.reportStats(report.targetType(), report.targetId());
        Long ownerId = ReportDTO.TARGET_USER.equals(report.targetType()) ? Long.valueOf(report.targetId())
                : report.ownerId();
        InsightStore.OwnerProfile owner = ownerId == null ? null : store.owner(ownerId).orElse(null);
        InsightStore.OwnerActivity activity = owner == null ? null
                : store.ownerActivity(owner.id(), report.targetType(), report.targetId());
        long now = clock.millis();

        JsonObject payload = new JsonObject();
        payload.addProperty("version", 3);
        payload.addProperty("kind", "moderation");
        payload.addProperty("language", "vi");
        JsonObject reportJson = new JsonObject();
        reportJson.addProperty("id", report.id());
        reportJson.addProperty("targetType", report.targetType());
        reportJson.addProperty("reason", report.reason());
        reportJson.addProperty("reasonLabel", ReportDTO.reasonLabel(report.reason()));
        if (report.detail() != null && !report.detail().isBlank()) {
            reportJson.addProperty("detail", SecretRedactor.clean(report.detail(), MAX_DETAIL_CHARS));
        }
        payload.add("report", reportJson);

        JsonObject contentJson = new JsonObject();
        String coverage;
        boolean indexed = false;
        String body = content.body() == null ? "" : content.body();
        switch (report.targetType()) {
            case ReportDTO.TARGET_POST, ReportDTO.TARGET_COMMENT -> {
                if (content.title() != null) contentJson.addProperty("title", SecretRedactor.clean(content.title(), 300));
                if (content.parentTitle() != null) {
                    contentJson.addProperty("postTitle", SecretRedactor.clean(content.parentTitle(), 300));
                }
                if (content.subject() != null) contentJson.addProperty("subject", content.subject());
                boolean truncated = body.length() > MAX_BODY_CHARS;
                contentJson.addProperty("body", SecretRedactor.clean(truncated ? body.substring(0, MAX_BODY_CHARS) : body,
                        MAX_BODY_CHARS + 1));
                contentJson.addProperty("truncated", truncated);
                contentJson.addProperty("hasAttachment", content.hasAttachment());
                coverage = truncated ? AiReviewDTO.COVERAGE_EXCERPT : AiReviewDTO.COVERAGE_FULL;
            }
            case ReportDTO.TARGET_DOCUMENT -> {
                contentJson.addProperty("title", SecretRedactor.clean(content.title(), 300));
                if (!body.isBlank()) contentJson.addProperty("description", SecretRedactor.clean(body, 2_000));
                if (content.subject() != null) contentJson.addProperty("subject", content.subject());
                if (content.fileName() != null) contentJson.addProperty("fileName", SecretRedactor.clean(content.fileName(), 255));
                if (content.extension() != null) contentJson.addProperty("extension", content.extension());
                if (content.fileKind() != null) contentJson.addProperty("fileKind", content.fileKind());
                if (content.sizeBytes() != null) contentJson.addProperty("sizeBytes", content.sizeBytes());
                indexed = content.indexed();
                JsonObject document = new JsonObject();
                document.addProperty("id", report.targetId());
                document.addProperty("indexed", indexed);
                payload.add("document", document);
                coverage = AiReviewDTO.COVERAGE_METADATA;
            }
            default -> {
                contentJson.addProperty("username", content.title());
                if (content.body() != null) contentJson.addProperty("displayName", SecretRedactor.clean(content.body(), 150));
                JsonArray items = new JsonArray();
                for (InsightStore.OwnerItem item : store.recentItems(report.targetId(), 8)) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("kind", item.kind());
                    if (item.title() != null) entry.addProperty("title", SecretRedactor.clean(item.title(), 200));
                    entry.addProperty("excerpt", SecretRedactor.clean(item.excerpt() == null ? "" : item.excerpt(), 400));
                    entry.addProperty("status", item.status());
                    entry.addProperty("ageHours", hoursBetween(item.createdAt(), now));
                    items.add(entry);
                }
                contentJson.add("recentItems", items);
                coverage = AiReviewDTO.COVERAGE_EXCERPT;
            }
        }
        contentJson.addProperty("status", content.status());
        contentJson.addProperty("ageHours", hoursBetween(content.createdAt(), now));
        payload.add("content", contentJson);

        List<String> signalList = signals(report, content, stats, owner, activity, now);
        payload.add("signals", stringArray(signalList));
        JsonObject numbers = new JsonObject();
        numbers.addProperty("reportsOnContent", stats.total());
        numbers.addProperty("openReportsOnContent", stats.open());
        numbers.addProperty("distinctReporters", stats.distinctReporters());
        if (owner != null) {
            numbers.addProperty("ownerAccountAgeDays", Math.max(0, (now - owner.createdAt()) / 86_400_000L));
            numbers.addProperty("ownerAccountStatus", owner.status());
        }
        if (activity != null) {
            numbers.addProperty("ownerPosts24h", activity.posts24h());
            numbers.addProperty("ownerComments24h", activity.comments24h());
            numbers.addProperty("ownerDuplicateContent7d", activity.duplicates7d());
            numbers.addProperty("ownerPriorWarnings", activity.warnings());
            numbers.addProperty("ownerPriorRestrictions", activity.restrictions());
            numbers.addProperty("ownerPriorContentRemovals", activity.contentRemovals());
            numbers.addProperty("ownerActiveRestrictions", activity.activeRestrictions());
        }
        payload.add("stats", numbers);
        return new Evidence(payload, signalList, coverage, indexed);
    }

    /** Dấu hiệu đếm bằng dữ liệu thật; chỉ liệt kê điều có ý nghĩa để người kiểm duyệt đọc nhanh. */
    static List<String> signals(InsightStore.ReportContext report, InsightStore.ContentSnapshot content,
                                InsightStore.ReportStats stats, InsightStore.OwnerProfile owner,
                                InsightStore.OwnerActivity activity, long now) {
        List<String> result = new ArrayList<>();
        StringBuilder reasons = new StringBuilder();
        for (Map.Entry<String, Integer> entry : stats.reasons().entrySet()) {
            if (reasons.length() > 0) reasons.append(", ");
            reasons.append(ReportDTO.reasonLabel(entry.getKey())).append(" ×").append(entry.getValue());
        }
        result.add(stats.total() + " báo cáo cho nội dung này (" + stats.open() + " còn mở) từ "
                + stats.distinctReporters() + " người khác nhau" + (reasons.length() == 0 ? "" : "; lý do: " + reasons));
        if (owner != null) {
            long days = Math.max(0, (now - owner.createdAt()) / 86_400_000L);
            if (days < 7) result.add("Tài khoản chủ sở hữu mới tạo " + (days == 0 ? "trong hôm nay" : days + " ngày trước"));
            if (!"ACTIVE".equals(owner.status())) result.add("Tài khoản chủ sở hữu đang ở trạng thái " + owner.status());
        }
        if (activity != null) {
            if (activity.posts24h() + activity.comments24h() >= 10) {
                result.add("Chủ sở hữu đăng " + activity.posts24h() + " bài viết và " + activity.comments24h()
                        + " bình luận trong 24 giờ qua");
            }
            if (activity.duplicates7d() > 0) {
                result.add(activity.duplicates7d() + " bài/bình luận khác của cùng người có nội dung giống hệt trong 7 ngày");
            }
            if (activity.warnings() + activity.restrictions() + activity.contentRemovals() > 0) {
                result.add("Lịch sử kiểm duyệt: " + activity.warnings() + " cảnh báo, " + activity.restrictions()
                        + " lần hạn chế, " + activity.contentRemovals() + " nội dung bị ẩn/xóa");
            }
            if (activity.activeRestrictions() > 0) {
                result.add("Đang bị hạn chế " + activity.activeRestrictions() + " quyền");
            }
            if (activity.reportsAgainst90d() > stats.total()) {
                result.add("Bị báo cáo " + activity.reportsAgainst90d() + " lần bởi " + activity.reportersAgainst90d()
                        + " người trong 90 ngày (mọi nội dung)");
            }
        }
        if (content.body() != null && !ReportDTO.TARGET_USER.equals(report.targetType())) {
            Matcher matcher = LINK.matcher(content.body());
            int links = 0;
            while (matcher.find()) links++;
            if (links >= 3) result.add("Nội dung chứa " + links + " liên kết");
        }
        if (ReportDTO.TARGET_DOCUMENT.equals(report.targetType()) && !content.indexed()) {
            result.add("Tài liệu chưa được lập chỉ mục: AI chỉ thấy tên, mô tả và định dạng tệp");
        }
        return result;
    }

    private final class ReviewJob implements AiGateway.Job {
        private final long userId;
        private final long reviewId;
        private final long jobId;
        private final String targetType;
        private final String coverage;
        private final boolean indexed;
        private final JsonObject payload;
        private volatile InsightValidator.ModerationResult result;

        ReviewJob(long userId, long reviewId, long jobId, String targetType, String coverage, boolean indexed,
                  JsonObject payload) {
            this.userId = userId;
            this.reviewId = reviewId;
            this.jobId = jobId;
            this.targetType = targetType;
            this.coverage = coverage;
            this.indexed = indexed;
            this.payload = payload;
        }

        @Override
        public void started() {
            try {
                jobs.markRunning(jobId);
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không ghi được trạng thái RUNNING của yêu cầu #" + jobId + ": "
                        + exception.getMessage());
            }
        }

        @Override
        public void run(AiGateway.Call call) throws AiException {
            JsonObject response = call.post(AiGateway.Target.INSIGHT, settings.moderationUrl(), payload, settings.timeout());
            result = InsightValidator.moderation(response);
        }

        @Override
        public void finished(AiGateway.Outcome outcome) {
            String status = switch (outcome.status()) {
                case COMPLETED -> InsightStore.READY;
                case CANCELLED -> InsightStore.CANCELLED;
                case FAILED -> InsightStore.FAILED;
            };
            String errorCode = outcome.error() == null ? null : outcome.error().code().name();
            String message = outcome.status() == AiGateway.Status.COMPLETED ? null
                    : outcome.status() == AiGateway.Status.CANCELLED ? "Đã hủy"
                    : outcome.error() == null ? "Phân tích thất bại" : outcome.error().userMessage();
            try {
                InsightStore.ReviewResult stored = null;
                if (result != null && outcome.status() == AiGateway.Status.COMPLETED) {
                    // Với tài liệu, chỉ tin "đã đọc trích đoạn" khi tài liệu thật sự có trong chỉ mục.
                    String finalCoverage = ReportDTO.TARGET_DOCUMENT.equals(targetType)
                            ? (indexed && AiReviewDTO.COVERAGE_EXCERPT.equals(result.coverage())
                            ? AiReviewDTO.COVERAGE_EXCERPT : AiReviewDTO.COVERAGE_METADATA)
                            : coverage;
                    stored = new InsightStore.ReviewResult(result.category(), result.severity(), result.confidence(),
                            result.summary(), result.explanation(), result.suggestedAction(), finalCoverage,
                            result.model() == null ? (model.isEmpty() ? null : model) : result.model());
                }
                store.finishReview(reviewId, status, stored, message);
                jobs.finish(jobId, outcome.status().name(), outcome.attempts(), errorCode,
                        outcome.error() == null ? null : outcome.error().getMessage(), outcome.latencyMs());
                if (outcome.status() == AiGateway.Status.FAILED && outcome.error() != null) {
                    System.err.println("[NEXORA] Gợi ý kiểm duyệt #" + reviewId + " lỗi " + errorCode + ": "
                            + outcome.error().getMessage());
                }
                store.review(reviewId).ifPresent(review -> reviewSink.reviewUpdated(userId, toDTO(review)));
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không lưu được gợi ý kiểm duyệt #" + reviewId + ": " + exception.getMessage());
            }
            changeListener.run();
        }
    }

    // ------------------------------------------------------------------ bảo mật

    public SecuritySignals.Analysis analyzeSecurity(int windowHours) throws SQLException {
        return signals.analyze(windowHours);
    }

    /**
     * Tạo báo cáo phân tích bảo mật bằng Nexora từ các phát hiện theo luật trong cửa sổ thời gian. Gọi từ GUI Server
     * sau khi phiên quản trị đã được kiểm tra quyền SECURITY_VIEW.
     */
    public InsightStore.SecurityReport requestSecurityReport(AuditService.Actor who, int windowHours) throws SQLException {
        String unavailable = securityUnavailableReason();
        if (unavailable != null) throw new IllegalStateException(unavailable);
        recover();
        SecuritySignals.Analysis analysis = signals.analyze(windowHours);
        JsonObject evidence = securityEvidence(analysis);
        Long adminId = who == null ? null : who.userId();
        long reportId = store.createSecurityReport(new InsightStore.NewSecurityReport(adminId,
                who == null ? null : who.name(), analysis.windowHours(), evidence.toString(), analysis.findings().size()));
        String correlationId = UUID.randomUUID().toString();
        long jobId = jobs.create(new AiJobStore.NewJob(correlationId, adminId, AiJobStore.KIND_SECURITY, null, null,
                "security_report", reportId));
        store.attachSecurityJob(reportId, jobId);
        JsonObject payload = evidence.deepCopy();
        payload.addProperty("correlationId", correlationId);
        if (!model.isEmpty()) payload.addProperty("model", model);
        audit.success(who, "SECURITY_AI_REPORT", "SECURITY_REPORT", reportId,
                "Yêu cầu Nexora phân tích " + analysis.windowHours() + " giờ gần nhất (" + analysis.findings().size()
                        + " phát hiện)");
        SecurityJob job = new SecurityJob(reportId, jobId, analysis.riskLevel(), payload);
        try {
            gateway.submit(AiGateway.Lane.LEARNING, adminId, correlationId, job);
        } catch (AiException busy) {
            job.finished(new AiGateway.Outcome(AiGateway.Status.FAILED, busy, 0, 0));
        }
        return store.securityReport(reportId).orElseThrow();
    }

    public List<InsightStore.SecurityReport> securityReports(int limit) throws SQLException {
        return store.securityReports(limit);
    }

    /** Dữ liệu gửi cho model: chỉ số liệu đã gom và mô tả đã che bí mật, không có nội dung yêu cầu của người dùng. */
    static JsonObject securityEvidence(SecuritySignals.Analysis analysis) {
        JsonObject payload = new JsonObject();
        payload.addProperty("version", 3);
        payload.addProperty("kind", "security");
        payload.addProperty("language", "vi");
        JsonObject window = new JsonObject();
        window.addProperty("hours", analysis.windowHours());
        window.addProperty("from", iso(analysis.since()));
        window.addProperty("to", iso(analysis.until()));
        payload.add("window", window);
        if (analysis.riskLevel() != null) payload.addProperty("ruleRiskLevel", analysis.riskLevel());
        payload.addProperty("totalEvents", analysis.totalEvents());
        JsonArray counts = new JsonArray();
        for (InsightStore.EventCount count : analysis.eventCounts()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("type", count.eventType());
            entry.addProperty("label", SecuritySignals.eventLabel(count.eventType()));
            entry.addProperty("severity", count.severity());
            entry.addProperty("count", count.count());
            counts.add(entry);
        }
        payload.add("eventCounts", counts);
        JsonArray findings = new JsonArray();
        for (SecuritySignals.Finding finding : analysis.findings()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("code", finding.code());
            entry.addProperty("severity", finding.severity());
            entry.addProperty("title", finding.title());
            entry.addProperty("detail", SecretRedactor.clean(finding.detail(), 500));
            entry.addProperty("count", finding.count());
            JsonArray subjects = new JsonArray();
            for (String subject : finding.subjects()) subjects.add(SecretRedactor.clean(subject, 120));
            entry.add("subjects", subjects);
            entry.addProperty("firstAt", iso(finding.firstAt()));
            entry.addProperty("lastAt", iso(finding.lastAt()));
            findings.add(entry);
        }
        payload.add("findings", findings);
        JsonArray notable = new JsonArray();
        for (InsightStore.EventRow event : analysis.notableEvents()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("type", event.eventType());
            entry.addProperty("severity", event.severity());
            entry.addProperty("at", iso(event.createdAt()));
            if (event.sourceIp() != null) entry.addProperty("ip", event.sourceIp());
            if (event.loginName() != null) entry.addProperty("login", SecretRedactor.clean(event.loginName(), 100));
            if (event.userId() != null) entry.addProperty("userId", event.userId());
            if (event.detail() != null) entry.addProperty("detail", SecretRedactor.clean(event.detail(), 300));
            notable.add(entry);
        }
        payload.add("notableEvents", notable);
        return payload;
    }

    private final class SecurityJob implements AiGateway.Job {
        private final long reportId;
        private final long jobId;
        private final String ruleRisk;
        private final JsonObject payload;
        private volatile InsightValidator.SecurityResult result;

        SecurityJob(long reportId, long jobId, String ruleRisk, JsonObject payload) {
            this.reportId = reportId;
            this.jobId = jobId;
            this.ruleRisk = ruleRisk;
            this.payload = payload;
        }

        @Override
        public void started() {
            try {
                jobs.markRunning(jobId);
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không ghi được trạng thái RUNNING của yêu cầu #" + jobId + ": "
                        + exception.getMessage());
            }
        }

        @Override
        public void run(AiGateway.Call call) throws AiException {
            JsonObject response = call.post(AiGateway.Target.INSIGHT, settings.securityUrl(), payload, settings.timeout());
            result = InsightValidator.security(response);
        }

        @Override
        public void finished(AiGateway.Outcome outcome) {
            String status = switch (outcome.status()) {
                case COMPLETED -> InsightStore.READY;
                case CANCELLED -> InsightStore.CANCELLED;
                case FAILED -> InsightStore.FAILED;
            };
            String errorCode = outcome.error() == null ? null : outcome.error().code().name();
            String message = outcome.status() == AiGateway.Status.COMPLETED ? null
                    : outcome.status() == AiGateway.Status.CANCELLED ? "Đã hủy"
                    : outcome.error() == null ? "Phân tích thất bại" : outcome.error().userMessage();
            try {
                boolean ok = result != null && outcome.status() == AiGateway.Status.COMPLETED;
                // Mức rủi ro luôn là mức tính theo luật, không lấy từ AI.
                store.finishSecurityReport(reportId, status, ruleRisk, ok ? result.content() : null,
                        ok ? (result.model() == null ? (model.isEmpty() ? null : model) : result.model()) : null,
                        message);
                jobs.finish(jobId, outcome.status().name(), outcome.attempts(), errorCode,
                        outcome.error() == null ? null : outcome.error().getMessage(), outcome.latencyMs());
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không lưu được báo cáo bảo mật #" + reportId + ": " + exception.getMessage());
            }
            changeListener.run();
        }
    }

    /** Báo cáo dạng Markdown để xuất file: phát hiện theo luật, và nội dung AI nếu có. */
    public static String markdown(InsightStore.SecurityReport report) {
        StringBuilder text = new StringBuilder();
        text.append("# Báo cáo phân tích bảo mật StudyConnect #").append(report.id()).append("\n\n");
        text.append("- Tạo lúc: ").append(iso(report.createdAt())).append('\n');
        text.append("- Khoảng thời gian: ").append(report.windowHours()).append(" giờ gần nhất\n");
        text.append("- Người yêu cầu: ").append(report.requestedByName() == null ? "--" : report.requestedByName()).append('\n');
        text.append("- Mức rủi ro theo luật: ").append(report.riskLevel() == null ? "Không có phát hiện" : report.riskLevel())
                .append('\n');
        text.append("- Trạng thái: ").append(report.status());
        if (report.model() != null) text.append(" (model ").append(report.model()).append(')');
        text.append("\n\n## Phát hiện theo luật (số liệu thật từ security_events)\n\n");
        try {
            JsonObject evidence = JsonParser.parseString(report.findingsJson()).getAsJsonObject();
            JsonArray findings = evidence.getAsJsonArray("findings");
            if (findings == null || findings.isEmpty()) {
                text.append("Không có phát hiện nào vượt ngưỡng.\n");
            } else {
                for (var element : findings) {
                    JsonObject finding = element.getAsJsonObject();
                    text.append("- **[").append(finding.get("severity").getAsString()).append("] ")
                            .append(finding.get("title").getAsString()).append("**: ")
                            .append(finding.get("detail").getAsString()).append('\n');
                }
            }
        } catch (RuntimeException exception) {
            text.append("Không đọc được dữ liệu phát hiện đã lưu.\n");
        }
        text.append("\n## Phân tích của Nexora AI (tham khảo, cần người kiểm tra lại)\n\n");
        if (report.content() != null) text.append(report.content().trim()).append('\n');
        else text.append(report.errorMessage() == null ? "Chưa có nội dung." : report.errorMessage()).append('\n');
        return text.toString();
    }

    // ------------------------------------------------------------------ tiện ích

    private static void requirePermission(UserAccess actor, Permission permission) {
        if (actor == null || !actor.has(permission)) throw new PermissionDeniedException(permission);
    }

    public static AiReviewDTO toDTO(InsightStore.Review review) {
        AiReviewDTO dto = new AiReviewDTO();
        dto.setId(review.id());
        dto.setReportId(review.reportId());
        dto.setTargetType(review.targetType());
        dto.setTargetId(review.targetId());
        dto.setStatus(review.status());
        dto.setRequestedById(review.requestedBy() == null ? 0 : review.requestedBy());
        dto.setRequestedByName(review.requestedByName());
        dto.setCategory(review.category());
        dto.setSeverity(review.severity());
        dto.setConfidence(review.confidence());
        dto.setSummary(review.summary());
        dto.setExplanation(review.explanation());
        dto.setSuggestedAction(review.suggestedAction());
        dto.setSignals(parseSignals(review.signalsJson()));
        dto.setCoverage(review.coverage());
        dto.setModel(review.model());
        dto.setErrorMessage(review.errorMessage());
        dto.setCreatedAt(review.createdAt());
        dto.setCompletedAt(review.completedAt());
        if (review.decision() != null) {
            dto.setDecision(review.decision().decision());
            dto.setDecidedByName(review.decision().decidedByName());
            dto.setDecidedAt(review.decision().decidedAt());
        }
        return dto;
    }

    static List<String> parseSignals(String json) {
        List<String> result = new ArrayList<>();
        if (json == null || json.isBlank()) return result;
        try {
            for (var element : JsonParser.parseString(json).getAsJsonArray()) {
                if (element.isJsonPrimitive()) result.add(element.getAsString());
            }
        } catch (RuntimeException ignored) {
            // Dữ liệu cũ hỏng: bỏ qua phần dấu hiệu, vẫn hiển thị đề xuất.
        }
        return result;
    }

    private static JsonArray stringArray(List<String> values) {
        JsonArray array = new JsonArray();
        for (String value : values) array.add(value);
        return array;
    }

    private static long hoursBetween(long from, long to) {
        return from <= 0 ? 0 : Math.max(0, (to - from) / 3_600_000L);
    }

    private static String iso(long millis) {
        return ISO.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }
}
