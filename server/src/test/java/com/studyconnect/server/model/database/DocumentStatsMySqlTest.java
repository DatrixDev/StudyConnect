package com.studyconnect.server.model.database;

import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.server.model.dao.DocumentAdminDAO;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.DocumentStatsDAO;
import com.studyconnect.server.model.dao.DocumentStatsStore;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.service.DocumentStatsService;
import com.studyconnect.server.service.StatsTimeline;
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
 * Kiểm tra SQL thống kê tài liệu, quota và quản trị thư viện trên MySQL thật đã chạy V12 (ghi rồi xóa dữ liệu thử).
 * Chỉ chạy khi chỉ định rõ database localhost:
 * <pre>
 * mvn test -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect
 *          -Dtest=DocumentStatsMySqlTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class DocumentStatsMySqlTest {
    private static final List<Long> users = new ArrayList<>();
    private static final String PREFIX = "dst_" + UUID.randomUUID().toString().substring(0, 8);
    private final DocumentDAO documents = new DocumentDAO();
    private final DocumentStatsDAO stats = new DocumentStatsDAO(documents);
    private final DocumentAdminDAO admin = new DocumentAdminDAO();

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
            for (String sql : new String[]{
                    "DELETE FROM document_downloads WHERE user_id = ?",
                    "DELETE FROM document_views WHERE user_id = ?",
                    "DELETE FROM document_quotas WHERE user_id = ?",
                    "DELETE FROM user_restrictions WHERE user_id = ?",
                    "DELETE FROM documents WHERE uploader_id = ?",
                    "DELETE FROM users WHERE id = ?"}) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    for (long id : users) {
                        statement.setLong(1, id);
                        statement.executeUpdate();
                    }
                }
            }
        } finally {
            DatabaseConnection.configure(ServerConfig.current());
            SchemaFeatures.forget();
        }
    }

    private static long newUser(String suffix) throws SQLException {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(PREFIX + suffix);
        dto.setEmail(PREFIX + suffix + "@example.invalid");
        dto.setFullName("Stats test " + suffix);
        long id = new UserDAO().createUser(dto, "1:AAAA:AAAA").getId();
        users.add(id);
        return id;
    }

    private long newDocument(long uploader, String title, String sha, long size) throws SQLException {
        String stored = UUID.randomUUID() + ".pdf";
        return documents.insert(new DocumentDAO.NewDocument(uploader, UUID.randomUUID().toString(), PREFIX + " " + title,
                null, "Kiểm thử", "PDF", title + ".pdf", "pdf", "application/pdf", size, sha, stored, "PUBLIC",
                null)).id();
    }

    private static String sha(String text) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest((PREFIX + text).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static void ageAccesses(long userId, int hours) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            for (String table : new String[]{"document_downloads", "document_views"}) {
                try (PreparedStatement statement = connection.prepareStatement("UPDATE " + table
                        + " SET created_at = created_at - INTERVAL ? HOUR WHERE user_id = ?")) {
                    statement.setInt(1, hours);
                    statement.setLong(2, userId);
                    statement.executeUpdate();
                }
            }
        }
    }

    @Test
    void schemaIsAtV12WithCountersAndIndexes() throws Exception {
        SchemaStatus.Result status = SchemaStatus.read();
        assertTrue(status.upToDate(), status.describe());
        assertTrue(status.version() >= 12);
        assertTrue(SchemaFeatures.documentStats());
        assertTrue(stats.detailedStats());
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM information_schema.statistics "
                     + "WHERE table_schema = DATABASE() AND table_name = 'documents' "
                     + "AND index_name IN ('idx_documents_sha256', 'idx_documents_uploader_stats')");
             ResultSet result = statement.executeQuery()) {
            result.next();
            assertTrue(result.getInt(1) >= 2, "Đủ 2 chỉ mục mới của V12");
        }
    }

    @Test
    void accessesAreCountedOncePerDayAndFeedTimelinesAndLeaderboards() throws Exception {
        long owner = newUser("own");
        long reader = newUser("rd");
        long second = newUser("rd2");
        long doc = newDocument(owner, "giao-trinh", sha("a"), 4000);
        newDocument(owner, "bai-tap", sha("b"), 1000);

        assertTrue(stats.recordAccess(DocumentStatsStore.Kind.DOWNLOAD, doc, owner, reader, 300));
        assertFalse(stats.recordAccess(DocumentStatsStore.Kind.DOWNLOAD, doc, owner, reader, 300), "trong 24 giờ");
        assertFalse(stats.recordAccess(DocumentStatsStore.Kind.DOWNLOAD, doc, owner, owner, 300), "người tải lên");
        assertTrue(stats.recordAccess(DocumentStatsStore.Kind.DOWNLOAD, doc, owner, second, 300));
        assertTrue(stats.recordAccess(DocumentStatsStore.Kind.VIEW, doc, owner, reader, 300));
        assertFalse(stats.recordAccess(DocumentStatsStore.Kind.VIEW, doc, owner, reader, 300));
        assertEquals(2, documents.findById(doc, owner).orElseThrow().getDownloadCount());
        assertEquals(1, documents.findById(doc, owner).orElseThrow().getViewCount());

        DocumentAdminDAO.AccessSummary access = admin.accessSummary(doc);
        assertEquals(2, access.uniqueDownloaders());
        assertEquals(4, access.downloadEvents(), "mọi lượt tải đều được lưu, kể cả lượt không được tính");
        assertEquals(1, access.uniqueViewers());
        assertTrue(access.lastDownloadAt() > 0);

        ageAccesses(reader, 25);
        assertTrue(stats.recordAccess(DocumentStatsStore.Kind.DOWNLOAD, doc, owner, reader, 300), "sau 24 giờ");
        assertFalse(stats.recordAccess(DocumentStatsStore.Kind.DOWNLOAD, newDocument(owner, "gioi-han", sha("c"), 10),
                owner, reader, 1), "đã đạt giới hạn lượt được tính mỗi ngày của người tải");

        DocumentStatsStore.Totals totals = stats.totals(owner);
        assertEquals(3, totals.active());
        assertEquals(3, totals.downloads());
        assertEquals(1, totals.views());
        assertEquals(5010, totals.usedBytes());
        assertEquals(new DocumentStatsStore.Usage(5010, 3), stats.usage(owner));
        assertEquals(3, stats.countedSince(DocumentStatsStore.Kind.DOWNLOAD, owner, 30L * 24 * 3600));
        assertEquals(2, stats.countedSince(DocumentStatsStore.Kind.DOWNLOAD, owner, 3600), "1 lượt đã cũ hơn 1 giờ");

        DocumentStatsService service = new DocumentStatsService(stats,
                new DocumentStatsService.Settings(1L << 30, 30, 0, null));
        List<StatsPointDTO> days = service.timeline(StatsTimeline.Granularity.DAY, 3, owner);
        assertEquals(3, days.get(2).getUploads());
        assertEquals(5010, days.get(2).getUploadBytes());
        assertEquals(2, days.get(2).getDownloads());
        assertEquals(1, days.get(1).getDownloads() + days.get(0).getDownloads(), "lượt tải lùi 25 giờ nằm ở hôm qua");

        LeaderboardDTO week = service.leaderboard(LeaderboardDTO.WEEK);
        assertTrue(week.getTopDocuments().stream().anyMatch(entry -> entry.getDocumentId() == doc
                && entry.getValue() == 2), "tính số người tải khác nhau trong 7 ngày");
        assertTrue(week.getTopUploaders().stream().anyMatch(entry -> entry.getUserId() == owner
                && entry.getValue() == 3));
        assertTrue(week.getTopDownloadedUploaders().stream().anyMatch(entry -> entry.getUserId() == owner
                && entry.getValue() == 2));
        documents.setStatus(doc, "HIDDEN");
        service.invalidateLeaderboards();
        assertTrue(service.leaderboard(LeaderboardDTO.ALL).getTopDocuments().stream()
                .noneMatch(entry -> entry.getDocumentId() == doc), "tài liệu bị ẩn không được xếp hạng");
    }

    @Test
    void quotasDuplicatesAndAdminQueries() throws Exception {
        long owner = newUser("q");
        long other = newUser("q2");
        long manager = newUser("adm");
        String shared = sha("dup");
        long first = newDocument(owner, "trung-1", shared, 2048);
        long copy = newDocument(other, "trung-2", shared, 2048);
        long unique = newDocument(owner, "rieng", sha("solo"), 512);

        assertTrue(stats.findQuota(owner).isEmpty());
        stats.saveQuota(owner, 50, 5, "Trợ giảng", manager);
        DocumentStatsStore.Quota quota = stats.findQuota(owner).orElseThrow();
        assertEquals(50, quota.maxTotalMb());
        assertEquals(5, quota.maxDailyUploads());
        assertEquals("Stats test adm", quota.updatedByName());
        stats.saveQuota(owner, null, 8, null, manager);
        assertNull(stats.findQuota(owner).orElseThrow().maxTotalMb(), "cập nhật đè, null = dùng mặc định");

        assertEquals(first, documents.findOwnDuplicate(owner, shared, UUID.randomUUID().toString()).orElseThrow().getId(),
                "cùng người, cùng SHA-256, yêu cầu tải lên khác: là bản trùng");
        assertTrue(documents.findOwnDuplicate(manager, shared, UUID.randomUUID().toString()).isEmpty(),
                "người khác tải cùng tệp không bị coi là trùng của chính mình");

        DocumentAdminDAO.Page<DocumentAdminDAO.LibraryRow> dupPage = admin.findDocuments(new DocumentAdminDAO.Filter(
                PREFIX, null, null, null, true, false, 0, DocumentAdminDAO.Sort.OLDEST, 0, 50));
        assertEquals(List.of(first, copy), dupPage.items().stream().map(DocumentAdminDAO.LibraryRow::id).toList());
        assertEquals(1, dupPage.items().get(0).duplicates());
        assertEquals(1, admin.findDocuments(new DocumentAdminDAO.Filter(shared.substring(0, 12), null, null, null, false,
                false, owner, null, 0, 50)).total(), "tìm theo đầu SHA-256 và lọc theo người tải lên");
        DocumentAdminDAO.Page<DocumentAdminDAO.LibraryRow> paged = admin.findDocuments(new DocumentAdminDAO.Filter(
                null, null, null, null, false, false, owner, DocumentAdminDAO.Sort.SIZE, 1, 1));
        assertEquals(2, paged.total());
        assertEquals(List.of(unique), paged.items().stream().map(DocumentAdminDAO.LibraryRow::id).toList(),
                "phân trang và sắp xếp ở database");

        assertTrue(admin.duplicates(500).stream().anyMatch(group -> group.sha256().equals(shared)
                && group.documents() == 2 && group.uploaders() == 2));
        DocumentAdminDAO.UserUsage usage = admin.userUsage(5000).stream().filter(row -> row.userId() == owner)
                .findFirst().orElseThrow();
        assertEquals(2, usage.documents());
        assertEquals(2560, usage.usedBytes());
        assertEquals(8, usage.quotaDailyUploads());
        assertFalse(usage.uploadRestricted());
        DocumentAdminDAO.Overview overview = admin.overview();
        assertTrue(overview.total() >= 3);
        assertTrue(overview.duplicateGroups() >= 1);

        documents.softDelete(unique, owner);
        assertEquals(new DocumentStatsStore.Usage(2048, 2), stats.usage(owner),
                "tài liệu đã xóa không tính dung lượng nhưng vẫn tính lượt tải lên trong ngày");
        assertTrue(stats.deleteQuota(owner));
        assertFalse(stats.deleteQuota(owner));
    }
}
