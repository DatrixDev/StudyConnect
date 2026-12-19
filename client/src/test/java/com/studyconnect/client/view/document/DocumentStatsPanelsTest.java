package com.studyconnect.client.view.document;

import com.studyconnect.common.dto.ContributionStatsDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.common.ui.StateView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.studyconnect.client.view.StateViews.shown;
import static org.junit.jupiter.api.Assertions.*;

class DocumentStatsPanelsTest {
    private static ContributionStatsDTO stats(boolean detailed) {
        ContributionStatsDTO stats = new ContributionStatsDTO();
        stats.setDetailedStats(detailed);
        stats.setActiveDocuments(4);
        stats.setHiddenDocuments(1);
        stats.setTotalDownloads(27);
        stats.setTotalViews(80);
        stats.setDownloadsLast30Days(9);
        stats.setViewsLast30Days(30);
        stats.setUsedBytes(512L * 1024 * 1024);
        stats.setQuotaBytes(1024L * 1024 * 1024);
        stats.setUploadsLast24Hours(2);
        stats.setDailyUploadLimit(30);
        stats.setGeneratedAt(1_800_000_000_000L);
        List<StatsPointDTO> points = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            StatsPointDTO point = new StatsPointDTO();
            point.setLabel(String.format("%02d/2026", month));
            point.setUploads(month == 12 ? 3 : 0);
            point.setDownloads(month == 12 ? 9 : 0);
            point.setViews(month == 12 ? 30 : 0);
            points.add(point);
        }
        stats.setTimeline(points);
        DocumentDTO top = new DocumentDTO();
        top.setId(7);
        top.setTitle("Đề cương CTDL");
        top.setDownloadCount(20);
        stats.setTopDocuments(List.of(top));
        stats.setRecentDocuments(List.of(top));
        return stats;
    }

    @Test
    void contributionShowsServerNumbersAndHidesViewsWithoutV12() {
        ContributionPanel panel = new ContributionPanel();
        assertEquals(StateView.Kind.EMPTY, shown(panel).kind());
        assertTrue(shown(panel).titleText().contains("Chưa tải"));
        panel.showLoading();
        assertEquals(StateView.Kind.LOADING, shown(panel).kind());
        assertTrue(shown(panel).titleText().contains("Đang tải"));
        panel.setStats(stats(true));
        assertNull(shown(panel), "Có số liệu thì ẩn khung trạng thái");
        assertEquals("4", panel.cardValues().get(0));
        assertEquals("27", panel.cardValues().get(1));
        assertEquals("80", panel.cardValues().get(2));
        assertTrue(panel.cardValues().get(3).contains("/"), panel.cardValues().get(3));
        assertEquals(3, panel.chart().series().size());
        assertEquals(12, panel.chart().labels().size());

        panel.setStats(stats(false));
        assertEquals("--", panel.cardValues().get(2), "Server chưa có V12: không hiện số lượt xem giả");
        assertEquals(1, panel.chart().series().size(), "Chỉ còn cột tải lên");

        panel.showError("Mất kết nối tạm thời");
        assertNull(shown(panel), "Đã có số liệu thì giữ nguyên, chỉ báo lỗi ở chân trang");
        assertEquals("4", panel.cardValues().get(0));

        ContributionPanel failed = new ContributionPanel();
        AtomicInteger refreshes = new AtomicInteger();
        failed.setRefreshAction(refreshes::incrementAndGet);
        failed.showError("Server chưa bật thống kê tài liệu");
        StateView error = shown(failed);
        assertEquals(StateView.Kind.ERROR, error.kind());
        assertTrue(error.detailText().contains("Server chưa bật"));
        assertTrue(failed.messageText().contains("Server chưa bật"));
        assertTrue(error.actionButton().isVisible());
        error.actionButton().doClick();
        assertEquals(1, refreshes.get(), "Thử lại dùng đúng thao tác tải lại của màn hình");
    }

    private static LeaderboardDTO.Entry user(int rank, long id, String name, long value) {
        LeaderboardDTO.Entry entry = new LeaderboardDTO.Entry(id, name, null, value);
        entry.setRank(rank);
        return entry;
    }

    @Test
    void leaderboardRanksHighlightsCurrentUserAndExplainsMissingData() {
        LeaderboardPanel panel = new LeaderboardPanel();
        List<String> periods = new ArrayList<>();
        panel.setPeriodListener(periods::add);
        panel.setCurrentUserId(2);
        assertEquals(LeaderboardDTO.WEEK, panel.getPeriod());

        LeaderboardDTO board = new LeaderboardDTO();
        board.setPeriod(LeaderboardDTO.MONTH);
        board.setDownloadsAvailable(true);
        board.setGeneratedAt(1_800_000_000_000L);
        board.setTopUploaders(List.of(user(1, 1, "An", 5), user(1, 2, "Bình", 5), user(3, 3, "Chi", 2)));
        LeaderboardDTO.Entry doc = LeaderboardDTO.Entry.document(9, "Giải tích", "Toán", 1, "An", 12);
        doc.setRank(1);
        board.setTopDocuments(List.of(doc));
        board.setTopDownloadedUploaders(List.of());
        panel.setBoard(board);

        assertEquals(LeaderboardDTO.MONTH, panel.getPeriod(), "Đồng bộ nút theo kỳ Server trả về");
        assertEquals(List.of("#1 An: 5 tài liệu", "#1 Bình (Bạn): 5 tài liệu", "#3 Chi: 2 tài liệu"), panel.rows(0),
                "Bằng điểm thì cùng hạng");
        assertEquals(List.of("#1 Giải tích — An: 12 người tải"), panel.rows(1));
        assertTrue(panel.rows(2).isEmpty());
        assertTrue(periods.isEmpty(), "Hiển thị dữ liệu không gửi yêu cầu mới");

        panel.selectPeriod(LeaderboardDTO.ALL, true);
        assertEquals(List.of(LeaderboardDTO.ALL), periods);
        panel.selectPeriod("YEAR", true);
        assertEquals(1, periods.size(), "Bỏ qua kỳ không hợp lệ");
    }

    @Test
    void leaderboardStatesUseSharedStateViewAndRetryReloadsSelectedPeriod() {
        LeaderboardPanel panel = new LeaderboardPanel();
        assertEquals(StateView.Kind.EMPTY, shown(panel).kind());
        assertEquals("Chưa tải bảng xếp hạng.", shown(panel).titleText());
        panel.showLoading();
        assertEquals(StateView.Kind.LOADING, shown(panel).kind());

        panel.showError(null);
        StateView error = shown(panel);
        assertEquals(StateView.Kind.ERROR, error.kind());
        assertEquals("Không thể tải bảng xếp hạng.", error.detailText());
        assertFalse(error.actionButton().isVisible(), "Chưa có thao tác tải lại thì không hiện nút Thử lại");

        List<String> periods = new ArrayList<>();
        panel.setPeriodListener(periods::add);
        panel.selectPeriod(LeaderboardDTO.MONTH, false);
        panel.showError("Mất kết nối");
        error = shown(panel);
        assertEquals("Mất kết nối", error.detailText());
        assertTrue(error.actionButton().isVisible());
        error.actionButton().doClick();
        assertEquals(List.of(LeaderboardDTO.MONTH), periods, "Thử lại tải lại đúng kỳ đang chọn");

        LeaderboardDTO board = new LeaderboardDTO();
        board.setPeriod(LeaderboardDTO.MONTH);
        board.setGeneratedAt(1_800_000_000_000L);
        panel.setBoard(board);
        assertNull(shown(panel), "Có bảng xếp hạng thì ẩn khung trạng thái");
    }

    @Test
    void documentsPageShowsStatsTabsOnlyWhenServerSupportsThem() {
        DocumentLibraryPanel library = new DocumentLibraryPanel(false);
        DocumentsPage page = new DocumentsPage(library, new ContributionPanel(), new LeaderboardPanel());
        List<Integer> shown = new ArrayList<>();
        page.setTabListener(shown::add);
        assertEquals(1, page.tabCount(), "Server cũ: chỉ có thư viện, không có tab dẫn tới màn hình không dùng được");
        assertSame(page, library.getParent().getParent());

        page.setStatsAvailable(true);
        assertEquals(3, page.tabCount());
        page.selectTab(DocumentsPage.TAB_LEADERBOARD);
        assertEquals(DocumentsPage.TAB_LEADERBOARD, page.getSelectedTab());
        assertTrue(shown.contains(DocumentsPage.TAB_LEADERBOARD));

        page.setStatsAvailable(false);
        assertEquals(DocumentsPage.TAB_LIBRARY, page.getSelectedTab());
        assertEquals(1, page.tabCount());
    }
}
