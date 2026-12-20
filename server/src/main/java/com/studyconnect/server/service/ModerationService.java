package com.studyconnect.server.service;

import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.ModerationStore;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.security.UserAccess;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Báo cáo vi phạm, hàng chờ kiểm duyệt, ẩn/khôi phục nội dung, cảnh báo và hạn chế quyền theo thời hạn.
 * Dùng chung cho Moderator Center trong Client (qua TCP) và trang Kiểm duyệt của GUI Server.
 *
 * <p>Người gọi đã được kiểm tra quyền của action (ActionPermissions); lớp này kiểm tra thêm phạm vi:
 * không xử lý tài khoản có vai trò ngang hoặc cao hơn, không tự xử lý nội dung/tài khoản của mình,
 * hạn chế vô thời hạn cần USER_LOCK. Mọi thao tác ghi moderation_actions và audit_logs.</p>
 */
public class ModerationService {
    public static final int MAX_REPORTS_PER_HOUR = 10;
    public static final int MAX_REPORTS_PER_DAY = 30;
    public static final long MAX_RESTRICTION_MINUTES = 365L * 24 * 60;
    static final int MAX_DETAIL = 1000;
    static final int MAX_NOTE = 500;
    private static final Set<String> TARGETS = Set.of(ReportDTO.TARGET_POST, ReportDTO.TARGET_COMMENT,
            ReportDTO.TARGET_DOCUMENT, ReportDTO.TARGET_USER);
    private static final Set<String> CONTENT_TARGETS = Set.of(ReportDTO.TARGET_POST, ReportDTO.TARGET_COMMENT,
            ReportDTO.TARGET_DOCUMENT);
    public static final String MISSING_V11 = "Database chưa áp dụng migration V11 (báo cáo vi phạm và kiểm duyệt). "
            + "Xem docs/DATABASE_MIGRATION.md.";

    /** Nội dung được báo cáo/kiểm duyệt. status theo bảng gốc (VISIBLE/HIDDEN/DELETED, ACTIVE/LOCKED...). */
    public record Target(String type, long id, long ownerId, String title, String status) {
    }

    /** Truy cập và đổi trạng thái nội dung; bản thật do RequestRouter cung cấp (phát sự kiện, báo tác giả). */
    public interface ContentGateway {
        /**
         * @param viewerId người xem (người báo cáo); 0 = người kiểm duyệt, thấy cả nội dung đã ẩn
         * @throws NoSuchElementException khi không tồn tại hoặc người xem không được thấy
         */
        Target find(String type, long id, long viewerId) throws SQLException;

        /** status: VISIBLE/HIDDEN/DELETED (tài liệu: ACTIVE thay cho VISIBLE). */
        void setStatus(String type, long id, String status, String note) throws SQLException;
    }

    /** Gửi thông báo cho người dùng và báo hàng chờ thay đổi cho người kiểm duyệt đang online. */
    public interface Notifier {
        void notifyUser(long userId, String referenceType, String referenceId, String content);

        void queueChanged();
    }

    /** Báo cáo tài liệu kiểu cũ (document_reports, V9) khi database chưa có V11. */
    public interface LegacyDocumentReports {
        void report(long reporterId, long documentId, String reason, String detail) throws SQLException;

        List<ReportDTO> list(int limit) throws SQLException;

        void close(long reportId, boolean dismissed, String note) throws SQLException;
    }

    private final ModerationStore store;
    private final PermissionService permissions;
    private final UserDAO users;
    private final AuditService audit;
    private final ContentGateway content;
    private final Notifier notifier;
    private final LegacyDocumentReports legacy;
    private final LongSupplier clock;
    private ScheduledExecutorService sweeper;

    public ModerationService(ModerationStore store, PermissionService permissions, UserDAO users, AuditService audit,
                             ContentGateway content, Notifier notifier, LegacyDocumentReports legacy) {
        this(store, permissions, users, audit, content, notifier, legacy, System::currentTimeMillis);
    }

    ModerationService(ModerationStore store, PermissionService permissions, UserDAO users, AuditService audit,
                      ContentGateway content, Notifier notifier, LegacyDocumentReports legacy, LongSupplier clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.users = Objects.requireNonNull(users, "users");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.content = Objects.requireNonNull(content, "content");
        this.notifier = notifier;
        this.legacy = legacy;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ===== Báo cáo của người dùng =====

    /** Gửi báo cáo; trả id báo cáo mới (0 khi lưu theo bảng cũ document_reports). */
    public long report(long reporterId, ModerationCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin báo cáo");
        String type = targetType(command.getTargetType(), TARGETS);
        if (command.getTargetId() <= 0) throw new IllegalArgumentException("Nội dung báo cáo không hợp lệ");
        String reason = normalize(command.getReason());
        if (reason == null || !ReportDTO.reasons().contains(reason)) {
            throw new IllegalArgumentException("Lý do báo cáo không hợp lệ");
        }
        String detail = limit(blankToNull(command.getDetail()), MAX_DETAIL, "Mô tả");
        if ("OTHER".equals(reason) && detail == null) {
            throw new IllegalArgumentException("Hãy mô tả vấn đề khi chọn \"Lý do khác\"");
        }
        Target target = content.find(type, command.getTargetId(), reporterId);
        if (target.ownerId() == reporterId) {
            throw new IllegalArgumentException(ReportDTO.TARGET_USER.equals(type)
                    ? "Không thể báo cáo tài khoản của chính mình" : "Không thể báo cáo nội dung của chính mình");
        }
        long now = clock.getAsLong();
        try {
            if (store.countReportsSince(reporterId, now - 3_600_000L) >= MAX_REPORTS_PER_HOUR
                    || store.countReportsSince(reporterId, now - 86_400_000L) >= MAX_REPORTS_PER_DAY) {
                throw new IllegalStateException("Bạn đã gửi quá nhiều báo cáo. Hãy thử lại sau.");
            }
            long id = store.createReport(new ModerationStore.NewReport(type, target.id(), target.ownerId(),
                    reporterId, reason, detail));
            if (id < 0) throw new IllegalStateException("Bạn đã báo cáo nội dung này, kiểm duyệt viên đang xử lý");
            queueChanged();
            return id;
        } catch (SQLException exception) {
            if (!RbacDAO.isMissingTable(exception)) throw exception;
            if (!ReportDTO.TARGET_DOCUMENT.equals(type) || legacy == null) throw new IllegalStateException(MISSING_V11);
            legacy.report(reporterId, target.id(), legacyReason(reason), detail);
            return 0L;
        }
    }

    // ===== Hàng chờ báo cáo =====

    public ModerationPageDTO reports(ModerationCommandDTO command) throws SQLException {
        ModerationCommandDTO filter = command == null ? new ModerationCommandDTO() : command;
        String status = normalize(filter.getStatus());
        if (status != null && !ModerationCommandDTO.STATUS_ALL.equals(status)
                && !Set.of(ReportDTO.PENDING, ReportDTO.IN_REVIEW, ReportDTO.RESOLVED, ReportDTO.DISMISSED).contains(status)) {
            throw new IllegalArgumentException("Trạng thái lọc không hợp lệ");
        }
        String type = blankToNull(filter.getTargetType()) == null ? null : targetType(filter.getTargetType(), TARGETS);
        String query = limit(blankToNull(filter.getQuery()), 100, "Từ khóa");
        int pageSize = filter.effectivePageSize();
        int page = filter.effectivePage();
        ModerationPageDTO result = new ModerationPageDTO();
        result.setPage(page);
        result.setPageSize(pageSize);
        try {
            ModerationStore.Page<ReportDTO> rows = store.findReports(
                    new ModerationStore.ReportFilter(status, type, query, page, pageSize));
            result.setReports(rows.items());
            result.setTotal(rows.total());
        } catch (SQLException exception) {
            if (!RbacDAO.isMissingTable(exception) || legacy == null) throw unavailable(exception);
            List<ReportDTO> legacyRows = new ArrayList<>();
            for (ReportDTO row : legacy.list(500)) {
                if (type != null && !type.equals(row.getTargetType())) continue;
                if (status == null ? !row.isOpen() : !ModerationCommandDTO.STATUS_ALL.equals(status)
                        && !status.equals(row.getStatus())) continue;
                if (query != null && !matches(row, query)) continue;
                legacyRows.add(row);
            }
            int from = Math.min(legacyRows.size(), page * pageSize);
            result.setReports(new ArrayList<>(legacyRows.subList(from, Math.min(legacyRows.size(), from + pageSize))));
            result.setTotal(legacyRows.size());
        }
        return result;
    }

    public long countOpenReports() throws SQLException {
        try {
            return store.countOpenReports();
        } catch (SQLException exception) {
            if (!RbacDAO.isMissingTable(exception) || legacy == null) throw exception;
            return legacy.list(500).stream().filter(ReportDTO::isOpen).count();
        }
    }

    /** CLAIM, RELEASE, RESOLVE (tùy chọn ẩn/xóa nội dung), DISMISS, REOPEN. */
    public String updateReport(UserAccess actor, AuditService.Actor who, ModerationCommandDTO command)
            throws SQLException {
        if (command == null || command.getReportId() <= 0) throw new IllegalArgumentException("Thiếu báo cáo");
        String operation = normalize(command.getOperation());
        if (operation == null) throw new IllegalArgumentException("Thiếu thao tác");
        String note = limit(blankToNull(command.getNote()), MAX_NOTE, "Ghi chú");
        Optional<ModerationStore.ReportRef> found;
        try {
            found = store.findReport(command.getReportId());
        } catch (SQLException exception) {
            if (!RbacDAO.isMissingTable(exception) || legacy == null) throw unavailable(exception);
            return updateLegacyReport(who, command.getReportId(), operation, note);
        }
        ModerationStore.ReportRef report = found.orElseThrow(() -> new NoSuchElementException("Không tìm thấy báo cáo"));
        long actorId = actor.userId();
        if ((ModerationCommandDTO.RESOLVE.equals(operation) || ModerationCommandDTO.DISMISS.equals(operation))
                && report.ownerId() == actorId && actorId > 0) {
            throw new SecurityException("Không thể tự xử lý báo cáo về nội dung hoặc tài khoản của chính bạn.");
        }
        String message;
        String action;
        switch (operation) {
            case ModerationCommandDTO.CLAIM -> {
                if (!store.claimReport(report.id(), actorId)) {
                    throw new IllegalStateException("Báo cáo đã có người nhận hoặc đã được xử lý");
                }
                action = "REPORT_CLAIM";
                message = "Đã nhận xử lý báo cáo";
            }
            case ModerationCommandDTO.RELEASE -> {
                if (!store.releaseReport(report.id())) throw new IllegalStateException("Báo cáo không ở trạng thái đang xem xét");
                action = "REPORT_RELEASE";
                message = "Đã trả báo cáo về hàng chờ";
            }
            case ModerationCommandDTO.RESOLVE -> {
                String contentStatus = normalize(command.getContentStatus());
                if (contentStatus != null) {
                    if (!Set.of("HIDDEN", "DELETED").contains(contentStatus)) {
                        throw new IllegalArgumentException("Chỉ có thể ẩn hoặc xóa nội dung khi xử lý báo cáo");
                    }
                    if (!CONTENT_TARGETS.contains(report.targetType())) {
                        throw new IllegalArgumentException("Báo cáo tài khoản: hãy cảnh báo hoặc hạn chế quyền người dùng");
                    }
                    if (!permissions.allows(actor, Permission.CONTENT_MODERATE)) {
                        throw PermissionService.denied(Permission.CONTENT_MODERATE);
                    }
                    changeContentStatus(actor, who, report.targetType(), report.targetId(), contentStatus, note,
                            report.id());
                    return "Đã xử lý báo cáo và " + ("HIDDEN".equals(contentStatus) ? "ẩn" : "xóa") + " nội dung";
                }
                if (!store.closeReport(report.id(), ReportDTO.RESOLVED, actorId, note)) {
                    throw new IllegalStateException("Báo cáo đã được xử lý");
                }
                notifyReporter(report.reporterId(), report, true);
                action = "REPORT_RESOLVE";
                message = "Đã đánh dấu báo cáo là đã xử lý";
            }
            case ModerationCommandDTO.DISMISS -> {
                if (!store.closeReport(report.id(), ReportDTO.DISMISSED, actorId, note)) {
                    throw new IllegalStateException("Báo cáo đã được xử lý");
                }
                notifyReporter(report.reporterId(), report, false);
                action = "REPORT_DISMISS";
                message = "Đã bỏ qua báo cáo";
            }
            case ModerationCommandDTO.REOPEN -> {
                if (!store.reopenReport(report.id())) {
                    throw new IllegalStateException("Không thể mở lại: báo cáo đang mở hoặc người gửi đã có báo cáo mới");
                }
                action = "REPORT_REOPEN";
                message = "Đã mở lại báo cáo";
            }
            default -> throw new IllegalArgumentException("Thao tác không hợp lệ: " + operation);
        }
        record(who, action, report.targetType(), report.targetId(), report.ownerId(), report.id(), note, null);
        if (!"REPORT_CLAIM".equals(action) && !"REPORT_RELEASE".equals(action)) {
            audit.success(who, action, "REPORT", report.id(),
                    ReportDTO.targetLabel(report.targetType()) + " #" + report.targetId() + noteSuffix(note));
        }
        queueChanged();
        return message;
    }

    private String updateLegacyReport(AuditService.Actor who, long reportId, String operation, String note)
            throws SQLException {
        boolean dismissed;
        if (ModerationCommandDTO.RESOLVE.equals(operation)) dismissed = false;
        else if (ModerationCommandDTO.DISMISS.equals(operation)) dismissed = true;
        else throw new IllegalStateException(MISSING_V11);
        legacy.close(reportId, dismissed, note);
        audit.success(who, dismissed ? "REPORT_DISMISS" : "REPORT_RESOLVE", "DOCUMENT_REPORT", reportId,
                "Báo cáo tài liệu (bảng cũ)" + noteSuffix(note));
        return dismissed ? "Đã bỏ qua báo cáo" : "Đã đánh dấu báo cáo là đã xử lý";
    }

    // ===== Nội dung =====

    public String setContentStatus(UserAccess actor, AuditService.Actor who, ModerationCommandDTO command)
            throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu nội dung");
        String type = targetType(command.getTargetType(), CONTENT_TARGETS);
        String status = normalize(command.getContentStatus());
        if (status == null || !Set.of("VISIBLE", "HIDDEN", "DELETED").contains(status)) {
            throw new IllegalArgumentException("Trạng thái nội dung không hợp lệ");
        }
        String note = limit(blankToNull(command.getNote()), MAX_NOTE, "Lý do");
        changeContentStatus(actor, who, type, command.getTargetId(), status, note, command.getReportId());
        return switch (status) {
            case "VISIBLE" -> "Đã khôi phục nội dung";
            case "HIDDEN" -> "Đã ẩn nội dung";
            default -> "Đã xóa nội dung";
        };
    }

    private void changeContentStatus(UserAccess actor, AuditService.Actor who, String type, long id, String status,
                                     String note, long reportId) throws SQLException {
        Target target = content.find(type, id, 0L);
        String stored = ReportDTO.TARGET_DOCUMENT.equals(type) && "VISIBLE".equals(status) ? "ACTIVE" : status;
        if (stored.equals(target.status())) throw new IllegalStateException("Nội dung đã ở trạng thái này");
        content.setStatus(type, id, stored, note);
        String action = switch (status) {
            case "VISIBLE" -> "CONTENT_RESTORE";
            case "HIDDEN" -> "CONTENT_HIDE";
            default -> "CONTENT_DELETE";
        };
        if (!"VISIBLE".equals(status)) {
            String resolution = note != null ? note : ("HIDDEN".equals(status) ? "Đã ẩn nội dung" : "Đã xóa nội dung");
            try {
                for (ModerationStore.ClosedReport closed : store.closeOpenReports(type, id, ReportDTO.RESOLVED,
                        actor.userId(), resolution)) {
                    notifyReporter(closed.reporterId(), type, target.title(), true);
                }
            } catch (SQLException exception) {
                if (!RbacDAO.isMissingTable(exception)) throw exception;
            }
        }
        try {
            record(who, action, type, id, target.ownerId(), reportId, note, target.title());
        } catch (IllegalStateException missing) {
            // Chưa có V11: thao tác vẫn có hiệu lực và vẫn được ghi audit_logs.
        }
        audit.success(who, action, type, id, ReportDTO.targetLabel(type) + " “" + shorten(target.title(), 80) + "”"
                + noteSuffix(note));
        queueChanged();
    }

    // ===== Người dùng =====

    public String warnUser(UserAccess actor, AuditService.Actor who, ModerationCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu người dùng");
        String reason = limit(blankToNull(command.getNote()), MAX_NOTE, "Lý do");
        if (reason == null) throw new IllegalArgumentException("Hãy nhập lý do cảnh báo");
        UserDTO target = requireTargetUser(actor, command.getUserId());
        notify(target.getId(), "USER", String.valueOf(target.getId()), "Cảnh báo từ kiểm duyệt viên: " + reason);
        record(who, "USER_WARN", ReportDTO.TARGET_USER, target.getId(), target.getId(), command.getReportId(), reason,
                null);
        audit.success(who, "USER_WARN", "USER", target.getId(), "@" + target.getUsername() + ": " + shorten(reason, 200));
        return "Đã gửi cảnh báo tới @" + target.getUsername();
    }

    public long restrictUser(UserAccess actor, AuditService.Actor who, ModerationCommandDTO command)
            throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu người dùng");
        Permission permission = Permission.fromCode(command.getPermission());
        if (permission == null || permission.getCategory() != Permission.Category.USER) {
            throw new IllegalArgumentException("Chỉ có thể hạn chế quyền thuộc nhóm Người dùng");
        }
        long minutes = command.getDurationMinutes();
        if (minutes < 0 || minutes > MAX_RESTRICTION_MINUTES) {
            throw new IllegalArgumentException("Thời hạn phải từ 1 phút đến 365 ngày, hoặc vô thời hạn");
        }
        if (minutes == 0 && !permissions.allows(actor, Permission.USER_LOCK)) {
            throw new SecurityException("Hạn chế vô thời hạn cần quyền khóa tài khoản (USER_LOCK).");
        }
        String reason = limit(blankToNull(command.getNote()), MAX_NOTE, "Lý do");
        if (reason == null) throw new IllegalArgumentException("Hãy nhập lý do hạn chế");
        UserDTO target = requireTargetUser(actor, command.getUserId());
        long expiresAt = minutes == 0 ? 0L : clock.getAsLong() + minutes * 60_000L;
        long id;
        try {
            id = store.createRestriction(target.getId(), permission.name(), reason, command.getReportId(),
                    actor.userId(), expiresAt);
        } catch (SQLException exception) {
            throw unavailable(exception);
        }
        String duration = minutes == 0 ? "vô thời hạn" : RestrictionDTO.remainingText(minutes * 60_000L);
        String message = "Bạn bị hạn chế quyền “" + permission.getDescription() + "” (" + duration + "). Lý do: " + reason;
        permissions.notifyChanged(List.of(target.getId()), message);
        notify(target.getId(), "USER", String.valueOf(target.getId()), message);
        record(who, "USER_RESTRICT", ReportDTO.TARGET_USER, target.getId(), target.getId(), command.getReportId(),
                reason, permission.name() + " " + duration);
        audit.success(who, "USER_RESTRICT", "USER", target.getId(),
                "@" + target.getUsername() + " " + permission.name() + " " + duration + ": " + shorten(reason, 200));
        return id;
    }

    public String liftRestriction(UserAccess actor, AuditService.Actor who, ModerationCommandDTO command)
            throws SQLException {
        if (command == null || command.getRestrictionId() <= 0) throw new IllegalArgumentException("Thiếu hạn chế");
        String reason = limit(blankToNull(command.getNote()), MAX_NOTE, "Lý do");
        RestrictionDTO restriction;
        try {
            restriction = store.findRestriction(command.getRestrictionId())
                    .orElseThrow(() -> new NoSuchElementException("Không tìm thấy hạn chế"));
        } catch (SQLException exception) {
            throw unavailable(exception);
        }
        if (!restriction.isActiveAt(clock.getAsLong())) throw new IllegalStateException("Hạn chế đã hết hiệu lực");
        UserDTO target = requireTargetUser(actor, restriction.getUserId());
        if (!store.liftRestriction(restriction.getId(), actor.userId(), reason)) {
            throw new IllegalStateException("Hạn chế đã hết hiệu lực");
        }
        Permission permission = Permission.fromCode(restriction.getPermission());
        String label = permission == null ? restriction.getPermission() : permission.getDescription();
        String message = "Quyền “" + label + "” của bạn đã được khôi phục.";
        permissions.notifyChanged(List.of(target.getId()), message);
        notify(target.getId(), "USER", String.valueOf(target.getId()), message);
        record(who, "RESTRICTION_LIFT", ReportDTO.TARGET_USER, target.getId(), target.getId(), restriction.getReportId(),
                reason, restriction.getPermission());
        audit.success(who, "RESTRICTION_LIFT", "USER", target.getId(),
                "@" + target.getUsername() + " " + restriction.getPermission() + noteSuffix(reason));
        return "Đã gỡ hạn chế cho @" + target.getUsername();
    }

    public ModerationPageDTO restrictions(ModerationCommandDTO command) throws SQLException {
        ModerationCommandDTO filter = command == null ? new ModerationCommandDTO() : command;
        boolean activeOnly = !ModerationCommandDTO.STATUS_ALL.equals(normalize(filter.getStatus()));
        ModerationPageDTO result = new ModerationPageDTO();
        result.setPage(filter.effectivePage());
        result.setPageSize(filter.effectivePageSize());
        try {
            ModerationStore.Page<RestrictionDTO> rows = store.findRestrictions(Math.max(0, filter.getUserId()),
                    activeOnly, filter.effectivePage(), filter.effectivePageSize());
            result.setRestrictions(rows.items());
            result.setTotal(rows.total());
        } catch (SQLException exception) {
            throw unavailable(exception);
        }
        return result;
    }

    public ModerationPageDTO history(ModerationCommandDTO command) throws SQLException {
        ModerationCommandDTO filter = command == null ? new ModerationCommandDTO() : command;
        String type = blankToNull(filter.getTargetType()) == null ? null : targetType(filter.getTargetType(), TARGETS);
        ModerationPageDTO result = new ModerationPageDTO();
        result.setPage(filter.effectivePage());
        result.setPageSize(filter.effectivePageSize());
        try {
            ModerationStore.Page<com.studyconnect.common.dto.ModerationActionDTO> rows = store.findActions(
                    new ModerationStore.ActionFilter(Math.max(0, filter.getUserId()), type,
                            Math.max(0, filter.getTargetId()), filter.effectivePage(), filter.effectivePageSize()));
            result.setActions(rows.items());
            result.setTotal(rows.total());
        } catch (SQLException exception) {
            throw unavailable(exception);
        }
        return result;
    }

    public long countRestrictedUsers() throws SQLException {
        try {
            return store.countRestrictedUsers();
        } catch (SQLException exception) {
            if (RbacDAO.isMissingTable(exception)) return 0L;
            throw exception;
        }
    }

    // ===== Hết hạn =====

    /** Đánh dấu EXPIRED các hạn chế đã quá hạn, báo cho người dùng. Quyền đã tự khôi phục từ lúc hết hạn. */
    public int expireDueRestrictions() throws SQLException {
        List<RestrictionDTO> expired;
        try {
            expired = store.expireDueRestrictions();
        } catch (SQLException exception) {
            if (RbacDAO.isMissingTable(exception)) return 0;
            throw exception;
        }
        for (RestrictionDTO restriction : expired) {
            Permission permission = Permission.fromCode(restriction.getPermission());
            String label = permission == null ? restriction.getPermission() : permission.getDescription();
            String message = "Hạn chế quyền “" + label + "” của bạn đã hết hạn.";
            permissions.notifyChanged(List.of(restriction.getUserId()), message);
            notify(restriction.getUserId(), "USER", String.valueOf(restriction.getUserId()), message);
            try {
                store.recordAction(new ModerationStore.ActionEntry(null, "Hệ thống", "RESTRICTION_EXPIRE",
                        ReportDTO.TARGET_USER, restriction.getUserId(), restriction.getUserId(),
                        restriction.getReportId() > 0 ? restriction.getReportId() : null, null,
                        restriction.getPermission()));
            } catch (SQLException exception) {
                System.err.println("[MODERATION] Không thể ghi lịch sử hết hạn: " + exception.getMessage());
            }
        }
        return expired.size();
    }

    /** Chạy kiểm tra hết hạn mỗi phút (khi Server TCP chạy). */
    public synchronized void startExpirySweeper() {
        if (sweeper != null) return;
        sweeper = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "moderation-expiry");
            thread.setDaemon(true);
            return thread;
        });
        sweeper.scheduleWithFixedDelay(() -> {
            try {
                int count = expireDueRestrictions();
                if (count > 0) System.out.println("[MODERATION] " + count + " hạn chế quyền đã hết hạn");
            } catch (SQLException | RuntimeException exception) {
                System.err.println("[MODERATION] Lỗi kiểm tra hạn chế hết hạn: " + exception.getMessage());
            }
        }, 30, 60, TimeUnit.SECONDS);
    }

    public synchronized void stopExpirySweeper() {
        if (sweeper != null) {
            sweeper.shutdownNow();
            sweeper = null;
        }
    }

    // ===== Hỗ trợ =====

    private UserDTO requireTargetUser(UserAccess actor, long userId) throws SQLException {
        if (userId <= 0) throw new IllegalArgumentException("Thiếu người dùng");
        if (userId == actor.userId()) throw new SecurityException("Không thể tự xử lý tài khoản của chính mình.");
        UserDTO user = users.findById(userId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy người dùng"));
        UserAccess target = permissions.getAccess(userId);
        if (!actor.isSuperAdmin() && target.maxRank() >= actor.maxRank()) {
            throw new SecurityException("Không thể xử lý tài khoản có vai trò ngang hoặc cao hơn bạn.");
        }
        return user;
    }

    private void record(AuditService.Actor who, String action, String targetType, long targetId, long targetUserId,
                        long reportId, String reason, String detail) throws SQLException {
        try {
            store.recordAction(new ModerationStore.ActionEntry(who == null ? null : who.userId(), actorName(who),
                    action, targetType, targetId, targetUserId > 0 ? targetUserId : null,
                    reportId > 0 ? reportId : null, reason, detail));
        } catch (SQLException exception) {
            if (RbacDAO.isMissingTable(exception)) throw new IllegalStateException(MISSING_V11);
            throw exception;
        }
    }

    private String actorName(AuditService.Actor who) throws SQLException {
        if (who == null) return "Hệ thống";
        if (who.name() != null && !who.name().isBlank()) return who.name();
        if (who.userId() != null) {
            Optional<UserDTO> user = users.findById(who.userId());
            if (user.isPresent()) return user.get().getUsername();
        }
        return who.type();
    }

    private void notifyReporter(long reporterId, ModerationStore.ReportRef report, boolean resolved) {
        String title;
        try {
            title = content.find(report.targetType(), report.targetId(), 0L).title();
        } catch (SQLException | RuntimeException exception) {
            title = null;
        }
        notifyReporter(reporterId, report.targetType(), title, resolved);
    }

    private void notifyReporter(long reporterId, String type, String title, boolean resolved) {
        String what = ReportDTO.targetLabel(type).toLowerCase(Locale.ROOT)
                + (title == null || title.isBlank() ? "" : " “" + shorten(title, 60) + "”");
        notify(reporterId, "REPORT", null, resolved
                ? "Báo cáo của bạn về " + what + " đã được xử lý. Cảm ơn bạn."
                : "Báo cáo của bạn về " + what + " đã được xem xét, chưa phát hiện vi phạm.");
    }

    private void notify(long userId, String referenceType, String referenceId, String content) {
        if (notifier != null) notifier.notifyUser(userId, referenceType, referenceId, content);
    }

    private void queueChanged() {
        if (notifier != null) notifier.queueChanged();
    }

    private static IllegalStateException unavailableState() {
        return new IllegalStateException(MISSING_V11);
    }

    private static SQLException unavailable(SQLException exception) {
        if (RbacDAO.isMissingTable(exception)) throw unavailableState();
        return exception;
    }

    private static String targetType(String value, Set<String> allowed) {
        String type = normalize(value);
        if (type == null || !allowed.contains(type)) throw new IllegalArgumentException("Loại nội dung không hợp lệ");
        return type;
    }

    static String legacyReason(String reason) {
        return switch (reason) {
            case "SPAM", "COPYRIGHT", "INAPPROPRIATE", "OTHER" -> reason;
            case "MISINFORMATION" -> "WRONG_INFO";
            case "HARASSMENT", "SCAM", "MALWARE" -> "INAPPROPRIATE";
            default -> "OTHER";
        };
    }

    /** Lý do của action DOCUMENT_REPORT cũ → mã mới. */
    public static String fromLegacyReason(String reason) {
        if (reason == null) return null;
        return "WRONG_INFO".equals(reason) ? "MISINFORMATION" : reason;
    }

    private static boolean matches(ReportDTO row, String query) {
        String text = (row.getReporterName() + " " + row.getTargetOwnerName() + " " + row.getTargetTitle() + " "
                + row.getDetail()).toLowerCase(Locale.ROOT);
        return text.contains(query.toLowerCase(Locale.ROOT));
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String limit(String value, int max, String label) {
        if (value != null && value.length() > max) {
            throw new IllegalArgumentException(label + " tối đa " + max + " ký tự");
        }
        return value;
    }

    private static String shorten(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    private static String noteSuffix(String note) {
        return note == null ? "" : " — " + shorten(note, 200);
    }
}
