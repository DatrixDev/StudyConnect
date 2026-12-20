package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * Nguồn dữ liệu thống kê tài liệu (V12). Bản JDBC: {@link DocumentStatsDAO}; test dùng bản trong bộ nhớ.
 * Khi database chưa có V12, các phương thức cần bảng mới trả giá trị rỗng/mặc định và {@link #detailedStats()} là false.
 */
public interface DocumentStatsStore {
    enum Kind { DOWNLOAD, VIEW }

    record Usage(long usedBytes, long uploadsLast24Hours) {
    }

    record Quota(long userId, Integer maxTotalMb, Integer maxDailyUploads, String note, String updatedByName,
                 long updatedAt) {
    }

    record Totals(long total, long active, long hidden, long deleted, long underReview, long downloads, long views,
                  long usedBytes) {
    }

    /** Số lượng theo ngày; dayIndex = số ngày kể từ 1970-01-01 theo giờ của Server. */
    record DayCount(long dayIndex, long count, long bytes) {
    }

    /** true khi database đã có V12. */
    boolean detailedStats();

    /** Dung lượng tài liệu chưa xóa và số lần tải lên trong 24 giờ qua (kể cả tài liệu đã xóa sau đó). */
    Usage usage(long userId) throws SQLException;

    Optional<Quota> findQuota(long userId) throws SQLException;

    void saveQuota(long userId, Integer maxTotalMb, Integer maxDailyUploads, String note, long updatedBy)
            throws SQLException;

    boolean deleteQuota(long userId) throws SQLException;

    /**
     * Ghi một lượt tải/xem. Được tính khi người xem không phải người tải lên, chưa được tính cho tài liệu này
     * trong 24 giờ qua và chưa vượt dailyCap lượt được tính trong 24 giờ. Trả true nếu được tính.
     */
    boolean recordAccess(Kind kind, long documentId, long uploaderId, long userId, int dailyCap) throws SQLException;

    Totals totals(long uploaderId) throws SQLException;

    /** Lượt được tính trên tài liệu của uploaderId (0 = toàn hệ thống) trong số giây gần nhất. */
    long countedSince(Kind kind, long uploaderId, long seconds) throws SQLException;

    List<DayCount> uploadDays(long uploaderId, long seconds, int offsetSeconds) throws SQLException;

    List<DayCount> accessDays(Kind kind, long uploaderId, long seconds, int offsetSeconds) throws SQLException;

    /** Tài liệu chưa xóa của một người, nhiều lượt tải nhất trước. */
    List<DocumentDTO> topOwnDocuments(long uploaderId, int limit) throws SQLException;

    /** seconds = 0: toàn thời gian. */
    List<LeaderboardDTO.Entry> topUploaders(long seconds, int limit) throws SQLException;

    List<LeaderboardDTO.Entry> topDocuments(long seconds, int limit) throws SQLException;

    List<LeaderboardDTO.Entry> topDownloadedUploaders(long seconds, int limit) throws SQLException;
}
