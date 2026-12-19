package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.ModerationActionDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Bảng content_reports, moderation_actions, user_restrictions (V11). */
public class ModerationDAO implements ModerationStore {
    private static final String NAME = "COALESCE(NULLIF(TRIM(%1$s.full_name), ''), %1$s.username)";

    /**
     * Thời điểm do Server Java quyết định và luôn truyền qua tham số (không dùng CURRENT_TIMESTAMP của MySQL):
     * so sánh hạn chế/giới hạn tần suất vẫn đúng khi múi giờ phiên MySQL khác serverTimezone của JDBC.
     */
    private final LongSupplier clock;

    public ModerationDAO() {
        this(System::currentTimeMillis);
    }

    public ModerationDAO(LongSupplier clock) {
        this.clock = clock;
    }

    private Timestamp now() {
        return new Timestamp(clock.getAsLong());
    }

    @Override
    public long createReport(NewReport report) throws SQLException {
        String sql = """
                INSERT INTO content_reports (target_type, target_id, target_owner_id, reporter_id, reason, detail,
                                             created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, report.targetType());
            statement.setLong(2, report.targetId());
            setId(statement, 3, report.ownerId());
            statement.setLong(4, report.reporterId());
            statement.setString(5, report.reason());
            statement.setString(6, report.detail());
            statement.setTimestamp(7, now());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0L;
            }
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            if (duplicate.getErrorCode() == 1062) return -1L;
            throw duplicate;
        }
    }

    @Override
    public int countReportsSince(long reporterId, long sinceMillis) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM content_reports WHERE reporter_id = ? AND created_at >= ?")) {
            statement.setLong(1, reporterId);
            statement.setTimestamp(2, new Timestamp(sinceMillis));
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    @Override
    public Optional<ReportRef> findReport(long reportId) throws SQLException {
        String sql = """
                SELECT id, target_type, target_id, target_owner_id, reporter_id, status, assigned_to
                  FROM content_reports WHERE id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, reportId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return Optional.of(new ReportRef(result.getLong("id"), result.getString("target_type"),
                        result.getLong("target_id"), result.getLong("target_owner_id"),
                        result.getLong("reporter_id"), result.getString("status"), result.getLong("assigned_to")));
            }
        }
    }

    @Override
    public Page<ReportDTO> findReports(ReportFilter filter) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        String status = filter.status();
        if (status == null || status.isBlank()) {
            where.append(" AND r.status IN ('PENDING', 'IN_REVIEW')");
        } else if (!"ALL".equals(status)) {
            where.append(" AND r.status = ?");
            parameters.add(status);
        }
        if (filter.targetType() != null && !filter.targetType().isBlank()) {
            where.append(" AND r.target_type = ?");
            parameters.add(filter.targetType());
        }
        String query = filter.query() == null ? "" : filter.query().trim();
        if (!query.isEmpty()) {
            where.append(" AND (rep.username LIKE ? ESCAPE '!' OR own.username LIKE ? ESCAPE '!'"
                    + " OR own.full_name LIKE ? ESCAPE '!' OR r.detail LIKE ? ESCAPE '!'"
                    + " OR p.title LIKE ? ESCAPE '!' OR d.title LIKE ? ESCAPE '!' OR tu.username LIKE ? ESCAPE '!')");
            String like = "%" + escapeLike(query) + "%";
            for (int i = 0; i < 7; i++) parameters.add(like);
        }
        String from = """
                  FROM content_reports r
                  JOIN users rep ON rep.id = r.reporter_id
                  LEFT JOIN users own ON own.id = r.target_owner_id
                  LEFT JOIN users asg ON asg.id = r.assigned_to
                  LEFT JOIN users rb ON rb.id = r.resolved_by
                  LEFT JOIN posts p ON r.target_type = 'POST' AND p.id = r.target_id
                  LEFT JOIN comments c ON r.target_type = 'COMMENT' AND c.id = r.target_id
                  LEFT JOIN posts cp ON cp.id = c.post_id
                  LEFT JOIN documents d ON r.target_type = 'DOCUMENT' AND d.id = r.target_id
                  LEFT JOIN users tu ON r.target_type = 'USER' AND tu.id = r.target_id
                """;
        String select = "SELECT r.id, r.target_type, r.target_id, r.target_owner_id, r.reporter_id, r.reason,"
                + " r.detail, r.status, r.assigned_to, r.resolution_note, r.created_at, r.updated_at, r.resolved_at,"
                + " " + NAME.formatted("rep") + " AS reporter_name,"
                + " " + NAME.formatted("own") + " AS owner_name,"
                + " " + NAME.formatted("asg") + " AS assigned_name,"
                + " " + NAME.formatted("rb") + " AS resolved_name,"
                + " CASE r.target_type WHEN 'POST' THEN p.title WHEN 'COMMENT' THEN cp.title"
                + "   WHEN 'DOCUMENT' THEN d.title WHEN 'USER' THEN CONCAT('@', tu.username) END AS target_title,"
                + " CASE r.target_type WHEN 'POST' THEN LEFT(p.content, 400) WHEN 'COMMENT' THEN LEFT(c.content, 400)"
                + "   WHEN 'DOCUMENT' THEN LEFT(d.description, 400) WHEN 'USER' THEN tu.full_name END AS target_preview,"
                + " CASE r.target_type WHEN 'POST' THEN p.status WHEN 'COMMENT' THEN c.status"
                + "   WHEN 'DOCUMENT' THEN d.status WHEN 'USER' THEN tu.status END AS target_status,"
                + " (SELECT COUNT(*) FROM content_reports o WHERE o.target_type = r.target_type"
                + "   AND o.target_id = r.target_id AND o.open_flag = 1) AS open_on_target";
        int pageSize = filter.pageSize();
        int page = filter.page();
        List<ReportDTO> items = new ArrayList<>();
        long total;
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*)" + from + where)) {
                bind(statement, parameters);
                try (ResultSet result = statement.executeQuery()) {
                    total = result.next() ? result.getLong(1) : 0L;
                }
            }
            String sql = select + from + where
                    + " ORDER BY (r.status = 'PENDING') DESC, (r.status = 'IN_REVIEW') DESC, r.id DESC LIMIT ? OFFSET ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int next = bind(statement, parameters);
                statement.setInt(next, pageSize);
                statement.setLong(next + 1, (long) page * pageSize);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) items.add(report(result));
                }
            }
        }
        return new Page<>(items, total);
    }

    @Override
    public boolean claimReport(long reportId, long moderatorId) throws SQLException {
        return update("UPDATE content_reports SET status = 'IN_REVIEW', assigned_to = ? WHERE id = ? AND status = 'PENDING'",
                moderatorId, reportId) > 0;
    }

    @Override
    public boolean releaseReport(long reportId) throws SQLException {
        return update("UPDATE content_reports SET status = 'PENDING', assigned_to = NULL"
                + " WHERE id = ? AND status = 'IN_REVIEW'", reportId) > 0;
    }

    @Override
    public boolean closeReport(long reportId, String status, long resolvedBy, String note) throws SQLException {
        String sql = """
                UPDATE content_reports SET status = ?, resolved_by = ?, resolution_note = ?, resolved_at = ?
                 WHERE id = ? AND status IN ('PENDING', 'IN_REVIEW')
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            setId(statement, 2, resolvedBy);
            statement.setString(3, note);
            statement.setTimestamp(4, now());
            statement.setLong(5, reportId);
            return statement.executeUpdate() > 0;
        }
    }

    @Override
    public boolean reopenReport(long reportId) throws SQLException {
        try {
            return update("UPDATE content_reports SET status = 'PENDING', assigned_to = NULL, resolved_by = NULL,"
                    + " resolved_at = NULL WHERE id = ? AND status IN ('RESOLVED', 'DISMISSED')", reportId) > 0;
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            if (duplicate.getErrorCode() == 1062) return false;
            throw duplicate;
        }
    }

    @Override
    public List<ClosedReport> closeOpenReports(String targetType, long targetId, String status, long resolvedBy,
                                               String note) throws SQLException {
        List<ClosedReport> closed = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement select = connection.prepareStatement("""
                        SELECT id, reporter_id FROM content_reports
                         WHERE target_type = ? AND target_id = ? AND status IN ('PENDING', 'IN_REVIEW') FOR UPDATE
                        """)) {
                    select.setString(1, targetType);
                    select.setLong(2, targetId);
                    try (ResultSet result = select.executeQuery()) {
                        while (result.next()) closed.add(new ClosedReport(result.getLong(1), result.getLong(2)));
                    }
                }
                if (!closed.isEmpty()) {
                    try (PreparedStatement update = connection.prepareStatement("""
                            UPDATE content_reports SET status = ?, resolved_by = ?, resolution_note = ?,
                                   resolved_at = ?
                             WHERE target_type = ? AND target_id = ? AND status IN ('PENDING', 'IN_REVIEW')
                            """)) {
                        update.setString(1, status);
                        setId(update, 2, resolvedBy);
                        update.setString(3, note);
                        update.setTimestamp(4, now());
                        update.setString(5, targetType);
                        update.setLong(6, targetId);
                        update.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
        return closed;
    }

    @Override
    public long countOpenReports() throws SQLException {
        return count("SELECT COUNT(*) FROM content_reports WHERE status IN ('PENDING', 'IN_REVIEW')");
    }

    @Override
    public void recordAction(ActionEntry entry) throws SQLException {
        String sql = """
                INSERT INTO moderation_actions (actor_user_id, actor_name, action, target_type, target_id,
                                                target_user_id, report_id, reason, detail, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            setNullableLong(statement, 1, entry.actorUserId());
            statement.setString(2, limit(entry.actorName(), 100));
            statement.setString(3, entry.action());
            statement.setString(4, entry.targetType());
            statement.setLong(5, entry.targetId());
            setNullableLong(statement, 6, entry.targetUserId());
            setNullableLong(statement, 7, entry.reportId());
            statement.setString(8, limit(entry.reason(), 500));
            statement.setString(9, limit(entry.detail(), 500));
            statement.setTimestamp(10, now());
            statement.executeUpdate();
        }
    }

    @Override
    public Page<ModerationActionDTO> findActions(ActionFilter filter) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        if (filter.userId() > 0) {
            where.append(" AND (a.target_user_id = ? OR a.actor_user_id = ?)");
            parameters.add(filter.userId());
            parameters.add(filter.userId());
        }
        if (filter.targetType() != null && !filter.targetType().isBlank()) {
            where.append(" AND a.target_type = ?");
            parameters.add(filter.targetType());
            if (filter.targetId() > 0) {
                where.append(" AND a.target_id = ?");
                parameters.add(filter.targetId());
            }
        }
        String from = " FROM moderation_actions a LEFT JOIN users tu ON tu.id = a.target_user_id";
        List<ModerationActionDTO> items = new ArrayList<>();
        long total;
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*)" + from + where)) {
                bind(statement, parameters);
                try (ResultSet result = statement.executeQuery()) {
                    total = result.next() ? result.getLong(1) : 0L;
                }
            }
            String sql = "SELECT a.id, a.actor_name, a.action, a.target_type, a.target_id, a.target_user_id,"
                    + " a.report_id, a.reason, a.detail, a.created_at, " + NAME.formatted("tu") + " AS target_user_name"
                    + from + where + " ORDER BY a.id DESC LIMIT ? OFFSET ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int next = bind(statement, parameters);
                statement.setInt(next, filter.pageSize());
                statement.setLong(next + 1, (long) filter.page() * filter.pageSize());
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        ModerationActionDTO action = new ModerationActionDTO();
                        action.setId(result.getLong("id"));
                        action.setActorName(result.getString("actor_name"));
                        action.setAction(result.getString("action"));
                        action.setTargetType(result.getString("target_type"));
                        action.setTargetId(result.getLong("target_id"));
                        action.setTargetUserId(result.getLong("target_user_id"));
                        action.setTargetUserName(result.getString("target_user_name"));
                        action.setReportId(result.getLong("report_id"));
                        action.setReason(result.getString("reason"));
                        action.setDetail(result.getString("detail"));
                        action.setCreatedAt(millis(result.getTimestamp("created_at")));
                        items.add(action);
                    }
                }
            }
        }
        return new Page<>(items, total);
    }

    @Override
    public long createRestriction(long userId, String permission, String reason, long reportId, long createdBy,
                                  long expiresAtMillis) throws SQLException {
        String sql = """
                INSERT INTO user_restrictions (user_id, permission_code, reason, report_id, created_by, expires_at,
                                               starts_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setString(2, permission);
            statement.setString(3, reason);
            setId(statement, 4, reportId);
            setId(statement, 5, createdBy);
            if (expiresAtMillis <= 0) statement.setNull(6, Types.TIMESTAMP);
            else statement.setTimestamp(6, new Timestamp(expiresAtMillis));
            statement.setTimestamp(7, now());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0L;
            }
        }
    }

    @Override
    public List<RestrictionDTO> findActiveRestrictions(long userId) throws SQLException {
        String sql = restrictionSelect()
                + " WHERE r.user_id = ? AND r.status = 'ACTIVE'"
                + " AND (r.expires_at IS NULL OR r.expires_at > ?) ORDER BY r.id";
        List<RestrictionDTO> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setTimestamp(2, now());
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) rows.add(restriction(result));
            }
        }
        return rows;
    }

    @Override
    public Optional<RestrictionDTO> findRestriction(long restrictionId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(restrictionSelect() + " WHERE r.id = ?")) {
            statement.setLong(1, restrictionId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(restriction(result)) : Optional.empty();
            }
        }
    }

    @Override
    public boolean liftRestriction(long restrictionId, long liftedBy, String reason) throws SQLException {
        String sql = """
                UPDATE user_restrictions SET status = 'LIFTED', lifted_by = ?, lifted_at = ?, lift_reason = ?
                 WHERE id = ? AND status = 'ACTIVE'
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            setId(statement, 1, liftedBy);
            statement.setTimestamp(2, now());
            statement.setString(3, reason);
            statement.setLong(4, restrictionId);
            return statement.executeUpdate() > 0;
        }
    }

    @Override
    public List<RestrictionDTO> expireDueRestrictions() throws SQLException {
        List<RestrictionDTO> due = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement select = connection.prepareStatement(restrictionSelect()
                        + " WHERE r.status = 'ACTIVE' AND r.expires_at IS NOT NULL"
                        + " AND r.expires_at <= ? ORDER BY r.id LIMIT 500 FOR UPDATE OF r")) {
                    select.setTimestamp(1, now());
                    try (ResultSet result = select.executeQuery()) {
                        while (result.next()) due.add(restriction(result));
                    }
                }
                try (PreparedStatement update = connection.prepareStatement(
                        "UPDATE user_restrictions SET status = 'EXPIRED' WHERE id = ? AND status = 'ACTIVE'")) {
                    for (RestrictionDTO restriction : due) {
                        update.setLong(1, restriction.getId());
                        update.addBatch();
                        restriction.setStatus(RestrictionDTO.EXPIRED);
                    }
                    if (!due.isEmpty()) update.executeBatch();
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
        return due;
    }

    @Override
    public Page<RestrictionDTO> findRestrictions(long userId, boolean activeOnly, int page, int pageSize)
            throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> parameters = new ArrayList<>();
        if (userId > 0) {
            where.append(" AND r.user_id = ?");
            parameters.add(userId);
        }
        if (activeOnly) {
            where.append(" AND r.status = 'ACTIVE' AND (r.expires_at IS NULL OR r.expires_at > ?)");
            parameters.add(now());
        }
        List<RestrictionDTO> items = new ArrayList<>();
        long total;
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM user_restrictions r" + where)) {
                bind(statement, parameters);
                try (ResultSet result = statement.executeQuery()) {
                    total = result.next() ? result.getLong(1) : 0L;
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    restrictionSelect() + where + " ORDER BY r.id DESC LIMIT ? OFFSET ?")) {
                int next = bind(statement, parameters);
                statement.setInt(next, pageSize);
                statement.setLong(next + 1, (long) page * pageSize);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) items.add(restriction(result));
                }
            }
        }
        return new Page<>(items, total);
    }

    @Override
    public long countRestrictedUsers() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(DISTINCT user_id) FROM user_restrictions WHERE status = 'ACTIVE'"
                             + " AND (expires_at IS NULL OR expires_at > ?)")) {
            statement.setTimestamp(1, now());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    private static String restrictionSelect() {
        return "SELECT r.id, r.user_id, r.permission_code, r.reason, r.report_id, r.starts_at, r.expires_at,"
                + " r.status, r.lifted_at, r.lift_reason, " + NAME.formatted("u") + " AS user_name, "
                + NAME.formatted("cb") + " AS created_by_name, " + NAME.formatted("lb") + " AS lifted_by_name"
                + " FROM user_restrictions r JOIN users u ON u.id = r.user_id"
                + " LEFT JOIN users cb ON cb.id = r.created_by LEFT JOIN users lb ON lb.id = r.lifted_by";
    }

    private static RestrictionDTO restriction(ResultSet result) throws SQLException {
        RestrictionDTO restriction = new RestrictionDTO(result.getLong("id"), result.getString("permission_code"),
                result.getString("reason"), millis(result.getTimestamp("starts_at")),
                millis(result.getTimestamp("expires_at")));
        restriction.setUserId(result.getLong("user_id"));
        restriction.setUserName(result.getString("user_name"));
        restriction.setReportId(result.getLong("report_id"));
        restriction.setStatus(result.getString("status"));
        restriction.setCreatedByName(result.getString("created_by_name"));
        restriction.setLiftedByName(result.getString("lifted_by_name"));
        restriction.setLiftedAt(millis(result.getTimestamp("lifted_at")));
        restriction.setLiftReason(result.getString("lift_reason"));
        return restriction;
    }

    private static ReportDTO report(ResultSet result) throws SQLException {
        ReportDTO report = new ReportDTO();
        report.setId(result.getLong("id"));
        report.setTargetType(result.getString("target_type"));
        report.setTargetId(result.getLong("target_id"));
        report.setTargetOwnerId(result.getLong("target_owner_id"));
        report.setTargetOwnerName(result.getString("owner_name"));
        report.setTargetTitle(result.getString("target_title"));
        report.setTargetPreview(result.getString("target_preview"));
        report.setTargetStatus(result.getString("target_status"));
        report.setReporterId(result.getLong("reporter_id"));
        report.setReporterName(result.getString("reporter_name"));
        report.setReason(result.getString("reason"));
        report.setDetail(result.getString("detail"));
        report.setStatus(result.getString("status"));
        report.setAssignedToId(result.getLong("assigned_to"));
        report.setAssignedToName(result.getString("assigned_name"));
        report.setResolutionNote(result.getString("resolution_note"));
        report.setResolvedByName(result.getString("resolved_name"));
        report.setOpenReportsOnTarget(result.getInt("open_on_target"));
        report.setCreatedAt(millis(result.getTimestamp("created_at")));
        report.setUpdatedAt(millis(result.getTimestamp("updated_at")));
        report.setResolvedAt(millis(result.getTimestamp("resolved_at")));
        return report;
    }

    private static int update(String sql, Object... parameters) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, List.of(parameters));
            return statement.executeUpdate();
        }
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }

    private static int bind(PreparedStatement statement, List<Object> parameters) throws SQLException {
        int index = 1;
        for (Object parameter : parameters) {
            if (parameter instanceof Long value) statement.setLong(index++, value);
            else if (parameter instanceof Integer value) statement.setInt(index++, value);
            else if (parameter instanceof Timestamp value) statement.setTimestamp(index++, value);
            else statement.setString(index++, String.valueOf(parameter));
        }
        return index;
    }

    private static void setId(PreparedStatement statement, int index, long id) throws SQLException {
        if (id <= 0) statement.setNull(index, Types.BIGINT);
        else statement.setLong(index, id);
    }

    private static void setNullableLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null || value <= 0) statement.setNull(index, Types.BIGINT);
        else statement.setLong(index, value);
    }

    private static String limit(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }
}
