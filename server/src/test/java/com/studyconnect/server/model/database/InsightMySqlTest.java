package com.studyconnect.server.model.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.server.model.dao.InsightDAO;
import com.studyconnect.server.model.dao.InsightStore;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.util.ServerConfig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Kiểm tra SQL của InsightDAO trên MySQL thật đã chạy tới V15 (ghi rồi xóa dữ liệu thử). Chỉ chạy khi chỉ định rõ
 * database localhost, giống {@link RbacMySqlTest}:
 * <pre>
 * mvn test -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect
 *          -Dtest=InsightMySqlTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class InsightMySqlTest {
    private static final List<Long> users = new ArrayList<>();
    private static final String PREFIX = "ins_" + UUID.randomUUID().toString().substring(0, 8);
    /** Dải IP dành cho tài liệu (RFC 5737) cộng tiền tố ngẫu nhiên để không trùng dữ liệu khác. */
    private static final String IP = "198.51.100." + (1 + (int) (Math.random() * 200));
    private final InsightDAO dao = new InsightDAO();

    @BeforeAll
    static void configure() {
        ServerConfig config = ServerConfig.current().copy();
        config.set("db.url", System.getProperty("studyconnect.test.mysql.rbac.url"));
        config.set("db.username", System.getProperty("studyconnect.test.mysql.rbac.user", "root"));
        config.setDbPassword(null, true);
        DatabaseConnection.configure(config);
    }

    @AfterAll
    static void cleanup() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            execute(connection, "DELETE FROM security_events WHERE login_name LIKE ? OR detail LIKE ?", PREFIX + "%",
                    "%" + PREFIX + "%");
            execute(connection, "DELETE FROM ai_security_reports WHERE requested_by_name = ?", PREFIX);
            for (long id : users) {
                for (String sql : new String[]{
                        "DELETE FROM moderation_actions WHERE actor_user_id = ? OR target_user_id = ?",
                        "DELETE FROM content_reports WHERE reporter_id = ? OR target_owner_id = ?",
                        "DELETE FROM comments WHERE author_id = ? AND ? > 0",
                        "DELETE FROM posts WHERE author_id = ? AND ? > 0",
                        "DELETE FROM user_roles WHERE user_id = ? AND ? > 0",
                        "DELETE FROM users WHERE id = ? AND ? > 0"}) {
                    execute(connection, sql, id, id);
                }
            }
        } finally {
            DatabaseConnection.configure(ServerConfig.current());
        }
    }

    private static void execute(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            statement.executeUpdate();
        }
    }

    private static long insert(String sql, Object... parameters) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    private static void run(String sql, Object... parameters) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            execute(connection, sql, parameters);
        }
    }

    private static long newUser(String suffix) throws SQLException {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(PREFIX + suffix);
        dto.setEmail(PREFIX + suffix + "@example.invalid");
        dto.setFullName("Insight test " + suffix);
        long id = new UserDAO().createUser(dto, "1:AAAA:AAAA").getId();
        users.add(id);
        return id;
    }

    private static void event(String type, String severity, Long userId, String login, String ip, String when)
            throws SQLException {
        insert("INSERT INTO security_events (event_type, severity, user_id, login_name, source_ip, detail, created_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, " + when + ")", type, severity, userId, login, ip, "test " + PREFIX);
    }

    @Test
    void schemaHasTheInsightTables() throws Exception {
        assertTrue(SchemaFeatures.aiInsight());
        SchemaStatus.Result status = SchemaStatus.read();
        assertTrue(status.version() >= 15, status.describe());
        assertNotNull(dao.learningTotals(), "V14 đã có nên đếm được nội dung học tập");
    }

    @Test
    void evidenceReadsRealContentWithoutEmail() throws Exception {
        long owner = newUser("owner");
        long reporter = newUser("rep");
        long other = newUser("other");
        long post = insert("INSERT INTO posts (author_id, title, content, subject) VALUES (?, ?, ?, ?)", owner,
                "Bán khóa học", "Mua ngay khóa học " + PREFIX, "Toán");
        insert("INSERT INTO posts (author_id, title, content) VALUES (?, ?, ?)", owner, "Bán lại",
                "Mua ngay khóa học " + PREFIX);
        long comment = insert("INSERT INTO comments (post_id, author_id, content) VALUES (?, ?, ?)", post, owner,
                "Liên hệ mình nhé");
        long first = insert("INSERT INTO content_reports (target_type, target_id, target_owner_id, reporter_id, reason,"
                + " detail) VALUES ('POST', ?, ?, ?, 'SPAM', 'Quảng cáo')", post, owner, reporter);
        insert("INSERT INTO content_reports (target_type, target_id, target_owner_id, reporter_id, reason)"
                + " VALUES ('POST', ?, ?, ?, 'SCAM')", post, owner, other);
        insert("INSERT INTO moderation_actions (actor_user_id, actor_name, action, target_type, target_id,"
                + " target_user_id) VALUES (?, 'mod', 'USER_WARN', 'USER', ?, ?)", other, owner, owner);

        InsightStore.ReportContext report = dao.report(first).orElseThrow();
        assertEquals("POST", report.targetType());
        assertEquals(owner, report.ownerId());
        assertTrue(report.open());
        InsightStore.ReportStats stats = dao.reportStats("POST", post);
        assertEquals(2, stats.total());
        assertEquals(2, stats.open());
        assertEquals(2, stats.distinctReporters());
        assertEquals(1, stats.reasons().get("SCAM"));

        InsightStore.OwnerProfile profile = dao.owner(owner).orElseThrow();
        assertEquals(PREFIX + "owner", profile.username());
        InsightStore.OwnerActivity activity = dao.ownerActivity(owner, "POST", post);
        assertEquals(2, activity.posts24h());
        assertEquals(1, activity.comments24h());
        assertEquals(1, activity.duplicates7d(), "Bài thứ hai trùng y nội dung");
        assertEquals(1, activity.warnings());
        assertEquals(2, activity.reportsAgainst90d());
        assertEquals(2, activity.reportersAgainst90d());

        InsightStore.ContentSnapshot postContent = dao.content("POST", post).orElseThrow();
        assertEquals("Bán khóa học", postContent.title());
        assertEquals("Toán", postContent.subject());
        assertFalse(postContent.hasAttachment());
        InsightStore.ContentSnapshot commentContent = dao.content("COMMENT", comment).orElseThrow();
        assertEquals("Bán khóa học", commentContent.parentTitle());
        InsightStore.ContentSnapshot account = dao.content("USER", owner).orElseThrow();
        assertEquals(PREFIX + "owner", account.title());
        assertFalse(account.toString().contains("@example.invalid"), "Không đọc email");
        assertTrue(dao.content("POST", Long.MAX_VALUE - 1).isEmpty());
        assertEquals(3, dao.recentItems(owner, 8).size());
    }

    @Test
    void reviewLifecycleAndDecisionFromModerationHistory() throws Exception {
        long owner = newUser("owner2");
        long reporter = newUser("rep2");
        long moderator = newUser("mod2");
        long post = insert("INSERT INTO posts (author_id, title, content) VALUES (?, ?, ?)", owner, "Tiêu đề", "Nội dung");
        long reportId = insert("INSERT INTO content_reports (target_type, target_id, target_owner_id, reporter_id,"
                + " reason) VALUES ('POST', ?, ?, ?, 'SPAM')", post, owner, reporter);

        long reviewId = dao.createReview(new InsightStore.NewReview(reportId, "POST", post, moderator, "[\"a\"]"));
        dao.attachReviewJob(reviewId, 777);
        assertTrue(dao.hasPendingReview(reportId));
        assertEquals(1, dao.countReviewsSince(moderator, System.currentTimeMillis() - 60_000));
        InsightStore.ReviewResult result = new InsightStore.ReviewResult("SPAM", "HIGH", 88, "Quảng cáo.", "Giải thích",
                "HIDE", "FULL", "qwen-test");
        assertTrue(dao.finishReview(reviewId, InsightStore.READY, result, null));
        assertFalse(dao.finishReview(reviewId, InsightStore.FAILED, null, "muộn"), "Chỉ kết thúc một lần");
        InsightStore.Review ready = dao.review(reviewId).orElseThrow();
        assertEquals(InsightStore.READY, ready.status());
        assertEquals(88, ready.confidence());
        assertEquals(777L, ready.jobId());
        assertEquals(PREFIX + "mod2", ready.requestedByName());
        assertNull(ready.decision(), "Báo cáo còn mở thì chưa có quyết định");
        assertFalse(dao.hasPendingReview(reportId));

        insert("INSERT INTO moderation_actions (actor_user_id, actor_name, action, target_type, target_id,"
                + " target_user_id, report_id) VALUES (?, ?, 'CONTENT_HIDE', 'POST', ?, ?, ?)", moderator,
                PREFIX + "mod2", post, owner, reportId);
        insert("INSERT INTO moderation_actions (actor_user_id, actor_name, action, target_type, target_id,"
                + " target_user_id, report_id) VALUES (?, ?, 'REPORT_RESOLVE', 'POST', ?, ?, ?)", moderator,
                PREFIX + "mod2", post, owner, reportId);
        run("UPDATE content_reports SET status = 'RESOLVED', resolved_by = ?, resolved_at = NOW()"
                + " WHERE id = ?", moderator, reportId);
        InsightStore.Decision decision = dao.review(reviewId).orElseThrow().decision();
        assertNotNull(decision);
        assertEquals("HIDE", decision.decision(), "Thao tác mạnh nhất được chọn");
        assertEquals(PREFIX + "mod2", decision.decidedByName());
        assertEquals(1, dao.reviewsForReport(reportId, 10).size());
        assertTrue(dao.recentReviews(50).stream().anyMatch(review -> review.id() == reviewId));

        long stale = dao.createReview(new InsightStore.NewReview(reportId, "POST", post, moderator, "[]"));
        assertTrue(dao.failInterrupted("khởi động lại", System.currentTimeMillis() + 5_000) >= 1);
        InsightStore.Review failed = dao.review(stale).orElseThrow();
        assertEquals(InsightStore.FAILED, failed.status());
        assertEquals("khởi động lại", failed.errorMessage());
    }

    @Test
    void securityAggregatesAndReports() throws Exception {
        long admin = newUser("admin");
        run("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE code = 'ADMIN'", admin);
        for (int i = 0; i < 6; i++) event("LOGIN_FAILED", "LOW", null, PREFIX + "acc" + i, IP, "NOW(3)");
        for (int i = 0; i < 5; i++) event("LOGIN_FAILED", "LOW", null, PREFIX + "victim", IP, "NOW(3)");
        event("LOGIN_SUCCEEDED", "INFO", admin, PREFIX + "victim", IP, "NOW(3) + INTERVAL 1 SECOND");
        event("LOGIN_SUCCEEDED", "INFO", admin, PREFIX + "admin", "203.0.113.7", "NOW(3) - INTERVAL 3 DAY");
        event("LOGIN_SUCCEEDED", "INFO", admin, PREFIX + "admin", "203.0.113.7", "NOW(3)");
        event("ADMIN_ROLE_GRANTED", "HIGH", admin, PREFIX + "admin", null, "NOW(3)");
        long since = System.currentTimeMillis() - 3_600_000L;

        InsightStore.SourceCount ip = dao.eventsByIp(List.of("LOGIN_FAILED"), since, 5).stream()
                .filter(row -> row.key().equals(IP)).findFirst().orElseThrow();
        assertEquals(11, ip.count());
        assertEquals(7, ip.distinctOther(), "6 tài khoản thử + 1 tài khoản bị nhắm");
        assertTrue(dao.eventsByLogin(List.of("LOGIN_FAILED"), since, 5).stream()
                .anyMatch(row -> row.key().equals(PREFIX + "victim") && row.count() == 5));
        assertTrue(dao.successAfterFailures(since, 5).stream()
                .anyMatch(row -> row.key().equals(IP + " → " + PREFIX + "victim") && row.count() == 5));
        assertTrue(dao.eventCounts(since).stream().anyMatch(row -> row.eventType().equals("LOGIN_FAILED")
                && row.count() >= 11));
        assertTrue(dao.events(List.of("ADMIN_ROLE_GRANTED"), since, 20).stream()
                .anyMatch(row -> (PREFIX + "admin").equals(row.loginName())));
        assertTrue(dao.eventsByUser(List.of("ADMIN_ROLE_GRANTED"), since, 1).stream()
                .anyMatch(row -> row.key().equals(String.valueOf(admin))));

        List<InsightStore.NewIpLogin> fresh = dao.adminLoginsFromNewIp(since, 30).stream()
                .filter(row -> row.userId() == admin).toList();
        assertEquals(1, fresh.size(), "Chỉ IP mới bị nêu, IP đã dùng 3 ngày trước thì không: " + fresh);
        assertEquals(IP, fresh.get(0).sourceIp());

        long reportId = dao.createSecurityReport(new InsightStore.NewSecurityReport(admin, PREFIX, 24,
                "{\"findings\":[]}", 0));
        dao.attachSecurityJob(reportId, 778);
        assertTrue(dao.finishSecurityReport(reportId, InsightStore.READY, "HIGH", "## Tóm tắt", "qwen-test", null));
        assertFalse(dao.finishSecurityReport(reportId, InsightStore.FAILED, null, null, null, "muộn"));
        InsightStore.SecurityReport report = dao.securityReport(reportId).orElseThrow();
        assertEquals("HIGH", report.riskLevel());
        assertEquals("## Tóm tắt", report.content());
        assertEquals(778L, report.jobId());
        assertNotNull(report.completedAt());
        assertTrue(dao.securityReports(20).stream().anyMatch(row -> row.id() == reportId));
    }
}
