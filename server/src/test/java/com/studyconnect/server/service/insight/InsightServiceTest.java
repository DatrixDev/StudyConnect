package com.studyconnect.server.service.insight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.AuditLogDAO;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.model.dao.InMemoryInsightStore;
import com.studyconnect.server.model.dao.InsightStore;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.security.UserAccess;
import com.studyconnect.server.service.ai.AiException;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.FakeAiTransport;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InsightServiceTest {
    static final long MOD = 3;
    static final long OWNER = 5;
    static final long REPORTER = 9;
    static final String MODERATION_URL = "http://n8n.test/insight/moderation";
    static final String SECURITY_URL = "http://n8n.test/insight/security";

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-20T03:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
    private final long now = clock.millis();
    private final FakeAiTransport transport = new FakeAiTransport();
    private final InMemoryInsightStore store = new InMemoryInsightStore(clock::millis);
    private final InMemoryAiJobStore jobs = new InMemoryAiJobStore();
    private final List<AuditLogDAO.Entry> audits = new CopyOnWriteArrayList<>();
    private final List<AiReviewDTO> sent = new CopyOnWriteArrayList<>();
    private final Semaphore changes = new Semaphore(0);
    private AiGateway gateway;
    private InsightService service;

    @BeforeEach
    void setUp() {
        service = service(InsightSettings.forTests(MODERATION_URL, SECURITY_URL));
        store.reports.put(41L, new InsightStore.ReportContext(41, "POST", 100, OWNER, REPORTER, "SPAM",
                "Quảng cáo lặp lại, password=abc123secret", "PENDING", now - 60_000));
        store.contents.put("POST|100", new InsightStore.ContentSnapshot("Bán khóa học giá rẻ",
                "Mua ngay http://a.example http://b.example www.c.example liên hệ token: tok12345678", "Toán", null,
                null, null, null, false, "VISIBLE", now - 3 * 3_600_000L, null, false));
        store.stats.put("POST|100", new InsightStore.ReportStats(3, 3, 3, Map.of("SPAM", 3)));
        store.owners.put(OWNER, new InsightStore.OwnerProfile(OWNER, "spammer", "Người Bán", "ACTIVE",
                now - 2 * 86_400_000L));
        store.activities.put(OWNER, new InsightStore.OwnerActivity(8, 4, 20, 10, 2, 1, 0, 0, 0, 5, 4));
    }

    @AfterEach
    void tearDown() {
        transport.release();
        if (gateway != null) gateway.shutdown();
    }

    private InsightService service(InsightSettings settings) {
        if (gateway != null) gateway.shutdown();
        gateway = new AiGateway(AiSettings.forTests("http://n8n.test/chat", ""), transport);
        AuditService audit = new AuditService(new AuditLogDAO() {
            @Override
            public void insert(Entry entry) {
                audits.add(entry);
            }
        }, null);
        InsightService created = new InsightService(settings, "qwen-test", store, jobs, gateway, audit, clock);
        created.setReviewSink((userId, review) -> {
            if (userId == MOD) sent.add(review);
        });
        created.setChangeListener(changes::release);
        return created;
    }

    private static UserAccess moderator(Permission... permissions) {
        return new UserAccess(MOD, List.of("MODERATOR"), 50,
                permissions.length == 0 ? EnumSet.of(Permission.REPORT_VIEW, Permission.REPORT_HANDLE)
                        : EnumSet.of(permissions[0], permissions), false);
    }

    private static AuditService.Actor who() {
        return AuditService.Actor.user(MOD, "mod", "127.0.0.1");
    }

    private void awaitFinished() throws InterruptedException {
        assertTrue(changes.tryAcquire(8, TimeUnit.SECONDS), "Phân tích không kết thúc kịp");
    }

    private static JsonObject assessment(String category, String severity, double confidence, String action,
                                         String coverage) {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("category", category);
        json.addProperty("severity", severity);
        json.addProperty("confidence", confidence);
        json.addProperty("summary", "Bài viết quảng cáo lặp lại.");
        json.addProperty("explanation", "Ba người báo cáo, nội dung có 3 liên kết.");
        json.addProperty("suggestedAction", action);
        json.addProperty("coverage", coverage);
        json.addProperty("model", "qwen-answer");
        return json;
    }

    // ------------------------------------------------------------------ gợi ý kiểm duyệt

    @Test
    void analyzeReportSendsRedactedEvidenceAndStoresSuggestionOnly() throws Exception {
        transport.hold();
        transport.then(body -> assessment("SPAM", "HIGH", 0.9, "HIDE", "EXCERPT"));
        AiReviewDTO pending = service.analyzeReport(moderator(), who(), 41);
        assertEquals(AiReviewDTO.PENDING, pending.getStatus());
        assertEquals(41, pending.getReportId());
        assertThrows(IllegalStateException.class, () -> service.analyzeReport(moderator(), who(), 41),
                "Không phân tích chồng khi đang chờ kết quả");
        transport.release();
        awaitFinished();

        JsonObject body = transport.bodies().get(0);
        assertEquals(MODERATION_URL, transport.urls().get(0));
        assertEquals("moderation", body.get("kind").getAsString());
        assertEquals(3, body.get("version").getAsInt());
        assertEquals("qwen-test", body.get("model").getAsString());
        assertTrue(body.has("correlationId"));
        String text = body.toString();
        for (String secret : List.of("abc123secret", "tok12345678", "email")) {
            assertFalse(text.contains(secret), () -> "Bằng chứng còn chứa " + secret + ": " + text);
        }
        List<String> signals = pending.getSignals();
        assertTrue(signals.get(0).startsWith("3 báo cáo cho nội dung này (3 còn mở) từ 3 người khác nhau"), signals::toString);
        assertTrue(signals.contains("Tài khoản chủ sở hữu mới tạo 2 ngày trước"), signals::toString);
        assertTrue(signals.contains("Chủ sở hữu đăng 8 bài viết và 4 bình luận trong 24 giờ qua"), signals::toString);
        assertTrue(signals.contains("2 bài/bình luận khác của cùng người có nội dung giống hệt trong 7 ngày"));
        assertTrue(signals.contains("Lịch sử kiểm duyệt: 1 cảnh báo, 0 lần hạn chế, 0 nội dung bị ẩn/xóa"));
        assertTrue(signals.contains("Bị báo cáo 5 lần bởi 4 người trong 90 ngày (mọi nội dung)"));
        assertTrue(signals.contains("Nội dung chứa 3 liên kết"));
        assertEquals(8, body.getAsJsonObject("stats").get("ownerPosts24h").getAsInt());

        AiReviewDTO ready = service.reviewsForReport(moderator(Permission.REPORT_VIEW), 41).get(0);
        assertEquals(AiReviewDTO.READY, ready.getStatus());
        assertEquals("SPAM", ready.getCategory());
        assertEquals("HIGH", ready.getSeverity());
        assertEquals(90, ready.getConfidence());
        assertEquals("HIDE", ready.getSuggestedAction());
        assertEquals(AiReviewDTO.COVERAGE_FULL, ready.getCoverage(), "Bài viết ngắn: Server biết đã gửi toàn bộ");
        assertEquals("qwen-answer", ready.getModel());
        assertNull(ready.getDecision(), "AI không tự quyết định");
        assertEquals("PENDING", store.reports.get(41L).status(), "Báo cáo vẫn chờ kiểm duyệt viên xử lý");

        AiJobStore.Job job = jobs.all().get(0);
        assertEquals(AiJobStore.KIND_MODERATION, job.kind());
        assertEquals("report", job.targetType());
        assertEquals(41L, job.targetId());
        assertEquals("COMPLETED", job.status());
        assertEquals(0, jobs.usageOn(MOD, LocalDate.now(clock)), "Không tính vào hạn mức hỏi đáp cá nhân");
        assertEquals(1, audits.size());
        assertEquals("MODERATION_AI_ANALYZE", audits.get(0).action());
        assertEquals("41", audits.get(0).targetId());
        assertEquals(AiReviewDTO.READY, sent.get(sent.size() - 1).getStatus(), "Người yêu cầu nhận sự kiện");
    }

    @Test
    void permissionsAndPreconditionsAreChecked() throws Exception {
        assertThrows(PermissionDeniedException.class,
                () -> service.analyzeReport(moderator(Permission.REPORT_VIEW), who(), 41));
        assertThrows(PermissionDeniedException.class,
                () -> service.reviewsForReport(UserAccess.none(MOD), 41));
        assertThrows(java.util.NoSuchElementException.class, () -> service.analyzeReport(moderator(), who(), 999));
        store.reports.put(42L, new InsightStore.ReportContext(42, "POST", 100, OWNER, REPORTER, "SPAM", null,
                "RESOLVED", now - 60_000));
        assertThrows(IllegalStateException.class, () -> service.analyzeReport(moderator(), who(), 42));
        for (int i = 0; i < InsightService.HOURLY_LIMIT; i++) {
            store.createReview(new InsightStore.NewReview(500 + i, "POST", 1, MOD, "[]"));
        }
        IllegalStateException limited = assertThrows(IllegalStateException.class,
                () -> service.analyzeReport(moderator(), who(), 41));
        assertTrue(limited.getMessage().contains("1 giờ"));
        assertTrue(transport.bodies().isEmpty(), "Không gọi AI khi bị từ chối");
        assertTrue(audits.isEmpty());
    }

    @Test
    void notConfiguredExplainsWhichSettingIsMissing() {
        service = service(InsightSettings.forTests("", ""));
        assertTrue(service.moderationUnavailableReason().contains("NEXORA_MODERATION_URL"));
        assertTrue(service.securityUnavailableReason().contains("NEXORA_SECURITY_URL"));
        assertThrows(IllegalStateException.class, () -> service.analyzeReport(moderator(), who(), 41));
        assertThrows(IllegalStateException.class, () -> service.requestSecurityReport(who(), 24));
    }

    @Test
    void documentCoverageDependsOnTheIndex() throws Exception {
        store.reports.put(43L, new InsightStore.ReportContext(43, "DOCUMENT", 12, OWNER, REPORTER, "COPYRIGHT",
                null, "PENDING", now));
        store.contents.put("DOCUMENT|12", new InsightStore.ContentSnapshot("Giáo trình", "Bản scan sách", "Toán",
                "gt.pdf", "pdf", "DOCUMENT", 1024L, true, "APPROVED", now - 86_400_000L, null, false));
        transport.then(body -> assessment("COPYRIGHT", "MEDIUM", 60, "HIDE", "EXCERPT"));
        service.analyzeReport(moderator(), who(), 43);
        awaitFinished();
        JsonObject body = transport.bodies().get(0);
        assertFalse(body.getAsJsonObject("document").get("indexed").getAsBoolean());
        AiReviewDTO first = service.reviewsForReport(moderator(), 43).get(0);
        assertEquals(AiReviewDTO.COVERAGE_METADATA, first.getCoverage(), "Chưa lập chỉ mục thì AI chỉ thấy mô tả");
        assertTrue(first.getSignals().contains("Tài liệu chưa được lập chỉ mục: AI chỉ thấy tên, mô tả và định dạng tệp"));

        store.contents.put("DOCUMENT|12", new InsightStore.ContentSnapshot("Giáo trình", "Bản scan sách", "Toán",
                "gt.pdf", "pdf", "DOCUMENT", 1024L, true, "APPROVED", now - 86_400_000L, null, true));
        transport.then(body2 -> assessment("COPYRIGHT", "MEDIUM", 60, "HIDE", "EXCERPT"));
        service.analyzeReport(moderator(), who(), 43);
        awaitFinished();
        assertEquals(AiReviewDTO.COVERAGE_EXCERPT, service.reviewsForReport(moderator(), 43).get(0).getCoverage());
    }

    @Test
    void userReportSendsRecentItemsRedacted() throws Exception {
        store.reports.put(44L, new InsightStore.ReportContext(44, "USER", OWNER, null, REPORTER, "HARASSMENT",
                null, "PENDING", now));
        store.contents.put("USER|" + OWNER, new InsightStore.ContentSnapshot("spammer", "Người Bán", null, null, null,
                null, null, false, "ACTIVE", now - 86_400_000L, null, false));
        store.items.put(OWNER, List.of(new InsightStore.OwnerItem("COMMENT", 7, null,
                "mật khẩu: hunter2024 nhé", "VISIBLE", now - 3_600_000L)));
        transport.then(body -> assessment("HARASSMENT", "LOW", 40, "WARN", "FULL"));
        service.analyzeReport(moderator(), who(), 44);
        awaitFinished();
        JsonObject content = transport.bodies().get(0).getAsJsonObject("content");
        assertEquals("spammer", content.get("username").getAsString());
        String excerpt = content.getAsJsonArray("recentItems").get(0).getAsJsonObject().get("excerpt").getAsString();
        assertFalse(excerpt.contains("hunter2024"), excerpt);
        assertEquals(AiReviewDTO.COVERAGE_EXCERPT, service.reviewsForReport(moderator(), 44).get(0).getCoverage());
    }

    @Test
    void failuresAreStoredWithReadableMessages() throws Exception {
        transport.then(body -> {
            throw new AiException(AiException.Code.REJECTED, "Model chưa được cài trên máy AI");
        });
        service.analyzeReport(moderator(), who(), 41);
        awaitFinished();
        AiReviewDTO failed = service.reviewsForReport(moderator(), 41).get(0);
        assertEquals(AiReviewDTO.FAILED, failed.getStatus());
        assertEquals("Model chưa được cài trên máy AI", failed.getErrorMessage());
        assertNull(failed.getCategory());
        assertEquals("FAILED", jobs.all().get(0).status());

        transport.then(body -> assessment("VIRUS", "HIGH", 50, "DELETE", "FULL"));
        service.analyzeReport(moderator(), who(), 41);
        awaitFinished();
        AiReviewDTO invalid = service.reviewsForReport(moderator(), 41).get(0);
        assertEquals(AiReviewDTO.FAILED, invalid.getStatus(), "Nhãn lạ của model không được lưu");
        assertNull(invalid.getSuggestedAction());
    }

    @Test
    void interruptedReviewsFromPreviousRunAreFailedOnRecover() throws Exception {
        long stale = store.seedPendingReview(41, MOD, now - 60_000);
        transport.then(body -> assessment("CLEAN", "LOW", 70, "DELETE", "FULL"));
        service.analyzeReport(moderator(), who(), 41);
        awaitFinished();
        InsightStore.Review old = store.review(stale).orElseThrow();
        assertEquals(InsightStore.FAILED, old.status());
        assertEquals(InsightService.RESTART_MESSAGE, old.errorMessage());
        AiReviewDTO clean = service.reviewsForReport(moderator(), 41).get(0);
        assertEquals("CLEAN", clean.getCategory());
        assertEquals("NONE", clean.getSeverity());
        assertEquals("NONE", clean.getSuggestedAction(), "Không vi phạm thì không đề xuất xử lý");
    }

    // ------------------------------------------------------------------ phân tích bảo mật

    @Test
    void securityReportUsesRuleRiskAndRedactedEvidence() throws Exception {
        store.byIp.put("LOGIN_FAILED", List.of(new InsightStore.SourceCount("10.0.0.5", 40, 6, now - 7_200_000L,
                now - 60_000L)));
        store.eventCounts.add(new InsightStore.EventCount("LOGIN_FAILED", "LOW", 40, now - 60_000L));
        store.eventRows.put("ADMIN_LOGIN_DENIED", List.of(new InsightStore.EventRow("ADMIN_LOGIN_DENIED", "MEDIUM",
                8L, "binh", "10.0.0.8", "token=abcdefgh12345 bị từ chối", now - 1000)));
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", true);
            json.addProperty("report", "## Tóm tắt\nCó dấu hiệu dò mật khẩu từ 10.0.0.5.");
            json.addProperty("riskLevel", "LOW");
            json.addProperty("model", "qwen-answer");
            return json;
        });
        InsightStore.SecurityReport pending = service.requestSecurityReport(who(), 24);
        awaitFinished();

        JsonObject body = transport.bodies().get(0);
        assertEquals(SECURITY_URL, transport.urls().get(0));
        assertEquals("security", body.get("kind").getAsString());
        assertEquals("HIGH", body.get("ruleRiskLevel").getAsString());
        assertEquals("PASSWORD_SPRAY", body.getAsJsonArray("findings").get(0).getAsJsonObject().get("code").getAsString());
        assertFalse(body.toString().contains("abcdefgh12345"), "Mô tả sự kiện được che bí mật");
        assertEquals(24, body.getAsJsonObject("window").get("hours").getAsInt());

        InsightStore.SecurityReport ready = store.securityReport(pending.id()).orElseThrow();
        assertEquals(InsightStore.READY, ready.status());
        assertEquals("HIGH", ready.riskLevel(), "Mức rủi ro lấy từ luật, không lấy từ AI");
        assertEquals("qwen-answer", ready.model());
        assertEquals(1, ready.findingCount());
        AiJobStore.Job job = jobs.all().get(0);
        assertEquals(AiJobStore.KIND_SECURITY, job.kind());
        assertEquals("security_report", job.targetType());
        assertEquals("SECURITY_AI_REPORT", audits.get(0).action());

        String markdown = InsightService.markdown(ready);
        assertTrue(markdown.contains("Mức rủi ro theo luật: HIGH"), markdown);
        assertTrue(markdown.contains("[HIGH] Một IP thử đăng nhập nhiều tài khoản khác nhau"), markdown);
        assertTrue(markdown.contains("Có dấu hiệu dò mật khẩu từ 10.0.0.5."), markdown);
    }

    @Test
    void rulesWorkWithoutAiAndFailedReportKeepsFindings() throws Exception {
        service = service(InsightSettings.forTests(MODERATION_URL, ""));
        store.byUser.put("ADMIN_LOGIN_DENIED", List.of(new InsightStore.SourceCount("8", 2, 1, now - 1000, now)));
        SecuritySignals.Analysis analysis = service.analyzeSecurity(24);
        assertEquals("ADMIN_LOGIN_DENIED", analysis.findings().get(0).code());
        assertTrue(transport.bodies().isEmpty(), "Phân tích theo luật không gọi AI");

        service = service(InsightSettings.forTests(MODERATION_URL, SECURITY_URL));
        transport.then(body -> {
            throw new AiException(AiException.Code.BAD_RESPONSE, "hỏng");
        });
        InsightStore.SecurityReport report = service.requestSecurityReport(who(), 6);
        awaitFinished();
        InsightStore.SecurityReport failed = store.securityReport(report.id()).orElseThrow();
        assertEquals(InsightStore.FAILED, failed.status());
        assertEquals("MEDIUM", failed.riskLevel());
        assertNull(failed.content());
        assertNotNull(failed.errorMessage());
        String markdown = InsightService.markdown(failed);
        assertTrue(markdown.contains("Đăng nhập quản trị bị từ chối"), markdown);
        assertTrue(markdown.contains(failed.errorMessage()), markdown);
    }

    @Test
    void parseSignalsToleratesBrokenJson() {
        assertEquals(List.of("a", "b"), InsightService.parseSignals("[\"a\",\"b\"]"));
        assertTrue(InsightService.parseSignals("{hỏng").isEmpty());
        assertTrue(InsightService.parseSignals(null).isEmpty());
    }
}
