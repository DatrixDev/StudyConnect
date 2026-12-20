package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * Dữ liệu báo cáo vi phạm, lịch sử kiểm duyệt và hạn chế quyền (migration V11). {@link ModerationDAO} là bản
 * JDBC; test dùng bản trong bộ nhớ. Khi database chưa có bảng V11, các phương thức ném SQLException có
 * SQLState 42S02 ({@link RbacDAO#isMissingTable}).
 */
public interface ModerationStore {

    /** Báo cáo mới. {@code ownerId} = 0 khi không xác định. */
    record NewReport(String targetType, long targetId, long ownerId, long reporterId, String reason, String detail) {
    }

    /** Thông tin tối thiểu để xử lý một báo cáo. */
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

    /** Báo cáo vừa được đóng (để báo cho người gửi). */
    record ClosedReport(long reportId, long reporterId) {
    }

    /** @return id báo cáo mới, hoặc -1 nếu người này đang có báo cáo mở cho cùng nội dung */
    long createReport(NewReport report) throws SQLException;

    int countReportsSince(long reporterId, long sinceMillis) throws SQLException;

    Optional<ReportRef> findReport(long reportId) throws SQLException;

    Page<ReportDTO> findReports(ReportFilter filter) throws SQLException;

    /** PENDING → IN_REVIEW, giao cho người xử lý. */
    boolean claimReport(long reportId, long moderatorId) throws SQLException;

    /** IN_REVIEW → PENDING. */
    boolean releaseReport(long reportId) throws SQLException;

    /** Báo cáo đang mở → RESOLVED/DISMISSED. */
    boolean closeReport(long reportId, String status, long resolvedBy, String note) throws SQLException;

    /** RESOLVED/DISMISSED → PENDING. False nếu người gửi đã có báo cáo mở khác cho cùng nội dung. */
    boolean reopenReport(long reportId) throws SQLException;

    /** Đóng mọi báo cáo đang mở của một nội dung. */
    List<ClosedReport> closeOpenReports(String targetType, long targetId, String status, long resolvedBy, String note)
            throws SQLException;

    long countOpenReports() throws SQLException;

    void recordAction(ActionEntry entry) throws SQLException;

    Page<ModerationActionDTO> findActions(ActionFilter filter) throws SQLException;

    /** {@code expiresAtMillis} = 0 cho hạn chế vô thời hạn. */
    long createRestriction(long userId, String permission, String reason, long reportId, long createdBy,
                           long expiresAtMillis) throws SQLException;

    /** Hạn chế còn hiệu lực tại thời điểm hiện tại của database. */
    List<RestrictionDTO> findActiveRestrictions(long userId) throws SQLException;

    Optional<RestrictionDTO> findRestriction(long restrictionId) throws SQLException;

    boolean liftRestriction(long restrictionId, long liftedBy, String reason) throws SQLException;

    /** Chuyển các hạn chế đã quá hạn sang EXPIRED và trả về chúng. */
    List<RestrictionDTO> expireDueRestrictions() throws SQLException;

    Page<RestrictionDTO> findRestrictions(long userId, boolean activeOnly, int page, int pageSize) throws SQLException;

    long countRestrictedUsers() throws SQLException;
}
