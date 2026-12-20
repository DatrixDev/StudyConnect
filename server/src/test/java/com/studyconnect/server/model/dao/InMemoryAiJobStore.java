package com.studyconnect.server.model.dao;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/** Bản trong bộ nhớ của {@link AiJobStore}. */
public class InMemoryAiJobStore implements AiJobStore {
    private final Map<Long, Job> jobs = new LinkedHashMap<>();
    private final Map<String, int[]> usage = new HashMap<>();
    private final Map<String, IndexState> index = new LinkedHashMap<>();
    private final List<Long> activeDocuments = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong();
    private final AtomicLong tick = new AtomicLong(1_700_000_000_000L);

    @Override
    public synchronized long create(NewJob job) {
        long id = ids.incrementAndGet();
        jobs.put(id, new Job(id, job.correlationId(), job.userId(), null, job.kind(), "QUEUED", job.conversationId(),
                job.messageId(), job.targetType(), job.targetId(), 0, null, null, tick.incrementAndGet(), null, null,
                null));
        return id;
    }

    @Override
    public synchronized void markRunning(long id) {
        Job j = jobs.get(id);
        if (j != null && "QUEUED".equals(j.status())) {
            jobs.put(id, with(j, "RUNNING", j.attempts(), null, null, tick.incrementAndGet(), null, null));
        }
    }

    @Override
    public synchronized void finish(long id, String status, int attempts, String errorCode, String errorMessage,
                                    Long latencyMs) {
        Job j = jobs.get(id);
        if (j == null || j.finished()) return;
        jobs.put(id, with(j, status, attempts, errorCode, errorMessage, j.startedAt(), tick.incrementAndGet(), latencyMs));
    }

    @Override
    public synchronized Optional<Job> find(long id) {
        return Optional.ofNullable(jobs.get(id));
    }

    @Override
    public synchronized List<Job> activeForConversation(long conversationId) {
        return jobs.values().stream().filter(j -> j.conversationId() != null && j.conversationId() == conversationId)
                .filter(j -> !j.finished()).toList();
    }

    @Override
    public synchronized int failInterrupted(String message, long createdBeforeMillis) {
        int count = 0;
        for (Job j : new ArrayList<>(jobs.values())) {
            if (!j.finished() && j.createdAt() < createdBeforeMillis) {
                jobs.put(j.id(), with(j, "FAILED", j.attempts(), "INTERRUPTED", message, j.startedAt(),
                        tick.incrementAndGet(), null));
                count++;
            }
        }
        return count;
    }

    @Override
    public synchronized int usageOn(long userId, LocalDate day) {
        int total = 0;
        for (Map.Entry<String, int[]> entry : usage.entrySet()) {
            if (entry.getKey().startsWith(userId + "|" + day + "|")) total += entry.getValue()[0];
        }
        return total;
    }

    @Override
    public synchronized void recordRequest(long userId, LocalDate day, String kind) {
        usage.computeIfAbsent(userId + "|" + day + "|" + kind, key -> new int[5])[0]++;
    }

    @Override
    public synchronized void recordOutcome(long userId, LocalDate day, String kind, String outcome, long latencyMs) {
        int[] row = usage.computeIfAbsent(userId + "|" + day + "|" + kind, key -> new int[5]);
        switch (outcome) {
            case OUTCOME_SUCCEEDED -> row[1]++;
            case OUTCOME_CANCELLED -> row[3]++;
            default -> row[2]++;
        }
        row[4] += (int) latencyMs;
    }

    /** {requests, succeeded, failed, cancelled, totalLatency} */
    public synchronized int[] usageRow(long userId, LocalDate day, String kind) {
        return usage.getOrDefault(userId + "|" + day + "|" + kind, new int[5]).clone();
    }

    @Override
    public synchronized List<Job> recent(int limit) {
        return jobs.values().stream().sorted(Comparator.comparingLong(Job::id).reversed()).limit(limit).toList();
    }

    @Override
    public synchronized List<JobSummary> summarySince(long sinceMillis) {
        Map<String, int[]> byKind = new LinkedHashMap<>();
        for (Job j : jobs.values()) {
            int[] row = byKind.computeIfAbsent(j.kind(), key -> new int[5]);
            switch (j.status()) {
                case "QUEUED" -> row[0]++;
                case "RUNNING" -> row[1]++;
                case "COMPLETED" -> row[2]++;
                case "FAILED" -> row[3]++;
                default -> row[4]++;
            }
        }
        List<JobSummary> result = new ArrayList<>();
        byKind.forEach((kind, row) -> result.add(new JobSummary(kind, row[0], row[1], row[2], row[3], row[4], 0)));
        return result;
    }

    @Override
    public synchronized List<UserUsage> usageByUser(LocalDate from, int limit) {
        return List.of();
    }

    @Override
    public synchronized void upsertIndex(String sourceType, long sourceId, String status, IndexResult result,
                                         String errorMessage) {
        String key = sourceType + ":" + sourceId;
        IndexState old = index.get(key);
        int attempts = (old == null ? 0 : old.attempts()) + (INDEX_PENDING.equals(status) ? 1 : 0);
        index.put(key, new IndexState(sourceType, sourceId, status,
                pick(result == null ? null : result.chunks(), old == null ? null : old.chunks()),
                pick(result == null ? null : result.pages(), old == null ? null : old.pages()),
                pick(result == null ? null : result.ocrPages(), old == null ? null : old.ocrPages()),
                pick(result == null ? null : result.characters(), old == null ? null : old.characters()),
                attempts, errorMessage, INDEX_INDEXED.equals(status) ? Long.valueOf(tick.incrementAndGet())
                : old == null ? null : old.indexedAt(), tick.incrementAndGet()));
    }

    @Override
    public synchronized Optional<IndexState> indexState(String sourceType, long sourceId) {
        return Optional.ofNullable(index.get(sourceType + ":" + sourceId));
    }

    @Override
    public synchronized IndexSummary indexSummary() {
        int[] counts = new int[5];
        long chunks = 0;
        long ocr = 0;
        for (IndexState state : index.values()) {
            switch (state.status()) {
                case INDEX_PENDING -> counts[0]++;
                case INDEX_INDEXING -> counts[1]++;
                case INDEX_INDEXED -> {
                    counts[2]++;
                    chunks += state.chunks() == null ? 0 : state.chunks();
                    ocr += state.ocrPages() == null ? 0 : state.ocrPages();
                }
                case INDEX_FAILED -> counts[3]++;
                default -> counts[4]++;
            }
        }
        return new IndexSummary(counts[0], counts[1], counts[2], counts[3], counts[4], chunks, ocr);
    }

    /** Tài liệu ACTIVE mà documentsNeedingIndex xem xét. */
    public synchronized void setActiveDocuments(List<Long> ids) {
        activeDocuments.clear();
        activeDocuments.addAll(ids);
    }

    @Override
    public synchronized List<Long> documentsNeedingIndex(int limit) {
        return activeDocuments.stream().filter(id -> {
            IndexState state = index.get("document:" + id);
            return state == null || INDEX_FAILED.equals(state.status()) || INDEX_REMOVED.equals(state.status());
        }).limit(limit).toList();
    }

    public synchronized List<Job> all() {
        return new ArrayList<>(jobs.values());
    }

    private static Integer pick(Integer value, Integer old) {
        return value != null ? value : old;
    }

    private static Job with(Job j, String status, int attempts, String code, String message, Long startedAt,
                            Long finishedAt, Long latency) {
        return new Job(j.id(), j.correlationId(), j.userId(), j.userName(), j.kind(), status, j.conversationId(),
                j.messageId(), j.targetType(), j.targetId(), attempts, code, message, j.createdAt(), startedAt,
                finishedAt, latency);
    }
}
