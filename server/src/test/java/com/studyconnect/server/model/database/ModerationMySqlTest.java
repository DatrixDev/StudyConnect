package com.studyconnect.server.model.database;

import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.ModerationDAO;
import com.studyconnect.server.model.dao.ModerationStore;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.util.ServerConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm tra SQL của ModerationDAO trên MySQL thật đã chạy V10 + V11 (ghi rồi xóa dữ liệu thử).
 * Chỉ chạy khi chỉ định rõ database localhost, giống {@link RbacMySqlTest}:
 * <pre>
 * mvn test -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect
 *          -Dtest=ModerationMySqlTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class ModerationMySqlTest {
    private static final List<Long> created = new ArrayList<>();
    private static final String PREFIX = "mdt_" + UUID.randomUUID().toString().substring(0, 8);
    private final ModerationDAO dao = new ModerationDAO();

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
            for (String sql : new String[]{
                    "DELETE FROM moderation_actions WHERE actor_user_id = ? OR target_user_id = ?",
                    "DELETE FROM user_restrictions WHERE user_id = ? OR created_by = ?",
                    "DELETE FROM content_reports WHERE reporter_id = ? OR target_owner_id = ?",
                    "DELETE FROM users WHERE id = ? AND ? > 0"}) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    for (long id : created) {
                        statement.setLong(1, id);
                        statement.setLong(2, id);
                        statement.executeUpdate();
                    }
                }
            }
        } finally {
            DatabaseConnection.configure(ServerConfig.current());
        }
    }

    private static long newUser(String suffix) throws SQLException {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(PREFIX + suffix);
        dto.setEmail(PREFIX + suffix + "@example.invalid");
        dto.setFullName("Moderation test " + suffix);
        long id = new UserDAO().createUser(dto, "1:AAAA:AAAA").getId();
        created.add(id);
        return id;
    }

    @Test
    void schemaIsAtV11AndDocumentCountsReadTheNewTable() throws Exception {
        SchemaStatus.Result status = SchemaStatus.read();
        assertTrue(status.upToDate(), status.describe());
        assertTrue(status.version() >= 11);
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM content_reports WHERE legacy_document_report_id IS NOT NULL");
             ResultSet result = statement.executeQuery()) {
            result.next();
            long copied = result.getLong(1);
            try (PreparedStatement legacy = connection.prepareStatement(
                    "SELECT COUNT(*) FROM document_reports r JOIN documents d ON d.id = r.document_id");
                 ResultSet legacyCount = legacy.executeQuery()) {
                legacyCount.next();
                assertEquals(legacyCount.getLong(1), copied, "mọi báo cáo tài liệu cũ đã được chép sang V11");
            }
        }
        assertDoesNotThrow(() -> new com.studyconnect.server.model.dao.DocumentDAO().findForAdmin(5));
    }

    @Test
    void reportsAreDeduplicatedFilteredClaimedAndClosed() throws Exception {
        long owner = newUser("owner");
        long reporter = newUser("rep");
        long other = newUser("other");
        long moderator = newUser("mod");
        long first = dao.createReport(new ModerationStore.NewReport("USER", owner, owner, reporter, "HARASSMENT",
                "chi-tiet-" + PREFIX + " nhắn tin quấy rối"));
        assertTrue(first > 0);
        assertEquals(-1L, dao.createReport(new ModerationStore.NewReport("USER", owner, owner, reporter, "SPAM", null)),
                "một người chỉ có một báo cáo mở cho cùng đối tượng");
        long second = dao.createReport(new ModerationStore.NewReport("USER", owner, owner, other, "SCAM", null));
        assertEquals(2, dao.countReportsSince(reporter, 0) + dao.countReportsSince(other, 0));

        ModerationStore.Page<ReportDTO> open = dao.findReports(new ModerationStore.ReportFilter(null, "USER",
                "chi-tiet-" + PREFIX, 0, 50));
        assertEquals(1, open.total(), "tìm theo mô tả");
        assertEquals(2, dao.findReports(new ModerationStore.ReportFilter(null, "USER", PREFIX + "owner", 0, 50))
                .total(), "tìm theo tên tài khoản bị báo cáo");
        ReportDTO row = open.items().get(0);
        assertEquals("@" + PREFIX + "owner", row.getTargetTitle());
        assertEquals("Moderation test owner", row.getTargetPreview());
        assertEquals(2, row.getOpenReportsOnTarget());
        assertEquals(owner, row.getTargetOwnerId());
        assertNotNull(row.getReporterName());

        assertTrue(dao.claimReport(first, moderator));
        assertFalse(dao.claimReport(first, other), "đã có người nhận");
        assertEquals(ReportDTO.IN_REVIEW, dao.findReport(first).orElseThrow().status());
        assertTrue(dao.releaseReport(first));
        assertTrue(dao.closeReport(first, ReportDTO.DISMISSED, moderator, "Không vi phạm"));
        assertFalse(dao.closeReport(first, ReportDTO.RESOLVED, moderator, null), "đã đóng");
        long again = dao.createReport(new ModerationStore.NewReport("USER", owner, owner, reporter, "SPAM", null));
        assertTrue(again > 0, "báo cáo cũ đã đóng thì được báo cáo lại");
        assertFalse(dao.reopenReport(first), "đang có báo cáo mở khác của cùng người");

        List<ModerationStore.ClosedReport> closed = dao.closeOpenReports("USER", owner, ReportDTO.RESOLVED, moderator,
                "Đã khóa chức năng nhắn tin");
        assertEquals(2, closed.size(), "báo cáo mới của An và báo cáo của người khác");
        assertTrue(closed.stream().anyMatch(item -> item.reportId() == second && item.reporterId() == other));
        assertEquals(0, dao.findReports(new ModerationStore.ReportFilter(null, "USER", PREFIX + "owner", 0, 50))
                .total());
        assertEquals(1, dao.findReports(new ModerationStore.ReportFilter("DISMISSED", "USER", PREFIX + "owner", 0, 50))
                .total());
        assertEquals(1, dao.countReportsSince(reporter, System.currentTimeMillis() - 60_000L) - 1,
                "giới hạn tần suất đếm đúng theo giờ của Server Java (2 báo cáo của An trong 1 phút)");
        assertTrue(dao.reopenReport(first));
    }

    @Test
    void historyAndRestrictionsWorkWithPermissionService() throws Exception {
        long user = newUser("target");
        long moderator = newUser("actor");
        new RbacDAO().ensureDefaultRole(user);
        dao.recordAction(new ModerationStore.ActionEntry(moderator, PREFIX + "actor", "USER_WARN", "USER", user, user,
                null, "Ngôn từ thiếu tôn trọng", null));
        ModerationStore.Page<ModerationActionDTO> history = dao.findActions(
                new ModerationStore.ActionFilter(user, null, 0, 0, 50));
        assertEquals(1, history.total());
        assertEquals("USER_WARN", history.items().get(0).getAction());

        long now = System.currentTimeMillis();
        long active = dao.createRestriction(user, Permission.COMMENT_CREATE.name(), "Spam bình luận", 0L, moderator,
                now + 3_600_000L);
        long due = dao.createRestriction(user, Permission.MESSAGE_SEND.name(), "Hết hạn ngay", 0L, moderator,
                now - 1_000L);
        long forever = dao.createRestriction(user, Permission.POST_CREATE.name(), "Vô thời hạn", 0L, moderator, 0L);
        List<RestrictionDTO> current = dao.findActiveRestrictions(user);
        assertEquals(List.of(Permission.COMMENT_CREATE.name(), Permission.POST_CREATE.name()),
                current.stream().map(RestrictionDTO::getPermission).sorted().toList(),
                "hạn chế đã quá hạn không còn hiệu lực dù chưa được đánh dấu EXPIRED");
        assertTrue(dao.countRestrictedUsers() >= 1);

        PermissionService permissions = new PermissionService(new RbacDAO(), new UserDAO());
        permissions.useRestrictionStore(dao);
        assertFalse(permissions.has(user, Permission.COMMENT_CREATE));
        assertTrue(permissions.has(user, Permission.MESSAGE_SEND));
        PermissionDeniedException denied = assertThrows(PermissionDeniedException.class,
                () -> permissions.require(user, Permission.POST_CREATE));
        assertTrue(denied.getMessage().contains("vô thời hạn"), denied.getMessage());

        List<RestrictionDTO> expired = dao.expireDueRestrictions();
        assertTrue(expired.stream().anyMatch(item -> item.getId() == due));
        assertEquals(RestrictionDTO.EXPIRED, dao.findRestriction(due).orElseThrow().getStatus());
        assertTrue(dao.liftRestriction(active, moderator, "Đã nhắc nhở"));
        assertFalse(dao.liftRestriction(active, moderator, "lần hai"));
        assertTrue(dao.liftRestriction(forever, moderator, null));
        permissions.invalidate(user);
        assertTrue(permissions.has(user, Permission.COMMENT_CREATE));
        assertEquals(3, dao.findRestrictions(user, false, 0, 50).total());
        assertEquals(0, dao.findRestrictions(user, true, 0, 50).total());
    }
}
