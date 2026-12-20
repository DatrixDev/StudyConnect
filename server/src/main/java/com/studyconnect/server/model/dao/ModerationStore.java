package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;






public interface ModerationStore {


    record NewReport(String targetType, long targetId, long ownerId, long reporterId, String reason, String detail) {
    }


    record ReportRef(long id, String targetType, long targetId, long ownerId, long reporterId, String status,
                     long assignedTo) {
    }

    record ReportFilter(String status, String targetType, String query, int page, int pageSize) {
    }

    record ActionFilter(long userId, String targetType, long targetId, int page, int pageSize) {
    }

    record Page<T>(List<T> items, long total) {
    }

    record ActionEntry(Long actorUserId, String actorName, String action, String targetType, long targetId,
                       Long targetUserId, Long reportId, String reason, String detail) {
    }


    record ClosedReport(long reportId, long reporterId) {
    }


    long createReport(NewReport report) throws SQLException;

    int countReportsSince(long reporterId, long sinceMillis) throws SQLException;

    Optional<ReportRef> findReport(long reportId) throws SQLException;

    Page<ReportDTO> findReports(ReportFilter filter) throws SQLException;


    boolean claimReport(long reportId, long moderatorId) throws SQLException;


    boolean releaseReport(long reportId) throws SQLException;


    boolean closeReport(long reportId, String status, long resolvedBy, String note) throws SQLException;


    boolean reopenReport(long reportId) throws SQLException;


    List<ClosedReport> closeOpenReports(String targetType, long targetId, String status, long resolvedBy, String note)
            throws SQLException;

    long countOpenReports() throws SQLException;

    void recordAction(ActionEntry entry) throws SQLException;

    Page<ModerationActionDTO> findActions(ActionFilter filter) throws SQLException;


    long createRestriction(long userId, String permission, String reason, long reportId, long createdBy,
                           long expiresAtMillis) throws SQLException;


    List<RestrictionDTO> findActiveRestrictions(long userId) throws SQLException;

    Optional<RestrictionDTO> findRestriction(long restrictionId) throws SQLException;

    boolean liftRestriction(long restrictionId, long liftedBy, String reason) throws SQLException;


    List<RestrictionDTO> expireDueRestrictions() throws SQLException;

    Page<RestrictionDTO> findRestrictions(long userId, boolean activeOnly, int page, int pageSize) throws SQLException;

    long countRestrictedUsers() throws SQLException;
}
