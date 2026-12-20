package com.studyconnect.server.model.dao;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;


public interface AiJobStore {
    String KIND_CHAT = "CHAT";
    String KIND_INDEX = "INDEX";
    String KIND_REMOVE_INDEX = "REMOVE_INDEX";
    String KIND_SUMMARY = "SUMMARY";
    String KIND_QUIZ = "QUIZ";
    String KIND_FLASHCARD = "FLASHCARD";
    String KIND_RECOMMEND = "RECOMMEND";

    String KIND_MODERATION = "MODERATION";
    String KIND_SECURITY = "SECURITY";

    String OUTCOME_SUCCEEDED = "SUCCEEDED";
    String OUTCOME_FAILED = "FAILED";
    String OUTCOME_CANCELLED = "CANCELLED";

    String INDEX_PENDING = "PENDING";
    String INDEX_INDEXING = "INDEXING";
    String INDEX_INDEXED = "INDEXED";
    String INDEX_FAILED = "FAILED";
    String INDEX_REMOVED = "REMOVED";

    record NewJob(String correlationId, Long userId, String kind, Long conversationId, Long messageId,
                  String targetType, Long targetId) {
    }

    record Job(long id, String correlationId, Long userId, String userName, String kind, String status,
               Long conversationId, Long messageId, String targetType, Long targetId, int attempts, String errorCode,
               String errorMessage, long createdAt, Long startedAt, Long finishedAt, Long latencyMs) {
        public boolean finished() {
            return "COMPLETED".equals(status) || "FAILED".equals(status) || "CANCELLED".equals(status);
        }
    }

    record IndexState(String sourceType, long sourceId, String status, Integer chunks, Integer pages,
                      Integer ocrPages, Integer characters, int attempts, String errorMessage, Long indexedAt,
                      long updatedAt) {
    }

    record IndexResult(Integer chunks, Integer pages, Integer ocrPages, Integer characters) {
    }

    record IndexSummary(int pending, int indexing, int indexed, int failed, int removed, long chunks, long ocrPages) {
    }


    record JobSummary(String kind, int queued, int running, int completed, int failed, int cancelled,
                      long averageLatencyMs) {
    }

    record UserUsage(long userId, String userName, int requests, int succeeded, int failed, int cancelled,
                     long averageLatencyMs) {
    }

    long create(NewJob job) throws SQLException;

    void markRunning(long id) throws SQLException;

    void finish(long id, String status, int attempts, String errorCode, String errorMessage, Long latencyMs)
            throws SQLException;

    Optional<Job> find(long id) throws SQLException;


    List<Job> activeForConversation(long conversationId) throws SQLException;





    int failInterrupted(String message, long createdBeforeMillis) throws SQLException;


    int usageOn(long userId, LocalDate day) throws SQLException;

    void recordRequest(long userId, LocalDate day, String kind) throws SQLException;

    void recordOutcome(long userId, LocalDate day, String kind, String outcome, long latencyMs) throws SQLException;

    List<Job> recent(int limit) throws SQLException;

    List<JobSummary> summarySince(long sinceMillis) throws SQLException;

    List<UserUsage> usageByUser(LocalDate from, int limit) throws SQLException;

    void upsertIndex(String sourceType, long sourceId, String status, IndexResult result, String errorMessage)
            throws SQLException;

    Optional<IndexState> indexState(String sourceType, long sourceId) throws SQLException;

    IndexSummary indexSummary() throws SQLException;


    List<Long> documentsNeedingIndex(int limit) throws SQLException;
}
