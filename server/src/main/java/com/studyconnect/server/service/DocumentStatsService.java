package com.studyconnect.server.service;

import com.studyconnect.common.dto.ContributionStatsDTO;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.server.model.dao.DocumentStatsStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Thống kê tài liệu (Giai đoạn 3): quota tải lên, đếm lượt tải/xem chống tự tăng, thống kê đóng góp, bảng xếp hạng.
 */
public class DocumentStatsService {
    public static final int MAX_QUOTA_MB = 102_400;
    public static final int MAX_DAILY_UPLOADS = 1_000;
    public static final int MAX_NOTE_LENGTH = 500;
    /** Mỗi người tối đa ngần này lượt tải (và lượt xem) được tính trong 24 giờ, để hạn chế bot. */
    public static final int DAILY_COUNTED_ACCESS_CAP = 300;
    static final int TIMELINE_MONTHS = 12;
    static final int RECENT_DOCUMENTS = 20;
    static final int TOP_OWN_DOCUMENTS = 5;
    static final long LEADERBOARD_CACHE_MILLIS = 60_000L;
    private static final long THIRTY_DAYS_SECONDS = 30L * 24 * 3600;

    public record Settings(long defaultQuotaBytes, int defaultDailyUploads, long minFreeBytes, Path storage) {
        public Settings {
            if (defaultQuotaBytes <= 0) throw new IllegalArgumentException("Quota mặc định không hợp lệ");
            if (defaultDailyUploads <= 0) throw new IllegalArgumentException("Giới hạn tải lên mỗi ngày không hợp lệ");
            if (minFreeBytes < 0) throw new IllegalArgumentException("Dung lượng trống tối thiểu không hợp lệ");
        }
    }

    public record EffectiveQuota(long maxBytes, int dailyUploads, boolean custom,
                                 Optional<DocumentStatsStore.Quota> override) {
    }

    /** Đọc thông tin tài liệu cho thống kê đóng góp (lịch sử tải lên của chính mình). */
    public interface OwnDocuments {
        List<DocumentDTO> recent(long userId, int limit) throws SQLException;
    }

    private record CachedBoard(LeaderboardDTO board, long expiresAt) {
    }

    private final DocumentStatsStore store;
    private final Settings settings;
    private final ZoneId zone;
    private final LongSupplier clock;
    private final Map<String, CachedBoard> leaderboards = new ConcurrentHashMap<>();
    private volatile long maxFileBytes;
    private volatile OwnDocuments ownDocuments;

    public DocumentStatsService(DocumentStatsStore store, Settings settings) {
        this(store, settings, ZoneId.systemDefault(), System::currentTimeMillis);
    }

    public DocumentStatsService(DocumentStatsStore store, Settings settings, ZoneId zone, LongSupplier clock) {
        if (store == null || settings == null) throw new IllegalArgumentException("Thiếu cấu hình thống kê tài liệu");
        this.store = store;
        this.settings = settings;
        this.zone = zone;
        this.clock = clock;
    }

    public DocumentStatsStore getStore() {
        return store;
    }

    public Settings getSettings() {
        return settings;
    }

    public ZoneId getZone() {
        return zone;
    }

    public void setMaxFileBytes(long maxFileBytes) {
        this.maxFileBytes = maxFileBytes;
    }

    public void setOwnDocuments(OwnDocuments ownDocuments) {
        this.ownDocuments = ownDocuments;
    }

    // ---- Quota ---------------------------------------------------------------------------------------------

    public EffectiveQuota quota(long userId) throws SQLException {
        Optional<DocumentStatsStore.Quota> override = store.findQuota(userId);
        long bytes = override.map(DocumentStatsStore.Quota::maxTotalMb).map(mb -> mb * 1024L * 1024L)
                .orElse(settings.defaultQuotaBytes());
        int daily = override.map(DocumentStatsStore.Quota::maxDailyUploads).orElse(settings.defaultDailyUploads());
        return new EffectiveQuota(bytes, daily, override.isPresent(), override);
    }

    /** Gọi trước khi nhận tệp: quota dung lượng, số lần tải lên trong 24 giờ, dung lượng trống của Server. */
    public void checkUpload(long userId, long length) throws SQLException {
        EffectiveQuota quota = quota(userId);
        DocumentStatsStore.Usage usage = store.usage(userId);
        if (usage.uploadsLast24Hours() >= quota.dailyUploads()) {
            throw new IllegalStateException("Bạn đã tải lên " + usage.uploadsLast24Hours()
                    + " tài liệu trong 24 giờ qua (tối đa " + quota.dailyUploads() + "). Hãy thử lại sau.");
        }
        if (usage.usedBytes() + length > quota.maxBytes()) {
            throw new IllegalStateException("Vượt quota thư viện: đã dùng " + DocumentFormats.formatSize(usage.usedBytes())
                    + " / " + DocumentFormats.formatSize(quota.maxBytes()) + ", tệp này "
                    + DocumentFormats.formatSize(length) + ". Hãy xóa bớt tài liệu cũ hoặc liên hệ quản trị viên.");
        }
        long free = usableSpace();
        if (free >= 0 && free - length < settings.minFreeBytes()) {
            throw new IllegalStateException("Ổ lưu trữ của Server sắp đầy nên tạm thời không nhận tài liệu mới."
                    + " Hãy báo quản trị viên.");
        }
    }

    /** Dung lượng trống của ổ chứa thư viện; -1 nếu không đọc được. */
    public long usableSpace() {
        Path storage = settings.storage();
        if (storage == null) return -1L;
        try {
            Path existing = storage.toAbsolutePath();
            while (existing != null && !Files.exists(existing)) existing = existing.getParent();
            return existing == null ? -1L : Files.getFileStore(existing).getUsableSpace();
        } catch (IOException | SecurityException exception) {
            return -1L;
        }
    }

    public long totalSpace() {
        Path storage = settings.storage();
        if (storage == null) return -1L;
        try {
            Path existing = storage.toAbsolutePath();
            while (existing != null && !Files.exists(existing)) existing = existing.getParent();
            return existing == null ? -1L : Files.getFileStore(existing).getTotalSpace();
        } catch (IOException | SecurityException exception) {
            return -1L;
        }
    }

    /** Đặt quota riêng (null = dùng mặc định cho mục đó). Chỉ gọi từ GUI Server sau khi đã kiểm quyền. */
    public void setQuota(long userId, Integer maxTotalMb, Integer maxDailyUploads, String note, long actorId)
            throws SQLException {
        if (userId <= 0) throw new IllegalArgumentException("Mã người dùng không hợp lệ");
        if (maxTotalMb != null && (maxTotalMb < 1 || maxTotalMb > MAX_QUOTA_MB)) {
            throw new IllegalArgumentException("Quota dung lượng phải từ 1 đến " + MAX_QUOTA_MB + " MB");
        }
        if (maxDailyUploads != null && (maxDailyUploads < 1 || maxDailyUploads > MAX_DAILY_UPLOADS)) {
            throw new IllegalArgumentException("Số lần tải lên mỗi ngày phải từ 1 đến " + MAX_DAILY_UPLOADS);
        }
        String cleanNote = note == null || note.isBlank() ? null : note.strip();
        if (cleanNote != null && cleanNote.codePointCount(0, cleanNote.length()) > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("Ghi chú không được dài quá " + MAX_NOTE_LENGTH + " ký tự");
        }
        if (maxTotalMb == null && maxDailyUploads == null) {
            store.deleteQuota(userId);
            return;
        }
        store.saveQuota(userId, maxTotalMb, maxDailyUploads, cleanNote, actorId);
    }

    // ---- Lượt tải/xem --------------------------------------------------------------------------------------

    public boolean recordDownload(long userId, DocumentDTO document) {
        return record(DocumentStatsStore.Kind.DOWNLOAD, userId, document);
    }

    public boolean recordView(long userId, DocumentDTO document) {
        return record(DocumentStatsStore.Kind.VIEW, userId, document);
    }

    private boolean record(DocumentStatsStore.Kind kind, long userId, DocumentDTO document) {
        if (document == null || !DocumentDTO.ACTIVE.equals(document.getStatus())) return false;
        try {
            return store.recordAccess(kind, document.getId(), document.getUploaderId(), userId,
                    DAILY_COUNTED_ACCESS_CAP);
        } catch (SQLException | RuntimeException exception) {
            // Thống kê không được làm hỏng lượt tải/xem của người dùng.
            System.err.println("[DOCUMENT] Không ghi được lượt " + (kind == DocumentStatsStore.Kind.VIEW ? "xem" : "tải")
                    + " tài liệu #" + document.getId() + ": " + exception.getMessage());
            return false;
        }
    }

    // ---- Thống kê đóng góp ----------------------------------------------------------------------------------

    public ContributionStatsDTO myStats(long userId) throws SQLException {
        long now = clock.getAsLong();
        ContributionStatsDTO stats = new ContributionStatsDTO();
        stats.setGeneratedAt(now);
        stats.setDetailedStats(store.detailedStats());
        DocumentStatsStore.Totals totals = store.totals(userId);
        stats.setTotalDocuments(totals.total());
        stats.setActiveDocuments(totals.active());
        stats.setHiddenDocuments(totals.hidden());
        stats.setUnderReviewDocuments(totals.underReview());
        stats.setDeletedDocuments(totals.deleted());
        stats.setTotalDownloads(totals.downloads());
        stats.setTotalViews(totals.views());
        stats.setDownloadsLast30Days(store.countedSince(DocumentStatsStore.Kind.DOWNLOAD, userId, THIRTY_DAYS_SECONDS));
        stats.setViewsLast30Days(store.countedSince(DocumentStatsStore.Kind.VIEW, userId, THIRTY_DAYS_SECONDS));
        EffectiveQuota quota = quota(userId);
        DocumentStatsStore.Usage usage = store.usage(userId);
        stats.setUsedBytes(usage.usedBytes());
        stats.setQuotaBytes(quota.maxBytes());
        stats.setUploadsLast24Hours(usage.uploadsLast24Hours());
        stats.setDailyUploadLimit(quota.dailyUploads());
        stats.setMaxFileBytes(maxFileBytes);
        stats.setTimeline(timeline(StatsTimeline.Granularity.MONTH, TIMELINE_MONTHS, userId));
        OwnDocuments own = ownDocuments;
        if (own != null) stats.setRecentDocuments(own.recent(userId, RECENT_DOCUMENTS));
        stats.setTopDocuments(store.topOwnDocuments(userId, TOP_OWN_DOCUMENTS));
        return stats;
    }

    /** Biểu đồ tải lên/lượt tải/lượt xem; uploaderId = 0 là toàn hệ thống. */
    public List<StatsPointDTO> timeline(StatsTimeline.Granularity granularity, int count, long uploaderId)
            throws SQLException {
        long now = clock.getAsLong();
        List<StatsPointDTO> points = StatsTimeline.buckets(granularity, count, zone, now);
        long seconds = StatsTimeline.windowSeconds(points, now);
        int offset = StatsTimeline.offsetSeconds(zone, now);
        StatsTimeline.add(points, granularity, zone, store.uploadDays(uploaderId, seconds, offset), (point, day) -> {
            point.setUploads(point.getUploads() + day.count());
            point.setUploadBytes(point.getUploadBytes() + day.bytes());
        });
        StatsTimeline.add(points, granularity, zone,
                store.accessDays(DocumentStatsStore.Kind.DOWNLOAD, uploaderId, seconds, offset),
                (point, day) -> point.setDownloads(point.getDownloads() + day.count()));
        StatsTimeline.add(points, granularity, zone,
                store.accessDays(DocumentStatsStore.Kind.VIEW, uploaderId, seconds, offset),
                (point, day) -> point.setViews(point.getViews() + day.count()));
        return points;
    }

    // ---- Bảng xếp hạng ---------------------------------------------------------------------------------------

    public LeaderboardDTO leaderboard(String period) throws SQLException {
        String value = period == null || period.isBlank() ? LeaderboardDTO.WEEK : period;
        if (!LeaderboardDTO.isPeriod(value)) throw new IllegalArgumentException("Khoảng thời gian xếp hạng không hợp lệ");
        long now = clock.getAsLong();
        CachedBoard cached = leaderboards.get(value);
        if (cached != null && now < cached.expiresAt()) return cached.board();
        long seconds = LeaderboardDTO.periodSeconds(value);
        int limit = LeaderboardDTO.MAX_ENTRIES;
        LeaderboardDTO board = new LeaderboardDTO();
        board.setPeriod(value);
        board.setGeneratedAt(now);
        board.setDownloadsAvailable(seconds == 0 || store.detailedStats());
        board.setTopUploaders(store.topUploaders(seconds, limit));
        board.setTopDocuments(store.topDocuments(seconds, limit));
        board.setTopDownloadedUploaders(store.topDownloadedUploaders(seconds, limit));
        leaderboards.put(value, new CachedBoard(board, now + LEADERBOARD_CACHE_MILLIS));
        return board;
    }

    /** Sau khi ẩn/xóa tài liệu, bảng xếp hạng phải phản ánh ngay. */
    public void invalidateLeaderboards() {
        leaderboards.clear();
    }

    /** Quota mặc định và thư mục thư viện lấy từ server.properties. */
    public static Settings settingsFrom(com.studyconnect.server.util.ServerConfig config) {
        return new Settings(config.getLibraryQuotaMb() * 1024L * 1024L, config.getLibraryDailyUploads(),
                config.getLibraryMinFreeMb() * 1024L * 1024L, Path.of(config.getLibraryDirectory()));
    }

    /** Lịch sử đóng góp lấy từ thư viện (phạm vi "Tôi tải lên"). */
    public static OwnDocuments fromLibrary(DocumentService documents) {
        return (userId, limit) -> {
            DocumentCommandDTO query = new DocumentCommandDTO();
            query.setScope(DocumentCommandDTO.SCOPE_MINE);
            query.setLimit(limit);
            return documents.search(userId, query);
        };
    }
}
