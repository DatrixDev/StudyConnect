package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

/** ModerationStore trong bộ nhớ cho test; mô phỏng ràng buộc một báo cáo mở cho mỗi người/nội dung. */
public class InMemoryModerationStore implements ModerationStore {
    private final Map<Long, ReportDTO> reports = new LinkedHashMap<>();
    private final Map<Long, RestrictionDTO> restrictions = new LinkedHashMap<>();
    private final List<ActionEntry> actions = new ArrayList<>();
    private final LongSupplier clock;
    private long nextReportId = 1;
    private long nextRestrictionId = 1;
    private boolean missingTables;

    public InMemoryModerationStore() {
        this(System::currentTimeMillis);
    }

    public InMemoryModerationStore(LongSupplier clock) {
        this.clock = clock;
    }

    /** Giả lập database chưa áp dụng V11 (SQLState 42S02). */
    public synchronized void simulateMissingTables(boolean missing) {
        this.missingTables = missing;
    }

    public synchronized List<ActionEntry> actions() {
        return List.copyOf(actions);
    }

    private void check() throws SQLException {
        if (missingTables) throw new SQLException("Table 'studyconnect.content_reports' doesn't exist", "42S02", 1146);
    }

    @Override
    public synchronized long createReport(NewReport report) throws SQLException {
        check();
        boolean duplicate = reports.values().stream().anyMatch(existing -> existing.isOpen()
                && existing.getTargetType().equals(report.targetType()) && existing.getTargetId() == report.targetId()
                && existing.getReporterId() == report.reporterId());
        if (duplicate) return -1L;
        ReportDTO row = new ReportDTO();
        row.setId(nextReportId++);
        row.setTargetType(report.targetType());
        row.setTargetId(report.targetId());
        row.setTargetOwnerId(report.ownerId());
        row.setReporterId(report.reporterId());
        row.setReason(report.reason());
        row.setDetail(report.detail());
        row.setStatus(ReportDTO.PENDING);
        row.setCreatedAt(clock.getAsLong());
        reports.put(row.getId(), row);
        return row.getId();
    }

    @Override
    public synchronized int countReportsSince(long reporterId, long sinceMillis) throws SQLException {
        check();
        return (int) reports.values().stream()
                .filter(row -> row.getReporterId() == reporterId && row.getCreatedAt() >= sinceMillis).count();
    }

    @Override
    public synchronized Optional<ReportRef> findReport(long reportId) throws SQLException {
        check();
        ReportDTO row = reports.get(reportId);
        if (row == null) return Optional.empty();
        return Optional.of(new ReportRef(row.getId(), row.getTargetType(), row.getTargetId(), row.getTargetOwnerId(),
                row.getReporterId(), row.getStatus(), row.getAssignedToId()));
    }

    @Override
    public synchronized Page<ReportDTO> findReports(ReportFilter filter) throws SQLException {
        check();
        List<ReportDTO> matching = new ArrayList<>();
        for (ReportDTO row : reports.values()) {
            if (filter.status() == null ? !row.isOpen()
                    : !"ALL".equals(filter.status()) && !filter.status().equals(row.getStatus())) continue;
            if (filter.targetType() != null && !filter.targetType().equals(row.getTargetType())) continue;
            if (filter.query() != null && (row.getDetail() == null || !row.getDetail().contains(filter.query()))) {
                continue;
            }
            row.setOpenReportsOnTarget((int) reports.values().stream().filter(other -> other.isOpen()
                    && other.getTargetType().equals(row.getTargetType())
                    && other.getTargetId() == row.getTargetId()).count());
            matching.add(row);
        }
        matching.sort(Comparator.comparingLong(ReportDTO::getId).reversed());
        int from = Math.min(matching.size(), filter.page() * filter.pageSize());
        return new Page<>(new ArrayList<>(matching.subList(from, Math.min(matching.size(), from + filter.pageSize()))),
                matching.size());
    }

    @Override
    public synchronized boolean claimReport(long reportId, long moderatorId) throws SQLException {
        check();
        ReportDTO row = reports.get(reportId);
        if (row == null || !ReportDTO.PENDING.equals(row.getStatus())) return false;
        row.setStatus(ReportDTO.IN_REVIEW);
        row.setAssignedToId(moderatorId);
        return true;
    }

    @Override
    public synchronized boolean releaseReport(long reportId) throws SQLException {
        check();
        ReportDTO row = reports.get(reportId);
        if (row == null || !ReportDTO.IN_REVIEW.equals(row.getStatus())) return false;
        row.setStatus(ReportDTO.PENDING);
        row.setAssignedToId(0);
        return true;
    }

    @Override
    public synchronized boolean closeReport(long reportId, String status, long resolvedBy, String note)
            throws SQLException {
        check();
        ReportDTO row = reports.get(reportId);
        if (row == null || !row.isOpen()) return false;
        row.setStatus(status);
        row.setResolutionNote(note);
        row.setResolvedAt(clock.getAsLong());
        return true;
    }

    @Override
    public synchronized boolean reopenReport(long reportId) throws SQLException {
        check();
        ReportDTO row = reports.get(reportId);
        if (row == null || row.isOpen()) return false;
        boolean otherOpen = reports.values().stream().anyMatch(other -> other != row && other.isOpen()
                && other.getTargetType().equals(row.getTargetType()) && other.getTargetId() == row.getTargetId()
                && other.getReporterId() == row.getReporterId());
        if (otherOpen) return false;
        row.setStatus(ReportDTO.PENDING);
        row.setAssignedToId(0);
        return true;
    }

    @Override
    public synchronized List<ClosedReport> closeOpenReports(String targetType, long targetId, String status,
                                                            long resolvedBy, String note) throws SQLException {
        check();
        List<ClosedReport> closed = new ArrayList<>();
        for (ReportDTO row : reports.values()) {
            if (row.isOpen() && row.getTargetType().equals(targetType) && row.getTargetId() == targetId) {
                row.setStatus(status);
                row.setResolutionNote(note);
                closed.add(new ClosedReport(row.getId(), row.getReporterId()));
            }
        }
        return closed;
    }

    @Override
    public synchronized long countOpenReports() throws SQLException {
        check();
        return reports.values().stream().filter(ReportDTO::isOpen).count();
    }

    @Override
    public synchronized void recordAction(ActionEntry entry) throws SQLException {
        check();
        actions.add(entry);
    }

    @Override
    public synchronized Page<ModerationActionDTO> findActions(ActionFilter filter) throws SQLException {
        check();
        List<ModerationActionDTO> rows = new ArrayList<>();
        long id = 1;
        for (ActionEntry entry : actions) {
            if (filter.userId() > 0 && !Long.valueOf(filter.userId()).equals(entry.targetUserId())
                    && !Long.valueOf(filter.userId()).equals(entry.actorUserId())) continue;
            ModerationActionDTO row = new ModerationActionDTO();
            row.setId(id++);
            row.setActorName(entry.actorName());
            row.setAction(entry.action());
            row.setTargetType(entry.targetType());
            row.setTargetId(entry.targetId());
            row.setTargetUserId(entry.targetUserId() == null ? 0 : entry.targetUserId());
            row.setReason(entry.reason());
            rows.add(row);
        }
        return new Page<>(rows, rows.size());
    }

    @Override
    public synchronized long createRestriction(long userId, String permission, String reason, long reportId,
                                               long createdBy, long expiresAtMillis) throws SQLException {
        check();
        RestrictionDTO row = new RestrictionDTO(nextRestrictionId++, permission, reason, clock.getAsLong(),
                expiresAtMillis);
        row.setUserId(userId);
        row.setReportId(reportId);
        restrictions.put(row.getId(), row);
        return row.getId();
    }

    @Override
    public synchronized List<RestrictionDTO> findActiveRestrictions(long userId) throws SQLException {
        check();
        long now = clock.getAsLong();
        return restrictions.values().stream().filter(row -> row.getUserId() == userId && row.isActiveAt(now)).toList();
    }

    @Override
    public synchronized Optional<RestrictionDTO> findRestriction(long restrictionId) throws SQLException {
        check();
        return Optional.ofNullable(restrictions.get(restrictionId));
    }

    @Override
    public synchronized boolean liftRestriction(long restrictionId, long liftedBy, String reason) throws SQLException {
        check();
        RestrictionDTO row = restrictions.get(restrictionId);
        if (row == null || !RestrictionDTO.ACTIVE.equals(row.getStatus())) return false;
        row.setStatus(RestrictionDTO.LIFTED);
        row.setLiftReason(reason);
        return true;
    }

    @Override
    public synchronized List<RestrictionDTO> expireDueRestrictions() throws SQLException {
        check();
        long now = clock.getAsLong();
        List<RestrictionDTO> due = new ArrayList<>();
        for (RestrictionDTO row : restrictions.values()) {
            if (RestrictionDTO.ACTIVE.equals(row.getStatus()) && row.getExpiresAt() > 0 && row.getExpiresAt() <= now) {
                row.setStatus(RestrictionDTO.EXPIRED);
                due.add(row);
            }
        }
        return due;
    }

    @Override
    public synchronized Page<RestrictionDTO> findRestrictions(long userId, boolean activeOnly, int page, int pageSize)
            throws SQLException {
        check();
        long now = clock.getAsLong();
        List<RestrictionDTO> rows = restrictions.values().stream()
                .filter(row -> userId <= 0 || row.getUserId() == userId)
                .filter(row -> !activeOnly || row.isActiveAt(now)).toList();
        return new Page<>(rows, rows.size());
    }

    @Override
    public synchronized long countRestrictedUsers() throws SQLException {
        check();
        long now = clock.getAsLong();
        return restrictions.values().stream().filter(row -> row.isActiveAt(now)).map(RestrictionDTO::getUserId)
                .distinct().count();
    }
}
