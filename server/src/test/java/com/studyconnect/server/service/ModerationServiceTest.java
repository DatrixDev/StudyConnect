package com.studyconnect.server.service;

import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.model.dao.InMemoryModerationStore;
import com.studyconnect.server.model.dao.InMemoryRbacDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.DefaultRoles;
import com.studyconnect.server.security.PermissionDeniedException;
import com.studyconnect.server.security.PermissionService;
import com.studyconnect.server.security.UserAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ModerationServiceTest {
    private static final long AN = 11, BINH = 12, CHI = 13, MOD = 14, ADMIN = 15, BOSS = 16;

    private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
    private InMemoryUserDAO users;
    private InMemoryModerationStore store;
    private PermissionService permissions;
    private FakeContent content;
    private final List<String> notifications = new ArrayList<>();
    private final List<Long> permissionPushes = new ArrayList<>();
    private int queueChanges;
    private final List<String> legacyCalls = new ArrayList<>();
    private ModerationService service;

    /** Nội dung giả: POST 100 của Bình, COMMENT 200 của Chi, POST 101 của MOD, POST 102 đã ẩn. */
    static final class FakeContent implements ModerationService.ContentGateway {
        final Map<String, ModerationService.Target> targets = new HashMap<>();
        final List<String> changes = new ArrayList<>();

        void put(String type, long id, long owner, String title, String status) {
            targets.put(type + id, new ModerationService.Target(type, id, owner, title, status));
        }

        @Override
        public ModerationService.Target find(String type, long id, long viewerId) {
            ModerationService.Target target = targets.get(type + id);
            if (target == null || (viewerId > 0 && !"VISIBLE".equals(target.status())
                    && !"ACTIVE".equals(target.status()))) {
                throw new NoSuchElementException("Không tìm thấy nội dung");
            }
            return target;
        }

        @Override
        public void setStatus(String type, long id, String status, String note) {
            ModerationService.Target old = targets.get(type + id);
            targets.put(type + id, new ModerationService.Target(type, id, old.ownerId(), old.title(), status));
            changes.add(type + id + "=" + status);
        }
    }

    @BeforeEach
    void setUp() {
        users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(CHI, "chi", "Chi");
        users.add(MOD, "mod", "Kiểm duyệt");
        users.add(ADMIN, "admin", "Quản trị");
        users.add(BOSS, "boss", "Cấp cao");
        InMemoryRbacDAO rbac = new InMemoryRbacDAO(users);
        rbac.grant(AN, DefaultRoles.USER);
        rbac.grant(BINH, DefaultRoles.USER);
        rbac.grant(CHI, DefaultRoles.USER);
        rbac.grant(MOD, DefaultRoles.MODERATOR);
        rbac.grant(ADMIN, DefaultRoles.ADMIN);
        rbac.grant(BOSS, DefaultRoles.SUPER_ADMIN);
        store = new InMemoryModerationStore(now::get);
        permissions = new PermissionService(rbac, users, now::get);
        permissions.useRestrictionStore(store);
        permissions.setChangeListener((ids, reason) -> permissionPushes.addAll(ids));
        content = new FakeContent();
        content.put("POST", 100, BINH, "Bài của Bình", "VISIBLE");
        content.put("COMMENT", 200, CHI, "Bình luận của Chi", "VISIBLE");
        content.put("POST", 101, MOD, "Bài của kiểm duyệt viên", "VISIBLE");
        content.put("POST", 102, BINH, "Bài đã ẩn", "HIDDEN");
        content.put("USER", BINH, BINH, "@binh", "ACTIVE");
        content.put("DOCUMENT", 300, BINH, "Tài liệu", "ACTIVE");
        service = new ModerationService(store, permissions, users, AuditService.logOnly(), content,
                new ModerationService.Notifier() {
                    @Override
                    public void notifyUser(long userId, String referenceType, String referenceId, String text) {
                        notifications.add(userId + ":" + text);
                    }

                    @Override
                    public void queueChanged() {
                        queueChanges++;
                    }
                }, new ModerationService.LegacyDocumentReports() {
                    @Override
                    public void report(long reporterId, long documentId, String reason, String detail) {
                        legacyCalls.add("report:" + documentId + ":" + reason);
                    }

                    @Override
                    public List<ReportDTO> list(int limit) {
                        ReportDTO row = new ReportDTO();
                        row.setId(7);
                        row.setTargetType("DOCUMENT");
                        row.setTargetId(300);
                        row.setStatus(ReportDTO.PENDING);
                        return List.of(row);
                    }

                    @Override
                    public void close(long reportId, boolean dismissed, String note) {
                        legacyCalls.add("close:" + reportId + ":" + dismissed);
                    }
                }, now::get);
    }

    private UserAccess access(long userId) throws SQLException {
        return permissions.getAccess(userId);
    }

    private AuditService.Actor who(long userId) {
        return AuditService.Actor.user(userId, null, "127.0.0.1");
    }

    private ModerationCommandDTO restrict(long userId, Permission permission, long minutes, String reason) {
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setUserId(userId);
        command.setPermission(permission.name());
        command.setDurationMinutes(minutes);
        command.setNote(reason);
        return command;
    }

    @Test
    void reportsAreValidatedDeduplicatedAndRateLimited() throws Exception {
        long id = service.report(AN, ModerationCommandDTO.report("POST", 100, "SPAM", null));
        assertTrue(id > 0);
        assertEquals(1, queueChanges);
        assertThrows(IllegalStateException.class,
                () -> service.report(AN, ModerationCommandDTO.report("POST", 100, "HARASSMENT", null)));
        assertThrows(IllegalArgumentException.class,
                () -> service.report(BINH, ModerationCommandDTO.report("POST", 100, "SPAM", null)), "tự báo cáo");
        assertThrows(IllegalArgumentException.class,
                () -> service.report(AN, ModerationCommandDTO.report("POST", 101, "OTHER", " ")), "Khác cần mô tả");
        assertThrows(IllegalArgumentException.class,
                () -> service.report(AN, ModerationCommandDTO.report("POST", 101, "BOGUS", null)));
        assertThrows(NoSuchElementException.class,
                () -> service.report(AN, ModerationCommandDTO.report("POST", 102, "SPAM", null)), "đã ẩn");
        assertThrows(IllegalArgumentException.class,
                () -> service.report(AN, ModerationCommandDTO.report("GROUP", 1, "SPAM", null)));

        for (int i = 0; i < ModerationService.MAX_REPORTS_PER_HOUR - 1; i++) {
            content.put("POST", 500 + i, BINH, "Bài " + i, "VISIBLE");
            service.report(CHI, ModerationCommandDTO.report("POST", 500 + i, "SPAM", null));
        }
        service.report(CHI, ModerationCommandDTO.report("USER", BINH, "HARASSMENT", "Nhắn tin quấy rối"));
        content.put("POST", 999, BINH, "Bài thêm", "VISIBLE");
        IllegalStateException limited = assertThrows(IllegalStateException.class,
                () -> service.report(CHI, ModerationCommandDTO.report("POST", 999, "SPAM", null)));
        assertTrue(limited.getMessage().contains("quá nhiều"));
    }

    @Test
    void moderatorClaimsAndResolvesByHidingContent() throws Exception {
        long first = service.report(AN, ModerationCommandDTO.report("POST", 100, "SPAM", null));
        service.report(CHI, ModerationCommandDTO.report("POST", 100, "SCAM", "Lừa đảo"));
        ModerationPageDTO open = service.reports(new ModerationCommandDTO());
        assertEquals(2, open.getTotal());
        assertEquals(2, open.getReports().get(0).getOpenReportsOnTarget());

        ModerationCommandDTO claim = new ModerationCommandDTO();
        claim.setReportId(first);
        claim.setOperation("CLAIM");
        service.updateReport(access(MOD), who(MOD), claim);
        assertThrows(IllegalStateException.class, () -> service.updateReport(access(ADMIN), who(ADMIN), claim));

        ModerationCommandDTO resolve = new ModerationCommandDTO();
        resolve.setReportId(first);
        resolve.setOperation("RESOLVE");
        resolve.setContentStatus("HIDDEN");
        resolve.setNote("Spam quảng cáo");
        String message = service.updateReport(access(MOD), who(MOD), resolve);
        assertTrue(message.contains("ẩn"));
        assertEquals(List.of("POST100=HIDDEN"), content.changes);
        assertEquals(0, service.reports(new ModerationCommandDTO()).getTotal(), "cả hai báo cáo cùng nội dung được đóng");
        assertTrue(notifications.stream().anyMatch(text -> text.startsWith(AN + ":") && text.contains("đã được xử lý")));
        assertTrue(notifications.stream().anyMatch(text -> text.startsWith(CHI + ":")));
        assertTrue(store.actions().stream().anyMatch(action -> "CONTENT_HIDE".equals(action.action())
                && Long.valueOf(BINH).equals(action.targetUserId())));
        ModerationCommandDTO allStatuses = new ModerationCommandDTO();
        allStatuses.setStatus("ALL");
        assertEquals(2, service.reports(allStatuses).getTotal());
    }

    @Test
    void moderatorsCannotJudgeTheirOwnContentAndDismissNotifiesReporter() throws Exception {
        long aboutMod = service.report(AN, ModerationCommandDTO.report("POST", 101, "SPAM", null));
        ModerationCommandDTO dismiss = new ModerationCommandDTO();
        dismiss.setReportId(aboutMod);
        dismiss.setOperation("DISMISS");
        assertThrows(SecurityException.class, () -> service.updateReport(access(MOD), who(MOD), dismiss));
        service.updateReport(access(ADMIN), who(ADMIN), dismiss);
        assertTrue(notifications.stream().anyMatch(text -> text.startsWith(AN + ":") && text.contains("chưa phát hiện")));

        ModerationCommandDTO reopen = new ModerationCommandDTO();
        reopen.setReportId(aboutMod);
        reopen.setOperation("REOPEN");
        service.updateReport(access(ADMIN), who(ADMIN), reopen);
        assertEquals(1, service.reports(new ModerationCommandDTO()).getTotal());
    }

    @Test
    void restrictionsBlockOnePermissionWithReasonAndCanBeLifted() throws Exception {
        long id = service.restrictUser(access(MOD), who(MOD), restrict(AN, Permission.COMMENT_CREATE, 60,
                "Spam bình luận"));
        assertTrue(id > 0);
        assertEquals(List.of(AN), permissionPushes);
        assertFalse(permissions.has(AN, Permission.COMMENT_CREATE));
        assertTrue(permissions.has(AN, Permission.POST_CREATE), "chỉ hạn chế đúng một quyền");
        PermissionDeniedException denied = assertThrows(PermissionDeniedException.class,
                () -> permissions.require(AN, Permission.COMMENT_CREATE));
        assertTrue(denied.isRestriction());
        assertTrue(denied.getMessage().contains("Spam bình luận"), denied.getMessage());
        assertTrue(denied.getMessage().contains("còn"), denied.getMessage());
        assertEquals(1, permissions.getAccess(AN).toDTO().getRestrictions().size());
        assertTrue(notifications.stream().anyMatch(text -> text.startsWith(AN + ":") && text.contains("hạn chế")));

        ModerationCommandDTO lift = new ModerationCommandDTO();
        lift.setRestrictionId(id);
        lift.setNote("Đã nhắc nhở");
        service.liftRestriction(access(MOD), who(MOD), lift);
        assertTrue(permissions.has(AN, Permission.COMMENT_CREATE));
        assertThrows(IllegalStateException.class, () -> service.liftRestriction(access(MOD), who(MOD), lift));
    }

    @Test
    void restrictionScopeIsLimitedByRankAndPermission() throws Exception {
        assertThrows(SecurityException.class,
                () -> service.restrictUser(access(MOD), who(MOD), restrict(AN, Permission.POST_CREATE, 0, "Vĩnh viễn")),
                "vô thời hạn cần USER_LOCK");
        assertTrue(service.restrictUser(access(ADMIN), who(ADMIN), restrict(AN, Permission.POST_CREATE, 0, "Vĩnh viễn")) > 0);
        assertThrows(SecurityException.class,
                () -> service.restrictUser(access(MOD), who(MOD), restrict(ADMIN, Permission.POST_CREATE, 60, "x")),
                "không xử lý vai trò cao hơn");
        assertThrows(SecurityException.class,
                () -> service.restrictUser(access(MOD), who(MOD), restrict(MOD, Permission.POST_CREATE, 60, "x")),
                "không tự xử lý mình");
        assertThrows(IllegalArgumentException.class,
                () -> service.restrictUser(access(BOSS), who(BOSS), restrict(AN, Permission.USER_LOCK, 60, "x")),
                "chỉ quyền nhóm Người dùng");
        assertThrows(IllegalArgumentException.class,
                () -> service.restrictUser(access(BOSS), who(BOSS), restrict(AN, Permission.POST_CREATE,
                        ModerationService.MAX_RESTRICTION_MINUTES + 1, "x")));
        assertThrows(IllegalArgumentException.class,
                () -> service.restrictUser(access(MOD), who(MOD), restrict(AN, Permission.AI_CHAT, 60, " ")),
                "cần lý do");
        assertDoesNotThrow(() -> service.restrictUser(access(BOSS), who(BOSS),
                restrict(ADMIN, Permission.AI_CHAT, 60, "Lạm dụng AI")));
    }

    @Test
    void expiredRestrictionsRestorePermissionImmediately() throws Exception {
        long id = service.restrictUser(access(MOD), who(MOD), restrict(BINH, Permission.MESSAGE_SEND, 60, "Spam tin nhắn"));
        assertFalse(permissions.has(BINH, Permission.MESSAGE_SEND));
        RestrictionDTO row = store.findRestriction(id).orElseThrow();
        assertEquals(now.get() + 60 * 60_000L, row.getExpiresAt());
        now.addAndGet(59 * 60_000L);
        assertFalse(permissions.has(BINH, Permission.MESSAGE_SEND));
        assertTrue(permissions.denial(permissions.getAccess(BINH), Permission.MESSAGE_SEND).getMessage()
                .contains("còn 1 phút"));
        now.addAndGet(60_001L);
        assertTrue(permissions.has(BINH, Permission.MESSAGE_SEND), "hết hạn là có quyền lại, không chờ tác vụ nền");
        permissionPushes.clear();
        assertEquals(1, service.expireDueRestrictions());
        assertEquals(RestrictionDTO.EXPIRED, row.getStatus());
        assertEquals(List.of(BINH), permissionPushes);
        assertEquals(0, service.expireDueRestrictions());
    }

    @Test
    void warningsAndHistoryAreRecorded() throws Exception {
        ModerationCommandDTO warn = new ModerationCommandDTO();
        warn.setUserId(BINH);
        warn.setNote("Ngôn từ thiếu tôn trọng");
        service.warnUser(access(MOD), who(MOD), warn);
        assertTrue(notifications.stream().anyMatch(text -> text.startsWith(BINH + ":") && text.contains("Cảnh báo")));
        warn.setNote(null);
        assertThrows(IllegalArgumentException.class, () -> service.warnUser(access(MOD), who(MOD), warn));

        ModerationCommandDTO filter = new ModerationCommandDTO();
        filter.setUserId(BINH);
        ModerationPageDTO history = service.history(filter);
        assertEquals(1, history.getTotal());
        assertEquals("USER_WARN", history.getActions().get(0).getAction());
        assertEquals("mod", history.getActions().get(0).getActorName());
    }

    @Test
    void withoutV11DocumentReportsUseTheOldTableAndOtherFeaturesSayWhy() throws Exception {
        store.simulateMissingTables(true);
        assertEquals(0L, service.report(AN, ModerationCommandDTO.report("DOCUMENT", 300, "MISINFORMATION", null)));
        assertEquals(List.of("report:300:WRONG_INFO"), legacyCalls);
        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> service.report(AN, ModerationCommandDTO.report("POST", 100, "SPAM", null)));
        assertTrue(missing.getMessage().contains("V11"));
        assertEquals(1, service.reports(new ModerationCommandDTO()).getTotal());

        ModerationCommandDTO dismiss = new ModerationCommandDTO();
        dismiss.setReportId(7);
        dismiss.setOperation("DISMISS");
        service.updateReport(access(ADMIN), who(ADMIN), dismiss);
        assertEquals("close:7:true", legacyCalls.get(1));
        assertThrows(IllegalStateException.class,
                () -> service.restrictUser(access(ADMIN), who(ADMIN), restrict(AN, Permission.POST_CREATE, 60, "x")));
        assertTrue(permissions.has(AN, Permission.POST_CREATE), "thiếu V11 thì không có hạn chế nào");
    }
}
