package com.studyconnect.server.service;

import com.studyconnect.common.dto.ContributionStatsDTO;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.server.model.dao.DocumentStatsStore;
import com.studyconnect.server.model.dao.InMemoryDocumentStatsStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class DocumentStatsServiceTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final long HOUR = 3_600_000L;

    private final AtomicLong now = new AtomicLong(
            ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZONE).toInstant().toEpochMilli());
    private DocumentTestFixture f;
    private InMemoryDocumentStatsStore store;
    private DocumentStatsService stats;

    @BeforeEach
    void setUp() throws Exception {
        f = new DocumentTestFixture(901, 1024 * 1024);
        f.documentDAO.setClock(now::get);
        store = new InMemoryDocumentStatsStore(f.documentDAO, f.users, now::get);
        stats = new DocumentStatsService(store, new DocumentStatsService.Settings(3000, 3, 0, null), ZONE, now::get);
        f.documents.useStats(stats);
    }

    private DocumentDTO publicDoc(long userId, String title) throws Exception {
        return f.uploadPublic(userId, title, title.replace(' ', '-') + ".pdf");
    }

    private DocumentService.Saved uploadWithHash(long userId, String requestId, String sha) throws Exception {
        DocumentCommandDTO meta = DocumentTestFixture.meta("Tệp " + requestId.substring(0, 4), "CTDL",
                DocumentDTO.PUBLIC, 0);
        meta.setRequestId(requestId);
        DocumentService.UploadPlan plan = f.documents.prepareUpload(userId, meta, "tep.pdf", 500);
        return f.documents.saveUpload(plan, UUID.randomUUID() + ".pdf", sha);
    }

    @Test
    void downloadsAndViewsCountOncePerUserPerDayAndNeverForTheUploader() throws Exception {
        DocumentDTO doc = publicDoc(f.an, "Giáo trình");

        assertTrue(stats.recordDownload(f.binh, doc));
        assertFalse(stats.recordDownload(f.binh, doc), "Tải lại trong 24 giờ không được tính");
        assertFalse(stats.recordDownload(f.an, doc), "Người tải lên tự tải không được tính");
        assertEquals(1, f.documentDAO.downloads(doc.getId()));
        assertEquals(3, store.storedAccesses(DocumentStatsStore.Kind.DOWNLOAD), "Mọi lượt tải đều được lưu");

        now.addAndGet(25 * HOUR);
        assertTrue(stats.recordDownload(f.binh, doc), "Sau 24 giờ được tính lại");
        assertEquals(2, f.documentDAO.downloads(doc.getId()));

        assertTrue(stats.recordView(f.chi, doc));
        assertFalse(stats.recordView(f.chi, doc));
        assertFalse(stats.recordView(f.an, doc));
        assertEquals(1, f.documentDAO.views(doc.getId()));
        assertEquals(1, store.storedAccesses(DocumentStatsStore.Kind.VIEW), "Lượt xem không được tính thì không lưu");

        f.documents.moderate(doc.getId(), DocumentDTO.HIDDEN, "Kiểm tra");
        doc.setStatus(DocumentDTO.HIDDEN);
        assertFalse(stats.recordDownload(f.dung, doc), "Tài liệu bị ẩn không được tính");
        assertEquals(2, f.documentDAO.downloads(doc.getId()));
    }

    @Test
    void quotaLimitsDailyUploadsTotalBytesAndCanBeRaisedPerUser() throws Exception {
        for (int i = 0; i < 3; i++) publicDoc(f.an, "Tài liệu " + i);
        IllegalStateException daily = assertThrows(IllegalStateException.class, () -> publicDoc(f.an, "Thứ tư"));
        assertTrue(daily.getMessage().contains("trong 24 giờ qua (tối đa 3)"), daily.getMessage());
        publicDoc(f.binh, "Người khác vẫn tải được");

        now.addAndGet(25 * HOUR);
        IllegalStateException bytes = assertThrows(IllegalStateException.class, () -> publicDoc(f.an, "Quá dung lượng"));
        assertTrue(bytes.getMessage().contains("Vượt quota thư viện"), bytes.getMessage());

        stats.setQuota(f.an, 1, 10, "Trợ giảng", f.dung);
        DocumentStatsService.EffectiveQuota quota = stats.quota(f.an);
        assertTrue(quota.custom());
        assertEquals(1024L * 1024L, quota.maxBytes());
        assertEquals(10, quota.dailyUploads());
        assertEquals("Trợ giảng", quota.override().orElseThrow().note());
        publicDoc(f.an, "Sau khi tăng quota");

        assertThrows(IllegalArgumentException.class, () -> stats.setQuota(f.an, 0, null, null, f.dung));
        assertThrows(IllegalArgumentException.class, () -> stats.setQuota(f.an, null, 1001, null, f.dung));
        stats.setQuota(f.an, null, null, null, f.dung);
        assertFalse(stats.quota(f.an).custom(), "Để trống cả hai = về mặc định");
    }

    @Test
    void sameUserCannotReuploadTheSameFileButRetriesAndOtherUsersCan() throws Exception {
        String sha = DocumentTestFixture.sha("cùng-nội-dung");
        String request = UUID.randomUUID().toString();
        DocumentService.Saved first = uploadWithHash(f.an, request, sha);
        assertTrue(first.created());
        DocumentService.Saved retry = uploadWithHash(f.an, request, sha);
        assertFalse(retry.created(), "Client gửi lại cùng yêu cầu: trả tài liệu cũ");
        assertEquals(first.document().getId(), retry.document().getId());

        IllegalStateException duplicate = assertThrows(IllegalStateException.class,
                () -> uploadWithHash(f.an, UUID.randomUUID().toString(), sha));
        assertTrue(duplicate.getMessage().contains("Bạn đã chia sẻ tệp này"), duplicate.getMessage());
        assertTrue(uploadWithHash(f.binh, UUID.randomUUID().toString(), sha).created(),
                "Người khác tải cùng tệp vẫn được (quản trị viên thấy trong mục trùng lặp)");

        f.documents.delete(f.an, first.document().getId());
        assertTrue(uploadWithHash(f.an, UUID.randomUUID().toString(), sha).created(), "Đã xóa bản cũ thì tải lại được");
    }

    @Test
    void leaderboardsCountOnlyActivePublicDocumentsOfActiveAccounts() throws Exception {
        DocumentDTO first = publicDoc(f.an, "Đề cương");
        publicDoc(f.an, "Bài tập");
        f.uploadToGroup(f.an, f.privateGroup, "Tài liệu nhóm", "nhom.pdf");
        DocumentDTO binhDoc = publicDoc(f.binh, "Ghi chú");
        DocumentDTO chiDoc = publicDoc(f.chi, "Sẽ bị ẩn");
        f.documents.moderate(chiDoc.getId(), DocumentDTO.HIDDEN, "Vi phạm");

        stats.recordDownload(f.chi, first);
        stats.recordDownload(f.dung, first);
        stats.recordDownload(f.binh, first);
        stats.recordDownload(f.binh, first);
        stats.recordDownload(f.an, binhDoc);

        LeaderboardDTO week = stats.leaderboard(LeaderboardDTO.WEEK);
        assertTrue(week.isDownloadsAvailable());
        assertEquals(List.of(f.an, f.binh), week.getTopUploaders().stream().map(LeaderboardDTO.Entry::getUserId).toList(),
                "Tài liệu nhóm và tài liệu bị ẩn không được tính");
        assertEquals(2, week.getTopUploaders().get(0).getValue());
        assertEquals(first.getId(), week.getTopDocuments().get(0).getDocumentId());
        assertEquals(3, week.getTopDocuments().get(0).getValue(), "Mỗi người chỉ tính một lần");
        assertEquals(1, week.getTopDocuments().get(0).getRank());
        assertEquals(f.an, week.getTopDownloadedUploaders().get(0).getUserId());
        assertEquals(3, week.getTopDownloadedUploaders().get(0).getValue());

        stats.recordDownload(f.chi, binhDoc);
        assertSame(week, stats.leaderboard(LeaderboardDTO.WEEK), "Kết quả được giữ 60 giây");
        f.users.lock(f.an);
        f.documents.moderate(binhDoc.getId(), DocumentDTO.HIDDEN, "Ẩn");
        LeaderboardDTO afterHide = stats.leaderboard(LeaderboardDTO.WEEK);
        assertNotSame(week, afterHide, "Ẩn tài liệu làm mới bảng xếp hạng ngay");
        assertTrue(afterHide.getTopUploaders().isEmpty(), "Tài khoản bị khóa và tài liệu bị ẩn không được tính");

        now.addAndGet(8 * 24 * HOUR);
        f.documents.moderate(binhDoc.getId(), DocumentDTO.ACTIVE, null);
        assertTrue(stats.leaderboard(LeaderboardDTO.WEEK).getTopDocuments().isEmpty(), "Ngoài 7 ngày");
        LeaderboardDTO all = stats.leaderboard(LeaderboardDTO.ALL);
        assertEquals(binhDoc.getId(), all.getTopDocuments().get(0).getDocumentId());
        assertEquals(2, all.getTopDocuments().get(0).getValue(), "Toàn thời gian dùng tổng lượt tải được tính");
        assertThrows(IllegalArgumentException.class, () -> stats.leaderboard("YEAR"));
    }

    @Test
    void myStatsSummarisesContributionQuotaAndTimeline() throws Exception {
        DocumentDTO shown = publicDoc(f.an, "Hiển thị");
        DocumentDTO hidden = publicDoc(f.an, "Bị ẩn");
        DocumentDTO removed = publicDoc(f.an, "Đã xóa");
        f.documents.moderate(hidden.getId(), DocumentDTO.HIDDEN, "Ẩn");
        f.documents.delete(f.an, removed.getId());
        stats.recordDownload(f.binh, shown);
        stats.recordDownload(f.chi, shown);
        stats.recordView(f.binh, shown);

        ContributionStatsDTO mine = stats.myStats(f.an);
        assertTrue(mine.isDetailedStats());
        assertEquals(2, mine.getTotalDocuments());
        assertEquals(1, mine.getActiveDocuments());
        assertEquals(1, mine.getHiddenDocuments());
        assertEquals(1, mine.getDeletedDocuments());
        assertEquals(2, mine.getTotalDownloads());
        assertEquals(1, mine.getTotalViews());
        assertEquals(2, mine.getDownloadsLast30Days());
        assertEquals(2000, mine.getUsedBytes(), "Tài liệu đã xóa không tính vào dung lượng");
        assertEquals(3000, mine.getQuotaBytes());
        assertEquals(3, mine.getUploadsLast24Hours(), "Tài liệu đã xóa vẫn tính vào giới hạn mỗi ngày");
        assertEquals(3, mine.getDailyUploadLimit());
        assertEquals(1024 * 1024, mine.getMaxFileBytes());
        assertEquals(12, mine.getTimeline().size());
        StatsPointDTO december = mine.getTimeline().get(11);
        assertEquals("12/2026", december.getLabel());
        assertEquals(3, december.getUploads());
        assertEquals(2, december.getDownloads());
        assertEquals(1, december.getViews());
        assertEquals(2, mine.getRecentDocuments().size(), "Lịch sử đóng góp: tài liệu chưa xóa");
        assertEquals(shown.getId(), mine.getTopDocuments().get(0).getId());
    }

    @Test
    void withoutV12TheOldDownloadCounterAndDefaultQuotaKeepWorking() throws Exception {
        store.simulateMissingV12();
        DocumentDTO doc = publicDoc(f.an, "Trước V12");
        assertTrue(stats.recordDownload(f.binh, doc));
        assertTrue(stats.recordDownload(f.binh, doc), "Trước V12 chưa có chống tải lặp");
        assertFalse(stats.recordDownload(f.an, doc), "Người tải lên vẫn không được tính");
        assertFalse(stats.recordView(f.binh, doc));
        assertEquals(2, f.documentDAO.downloads(doc.getId()));
        assertFalse(stats.quota(f.an).custom());
        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> stats.setQuota(f.an, 10, null, null, f.dung));
        assertTrue(missing.getMessage().contains("V12"));
        LeaderboardDTO week = stats.leaderboard(LeaderboardDTO.WEEK);
        assertFalse(week.isDownloadsAvailable());
        assertTrue(week.getTopDocuments().isEmpty());
        assertEquals(1, week.getTopUploaders().size(), "Xếp hạng người chia sẻ chỉ cần bảng documents");
        assertEquals(2, stats.leaderboard(LeaderboardDTO.ALL).getTopDocuments().get(0).getValue());
        assertFalse(stats.myStats(f.an).isDetailedStats());
    }

    @Test
    void timelineBucketsFollowServerDaysMondaysAndMonths() {
        long nowMillis = now.get();
        List<StatsPointDTO> days = StatsTimeline.buckets(StatsTimeline.Granularity.DAY, 3, ZONE, nowMillis);
        assertEquals(List.of("18/12", "19/12", "20/12"), days.stream().map(StatsPointDTO::getLabel).toList());
        List<StatsPointDTO> weeks = StatsTimeline.buckets(StatsTimeline.Granularity.WEEK, 2, ZONE, nowMillis);
        assertEquals(List.of("07/12", "14/12"), weeks.stream().map(StatsPointDTO::getLabel).toList(),
                "20/12/2026 là Chủ nhật: tuần bắt đầu thứ Hai 14/12");
        List<StatsPointDTO> months = StatsTimeline.buckets(StatsTimeline.Granularity.MONTH, 2, ZONE, nowMillis);
        assertEquals(List.of("11/2026", "12/2026"), months.stream().map(StatsPointDTO::getLabel).toList());

        long monday = java.time.LocalDate.of(2026, 12, 14).toEpochDay();
        long earlier = java.time.LocalDate.of(2026, 11, 30).toEpochDay();
        StatsTimeline.add(weeks, StatsTimeline.Granularity.WEEK, ZONE, List.of(
                new DocumentStatsStore.DayCount(monday + 2, 4, 0), new DocumentStatsStore.DayCount(monday - 1, 1, 0),
                new DocumentStatsStore.DayCount(earlier, 9, 0)), (point, day) -> point.setUploads(point.getUploads()
                + day.count()));
        assertEquals(1, weeks.get(0).getUploads(), "Chủ nhật 13/12 thuộc tuần 07/12");
        assertEquals(4, weeks.get(1).getUploads());
        assertEquals(13L * 24 * 3600 + 10 * 3600 + 1, StatsTimeline.windowSeconds(weeks, nowMillis),
                "Cửa sổ bắt đầu từ 00:00 thứ Hai 07/12 tới 10:00 ngày 20/12");
        assertEquals(7 * 3600, StatsTimeline.offsetSeconds(ZONE, nowMillis));
    }
}
