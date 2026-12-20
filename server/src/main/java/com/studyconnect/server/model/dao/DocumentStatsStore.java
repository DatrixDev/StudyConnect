package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;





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


    record DayCount(long dayIndex, long count, long bytes) {
    }


    boolean detailedStats();


    Usage usage(long userId) throws SQLException;

    Optional<Quota> findQuota(long userId) throws SQLException;

    void saveQuota(long userId, Integer maxTotalMb, Integer maxDailyUploads, String note, long updatedBy)
            throws SQLException;

    boolean deleteQuota(long userId) throws SQLException;





    boolean recordAccess(Kind kind, long documentId, long uploaderId, long userId, int dailyCap) throws SQLException;

    Totals totals(long uploaderId) throws SQLException;


    long countedSince(Kind kind, long uploaderId, long seconds) throws SQLException;

    List<DayCount> uploadDays(long uploaderId, long seconds, int offsetSeconds) throws SQLException;

    List<DayCount> accessDays(Kind kind, long uploaderId, long seconds, int offsetSeconds) throws SQLException;


    List<DocumentDTO> topOwnDocuments(long uploaderId, int limit) throws SQLException;


    List<LeaderboardDTO.Entry> topUploaders(long seconds, int limit) throws SQLException;

    List<LeaderboardDTO.Entry> topDocuments(long seconds, int limit) throws SQLException;

    List<LeaderboardDTO.Entry> topDownloadedUploaders(long seconds, int limit) throws SQLException;
}
