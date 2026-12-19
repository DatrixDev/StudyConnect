package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.dto.UserDTO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.LongSupplier;

/** Bản trong bộ nhớ của DocumentStatsStore, cùng luật với DocumentStatsDAO, dùng đồng hồ giả lập. */
public class InMemoryDocumentStatsStore implements DocumentStatsStore {
    private static final long DAY = 24L * 3600 * 1000;

    private record Access(Kind kind, long documentId, long userId, boolean counted, long at) {
    }

    private final InMemoryDocumentDAO documents;
    private final InMemoryUserDAO users;
    private final LongSupplier clock;
    private final List<Access> accesses = new ArrayList<>();
    private final Map<Long, Quota> quotas = new HashMap<>();
    private boolean detailed = true;

    public InMemoryDocumentStatsStore(InMemoryDocumentDAO documents, InMemoryUserDAO users, LongSupplier clock) {
        this.documents = documents;
        this.users = users;
        this.clock = clock;
    }

    /** Giả lập database chưa có V12. */
    public synchronized void simulateMissingV12() {
        detailed = false;
    }

    public synchronized long storedAccesses(Kind kind) {
        return accesses.stream().filter(access -> access.kind() == kind).count();
    }

    @Override
    public synchronized boolean detailedStats() {
        return detailed;
    }

    @Override
    public synchronized Usage usage(long userId) {
        long now = clock.getAsLong();
        long bytes = 0;
        long recent = 0;
        for (InMemoryDocumentDAO.Snapshot doc : documents.snapshot()) {
            if (doc.uploaderId() != userId) continue;
            if (!DocumentDTO.DELETED.equals(doc.status())) bytes += doc.sizeBytes();
            if (doc.createdAt() >= now - DAY) recent++;
        }
        return new Usage(bytes, recent);
    }

    @Override
    public synchronized Optional<Quota> findQuota(long userId) {
        return detailed ? Optional.ofNullable(quotas.get(userId)) : Optional.empty();
    }

    @Override
    public synchronized void saveQuota(long userId, Integer maxTotalMb, Integer maxDailyUploads, String note,
                                       long updatedBy) {
        requireDetailed();
        String by = users.findById(updatedBy).map(UserDTO::getFullName).orElse(null);
        quotas.put(userId, new Quota(userId, maxTotalMb, maxDailyUploads, note, by, clock.getAsLong()));
    }

    @Override
    public synchronized boolean deleteQuota(long userId) {
        requireDetailed();
        return quotas.remove(userId) != null;
    }

    private void requireDetailed() {
        if (!detailed) throw new IllegalStateException("Database chưa áp dụng migration V12 (thống kê tài liệu và quota)");
    }

    @Override
    public synchronized boolean recordAccess(Kind kind, long documentId, long uploaderId, long userId, int dailyCap) {
        boolean eligible = userId > 0 && userId != uploaderId;
        if (!detailed) {
            if (kind == Kind.DOWNLOAD && eligible) documents.incrementDownloads(documentId);
            return kind == Kind.DOWNLOAD && eligible;
        }
        long now = clock.getAsLong();
        boolean counted = eligible
                && accesses.stream().noneMatch(a -> a.kind() == kind && a.documentId() == documentId
                && a.userId() == userId && a.counted() && a.at() >= now - DAY)
                && accesses.stream().filter(a -> a.kind() == kind && a.userId() == userId && a.counted()
                && a.at() >= now - DAY).count() < dailyCap;
        if (counted || kind == Kind.DOWNLOAD) accesses.add(new Access(kind, documentId, userId, counted, now));
        if (counted) {
            if (kind == Kind.VIEW) documents.incrementViews(documentId);
            else documents.incrementDownloads(documentId);
        }
        return counted;
    }

    @Override
    public synchronized Totals totals(long uploaderId) {
        long active = 0, hidden = 0, deleted = 0, downloads = 0, views = 0, bytes = 0;
        for (InMemoryDocumentDAO.Snapshot doc : documents.snapshot()) {
            if (doc.uploaderId() != uploaderId) continue;
            switch (doc.status()) {
                case DocumentDTO.ACTIVE -> active++;
                case DocumentDTO.HIDDEN -> hidden++;
                default -> deleted++;
            }
            if (!DocumentDTO.DELETED.equals(doc.status())) {
                downloads += doc.downloads();
                views += detailed ? doc.views() : 0;
                bytes += doc.sizeBytes();
            }
        }
        return new Totals(active + hidden, active, hidden, deleted, 0, downloads, views, bytes);
    }

    @Override
    public synchronized long countedSince(Kind kind, long uploaderId, long seconds) {
        if (!detailed) return 0;
        long since = clock.getAsLong() - seconds * 1000;
        Map<Long, Long> owners = owners();
        return accesses.stream().filter(a -> a.kind() == kind && a.counted() && a.at() >= since
                && (uploaderId <= 0 || owners.getOrDefault(a.documentId(), -1L) == uploaderId)).count();
    }

    @Override
    public synchronized List<DayCount> uploadDays(long uploaderId, long seconds, int offsetSeconds) {
        long since = clock.getAsLong() - seconds * 1000;
        TreeMap<Long, long[]> days = new TreeMap<>();
        for (InMemoryDocumentDAO.Snapshot doc : documents.snapshot()) {
            if (doc.createdAt() < since || (uploaderId > 0 && doc.uploaderId() != uploaderId)) continue;
            long[] value = days.computeIfAbsent(dayIndex(doc.createdAt(), offsetSeconds), ignored -> new long[2]);
            value[0]++;
            value[1] += doc.sizeBytes();
        }
        List<DayCount> result = new ArrayList<>();
        days.forEach((day, value) -> result.add(new DayCount(day, value[0], value[1])));
        return result;
    }

    @Override
    public synchronized List<DayCount> accessDays(Kind kind, long uploaderId, long seconds, int offsetSeconds) {
        if (!detailed) return List.of();
        long since = clock.getAsLong() - seconds * 1000;
        Map<Long, Long> owners = owners();
        TreeMap<Long, Long> days = new TreeMap<>();
        for (Access access : accesses) {
            if (access.kind() != kind || !access.counted() || access.at() < since) continue;
            if (uploaderId > 0 && owners.getOrDefault(access.documentId(), -1L) != uploaderId) continue;
            days.merge(dayIndex(access.at(), offsetSeconds), 1L, Long::sum);
        }
        List<DayCount> result = new ArrayList<>();
        days.forEach((day, count) -> result.add(new DayCount(day, count, 0)));
        return result;
    }

    @Override
    public List<DocumentDTO> topOwnDocuments(long uploaderId, int limit) throws SQLException {
        return documents.findTopByUploader(uploaderId, limit);
    }

    @Override
    public synchronized List<LeaderboardDTO.Entry> topUploaders(long seconds, int limit) {
        long since = seconds > 0 ? clock.getAsLong() - seconds * 1000 : Long.MIN_VALUE;
        Map<Long, Set<String>> hashes = new LinkedHashMap<>();
        for (InMemoryDocumentDAO.Snapshot doc : publicDocuments()) {
            if (doc.createdAt() < since) continue;
            hashes.computeIfAbsent(doc.uploaderId(), ignored -> new HashSet<>()).add(doc.sha256());
        }
        Map<Long, Long> values = new HashMap<>();
        hashes.forEach((user, set) -> values.put(user, (long) set.size()));
        return userEntries(values, limit);
    }

    @Override
    public synchronized List<LeaderboardDTO.Entry> topDocuments(long seconds, int limit) {
        Map<Long, InMemoryDocumentDAO.Snapshot> eligible = new HashMap<>();
        for (InMemoryDocumentDAO.Snapshot doc : publicDocuments()) eligible.put(doc.id(), doc);
        Map<Long, Long> values = new HashMap<>();
        if (seconds <= 0) {
            eligible.values().forEach(doc -> {
                if (doc.downloads() > 0) values.put(doc.id(), (long) doc.downloads());
            });
        } else {
            if (!detailed) return List.of();
            long since = clock.getAsLong() - seconds * 1000;
            Map<Long, Set<Long>> downloaders = new HashMap<>();
            for (Access access : accesses) {
                if (access.kind() == Kind.DOWNLOAD && access.counted() && access.at() >= since
                        && eligible.containsKey(access.documentId())) {
                    downloaders.computeIfAbsent(access.documentId(), ignored -> new HashSet<>()).add(access.userId());
                }
            }
            downloaders.forEach((doc, set) -> values.put(doc, (long) set.size()));
        }
        List<LeaderboardDTO.Entry> entries = new ArrayList<>();
        values.entrySet().stream()
                .sorted(Map.Entry.<Long, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(limit)
                .forEach(entry -> {
                    InMemoryDocumentDAO.Snapshot doc = eligible.get(entry.getKey());
                    entries.add(LeaderboardDTO.Entry.document(doc.id(), doc.title(), doc.subject(), doc.uploaderId(),
                            name(doc.uploaderId()), entry.getValue()));
                });
        return DocumentStatsDAO.ranked(entries);
    }

    @Override
    public synchronized List<LeaderboardDTO.Entry> topDownloadedUploaders(long seconds, int limit) {
        Map<Long, InMemoryDocumentDAO.Snapshot> eligible = new HashMap<>();
        for (InMemoryDocumentDAO.Snapshot doc : publicDocuments()) eligible.put(doc.id(), doc);
        Map<Long, Long> values = new HashMap<>();
        if (seconds <= 0) {
            eligible.values().forEach(doc -> values.merge(doc.uploaderId(), (long) doc.downloads(), Long::sum));
            values.values().removeIf(value -> value == 0);
        } else {
            if (!detailed) return List.of();
            long since = clock.getAsLong() - seconds * 1000;
            Map<Long, Set<String>> pairs = new HashMap<>();
            for (Access access : accesses) {
                InMemoryDocumentDAO.Snapshot doc = eligible.get(access.documentId());
                if (access.kind() == Kind.DOWNLOAD && access.counted() && access.at() >= since && doc != null) {
                    pairs.computeIfAbsent(doc.uploaderId(), ignored -> new HashSet<>())
                            .add(access.documentId() + ":" + access.userId());
                }
            }
            pairs.forEach((user, set) -> values.put(user, (long) set.size()));
        }
        return userEntries(values, limit);
    }

    private List<InMemoryDocumentDAO.Snapshot> publicDocuments() {
        List<InMemoryDocumentDAO.Snapshot> result = new ArrayList<>();
        for (InMemoryDocumentDAO.Snapshot doc : documents.snapshot()) {
            if (DocumentDTO.ACTIVE.equals(doc.status()) && DocumentDTO.PUBLIC.equals(doc.visibility())
                    && users.isActive(doc.uploaderId())) {
                result.add(doc);
            }
        }
        return result;
    }

    private List<LeaderboardDTO.Entry> userEntries(Map<Long, Long> values, int limit) {
        List<LeaderboardDTO.Entry> entries = new ArrayList<>();
        values.entrySet().stream()
                .sorted(Map.Entry.<Long, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(limit)
                .forEach(entry -> entries.add(new LeaderboardDTO.Entry(entry.getKey(), name(entry.getKey()), null,
                        entry.getValue())));
        return DocumentStatsDAO.ranked(entries);
    }

    private Map<Long, Long> owners() {
        Map<Long, Long> owners = new HashMap<>();
        for (InMemoryDocumentDAO.Snapshot doc : documents.snapshot()) owners.put(doc.id(), doc.uploaderId());
        return owners;
    }

    private String name(long userId) {
        return users.findById(userId).map(UserDTO::getFullName).orElse("?");
    }

    private static long dayIndex(long millis, int offsetSeconds) {
        return Math.floorDiv(millis / 1000 + offsetSeconds, 86_400L);
    }
}
