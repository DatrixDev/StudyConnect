package com.studyconnect.server.controller;

import com.studyconnect.server.backup.BackupException;
import com.studyconnect.server.backup.BackupRecord;
import com.studyconnect.server.backup.BackupScheduler;
import com.studyconnect.server.backup.BackupService;
import com.studyconnect.server.backup.BackupSettings;
import com.studyconnect.server.backup.MaintenanceMode;
import com.studyconnect.server.backup.MySqlDumper;
import com.studyconnect.server.backup.RemoteExports;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.network.file.FileTransferServer;
import com.studyconnect.server.network.file.FileUploadHandler;
import com.studyconnect.server.network.guard.ConnectionGuard;
import com.studyconnect.server.network.guard.ServerTls;
import com.studyconnect.server.network.tcp.TCPServer;
import com.studyconnect.server.security.AdminSession;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.LoginRateLimiter;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.server.security.UserAccess;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.insight.SecuritySignals;
import com.studyconnect.server.util.ServerConfig;
import com.studyconnect.server.util.ServerLog;
import com.studyconnect.server.view.BackupPanel;
import com.studyconnect.server.view.DataTablePanel;
import com.studyconnect.server.view.SecurityCenterPanel;
import com.studyconnect.server.view.ServerFrame;
import com.studyconnect.server.view.ServerTheme;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Trang "Trung tâm bảo mật" và "Sao lưu &amp; khôi phục" của GUI Server. Mọi thao tác kiểm quyền phía Server
 * ({@link ServerController#runPrivileged}) và ghi audit; không hiển thị mật khẩu, token hay khóa API.
 */
final class SecurityBackupPages {
    private static final String[] LOGIN_TYPES = {"LOGIN_FAILED"};
    private static final String[] BLOCKED_TYPES = {"LOGIN_RATE_LIMITED", "REGISTER_RATE_LIMITED"};
    private static final String[] DENIED_TYPES = {"PERMISSION_DENIED", "ADMIN_LOGIN_DENIED"};
    private static final String[] UPLOAD_TYPES = {"UPLOAD_REJECTED"};
    private static final String[] CONNECTION_TYPES = {"CONNECTION_LIMITED", "FILE_CONNECTION_REJECTED",
            "FILE_CONNECTION_ABORTED"};
    private static final String[] PRIVILEGE_TYPES = {"ADMIN_ROLE_GRANTED", "SUPER_ADMIN_BOOTSTRAP"};
    private static final String[] BACKUP_TYPES = {"BACKUP_FAILED", "BACKUP_VERIFY_FAILED"};

    private final ServerController owner;
    private final UserDAO userDAO = new UserDAO();
    private volatile BackupService backups;
    private volatile BackupScheduler scheduler;
    private volatile String backupError;

    SecurityBackupPages(ServerController owner) {
        this.owner = owner;
    }

    // ------------------------------------------------------------------ khởi tạo

    /** Tạo dịch vụ sao lưu và lịch tự động. Lỗi cấu hình chỉ làm trang Sao lưu báo lỗi, không chặn GUI. */
    void startBackups() {
        try {
            ServerConfig config = ServerConfig.current();
            BackupSettings settings = BackupSettings.from(config);
            List<BackupService.StorageRoot> roots = List.of(
                    new BackupService.StorageRoot("posts", Paths.get(config.getUploadDirectory())),
                    new BackupService.StorageRoot("avatars", Paths.get(config.getAvatarDirectory())),
                    new BackupService.StorageRoot("library", Paths.get(config.getLibraryDirectory())),
                    new BackupService.StorageRoot("ai", Paths.get(config.getAiUploadDirectory())));
            BackupService service = new BackupService(settings, DatabaseConnection::getConnection, roots,
                    ServerConfig.configFile(), RemoteExports.http(),
                    new MySqlDumper(BackupService.defaultReferenceQueries(FileUploadHandler.AVATAR_URL_PREFIX)),
                    MaintenanceMode.getDefault(), Clock.systemDefaultZone());
            service.setListener(new BackupService.Listener() {
                @Override
                public void progress(String message) {
                    SwingUtilities.invokeLater(() -> owner.view.getBackupPanel().backups().setStatus(message));
                }

                @Override
                public void backupFinished(BackupRecord record) {
                    ServerController.serverLog("Sao lưu xong: " + record.name() + " (" + BackupRecord.statusLabel(
                            record.status()) + ", " + BackupService.humanBytes(record.bytes()) + ")");
                    refreshLater();
                }

                @Override
                public void backupFailed(BackupService.Kind kind, String error) {
                    // Thông báo thất bại (spec §27): nhật ký lỗi + sự kiện bảo mật mức Cao hiện ở Trung tâm bảo mật.
                    ServerLog.getInstance().error(ServerLog.Category.ERROR, "Sao lưu thất bại: " + error);
                    owner.auditService.securityEvent("BACKUP_FAILED", AuditService.SEVERITY_HIGH, null, null, null,
                            BackupRecord.kindLabel(kind.name()) + ": " + error);
                    refreshLater();
                }
            });
            MaintenanceMode.getDefault().addListener(state -> refreshLater());
            BackupScheduler created = new BackupScheduler(service, Clock.systemDefaultZone(),
                    ServerController::serverLog, new BackupScheduler.Events() {
                @Override
                public void restoreTested(String name, BackupService.CheckResult result) {
                    if (result.ok()) {
                        owner.auditService.success(AuditService.Actor.system(), "BACKUP_RESTORE_TEST", "BACKUP", name,
                                result.detail());
                    } else {
                        restoreTestFailed(name, result.detail());
                    }
                }

                @Override
                public void restoreTestFailed(String name, String error) {
                    owner.auditService.record(AuditService.Actor.system(), "BACKUP_RESTORE_TEST", "BACKUP", name,
                            AuditService.RESULT_FAILED, error);
                    owner.auditService.securityEvent("BACKUP_VERIFY_FAILED", AuditService.SEVERITY_HIGH, null, null,
                            null, name + ": " + error);
                }

                @Override
                public void offsiteCopied(String name, boolean ok, String detail) {
                    owner.auditService.record(AuditService.Actor.system(), "BACKUP_OFFSITE", "BACKUP", name,
                            ok ? AuditService.RESULT_SUCCESS : AuditService.RESULT_FAILED, detail);
                }

                @Override
                public void retentionDeleted(List<String> names) {
                    owner.auditService.success(AuditService.Actor.system(), "BACKUP_RETENTION_DELETE", "BACKUP", null,
                            String.join(", ", names));
                }
            });
            created.start();
            backups = service;
            scheduler = created;
            backupError = null;
            ServerController.serverLog("Sao lưu: thư mục " + settings.directory().toAbsolutePath()
                    + (settings.scheduleEnabled() ? ", tự động lúc " + settings.scheduleTime() : ", lịch tự động tắt")
                    + ", giữ " + settings.retentionDays() + " ngày");
        } catch (RuntimeException exception) {
            backupError = exception.getMessage();
            ServerLog.getInstance().error(ServerLog.Category.ERROR, "Không khởi tạo được sao lưu: "
                    + exception.getMessage());
        }
    }

    void close() {
        BackupScheduler current = scheduler;
        if (current != null) current.close();
    }

    private void refreshLater() {
        SwingUtilities.invokeLater(() -> {
            if (ServerFrame.BACKUP_PAGE.equals(owner.currentPage)) refreshBackups();
        });
    }

    void install() {
        SecurityCenterPanel security = owner.view.getSecurityPanel();
        security.alerts().addAction("Làm mới", false, false, ignored -> refreshOverview());
        security.alerts().addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(owner.view,
                "Cảnh báo bảo mật", SecurityCenterPanel.alertDetail(row)));
        security.alerts().setDoubleClickAction(row -> ServerTheme.showDetail(owner.view, "Cảnh báo bảo mật",
                SecurityCenterPanel.alertDetail(row)));
        security.overviewWindowSelector().addActionListener(event -> refreshOverview());

        security.events().addAction("Tìm", true, false, ignored -> searchEvents());
        security.events().addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(owner.view,
                "Sự kiện bảo mật", com.studyconnect.server.view.AuditPanel.securityDetail(row)));
        security.events().setDoubleClickAction(row -> ServerTheme.showDetail(owner.view, "Sự kiện bảo mật",
                com.studyconnect.server.view.AuditPanel.securityDetail(row)));
        security.eventQuery().addActionListener(event -> searchEvents());
        security.eventWindowSelector().addActionListener(event -> searchEvents());
        security.eventSeveritySelector().addActionListener(event -> searchEvents());

        security.restrictions().addAction("Làm mới", false, false, ignored -> refreshRestrictions());
        security.restrictions().addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(owner.view,
                "Hạn chế", SecurityCenterPanel.restrictionDetail(row)));
        security.restrictions().setDoubleClickAction(row -> ServerTheme.showDetail(owner.view, "Hạn chế",
                SecurityCenterPanel.restrictionDetail(row)));
        security.restrictions().addAction("Gỡ chặn", true, true, this::unblock);

        BackupPanel backup = owner.view.getBackupPanel();
        backup.backups().addAction("Làm mới", false, false, ignored -> refreshBackups());
        backup.backups().addAction("Sao lưu ngay", true, false, ignored -> createBackup());
        backup.backups().addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(owner.view,
                "Bản sao lưu", BackupPanel.detail(row)));
        backup.backups().setDoubleClickAction(row -> ServerTheme.showDetail(owner.view, "Bản sao lưu",
                BackupPanel.detail(row)));
        backup.backups().addAction("Kiểm tra checksum", false, true, this::verifyChecksums);
        backup.backups().addAction("Khôi phục thử", false, true, this::testRestore);
        backup.backups().addAction("Khôi phục…", false, true, this::restore);
        backup.backups().addAction("Chép ra ngoài máy chủ", false, true, this::copyOffsite);
        backup.backups().addAction("Dọn bản cũ", false, false, ignored -> applyRetention());
        backup.backups().addAction("Bật/tắt bảo trì", false, false, ignored -> toggleMaintenance());
        backup.history().addAction("Làm mới", false, false, ignored -> refreshBackups());
        backup.history().addAction("Chi tiết", false, true, row -> ServerTheme.showDetail(owner.view,
                "Lịch sử khôi phục", BackupPanel.historyDetail(row)));
        backup.history().setDoubleClickAction(row -> ServerTheme.showDetail(owner.view, "Lịch sử khôi phục",
                BackupPanel.historyDetail(row)));
    }

    // ------------------------------------------------------------------ Trung tâm bảo mật

    private UserAccess access() {
        AdminSession session = owner.adminSession;
        return session == null ? null : session.lastKnownAccess();
    }

    void refreshSecurity() {
        refreshOverview();
        searchEvents();
        refreshRestrictions();
        owner.refreshSecurityAnalysis();
    }

    private void refreshOverview() {
        SecurityCenterPanel panel = owner.view.getSecurityPanel();
        AdminSession session = owner.adminSession;
        UserAccess access = access();
        if (access == null || !access.has(Permission.SECURITY_VIEW)) {
            panel.alerts().setItems(List.of());
            panel.alerts().showError("Cần quyền SECURITY_VIEW để xem Trung tâm bảo mật.");
            return;
        }
        int hours = panel.overviewHours();
        Map<String, String> protection = protectionValues();
        panel.setOverview(Map.of("Đang tải", "…"), protection);
        panel.alerts().setLoading(true);
        new SwingWorker<Map<String, String>, Void>() {
            private List<SecurityCenterPanel.Alert> alerts = List.of();

            @Override
            protected Map<String, String> doInBackground() throws Exception {
                owner.adminConsole.require(session, Permission.SECURITY_VIEW);
                long since = System.currentTimeMillis() - Duration.ofHours(hours).toMillis();
                Map<String, Long> byType = owner.securityEventDAO.countByType(since);
                Map<String, Long> bySeverity = owner.securityEventDAO.countBySeverity(since);
                Map<String, String> values = new LinkedHashMap<>();
                values.put("Khoảng thời gian", hours < 24 ? hours + " giờ gần nhất" : (hours / 24) + " ngày gần nhất");
                values.put("Đăng nhập thất bại", String.valueOf(sum(byType, LOGIN_TYPES)));
                values.put("Bị chặn do dò mật khẩu", String.valueOf(sum(byType, BLOCKED_TYPES)));
                values.put("Yêu cầu bị từ chối quyền", String.valueOf(sum(byType, DENIED_TYPES)));
                values.put("Upload bị từ chối", String.valueOf(sum(byType, UPLOAD_TYPES)));
                values.put("Kết nối bất thường / bị giới hạn", String.valueOf(sum(byType, CONNECTION_TYPES)));
                values.put("Cấp quyền quản trị", String.valueOf(sum(byType, PRIVILEGE_TYPES)));
                values.put("Thay đổi vai trò & quyền", String.valueOf(owner.auditLogDAO.countSince(since, "ROLE_")));
                values.put("Thao tác quản trị", String.valueOf(owner.auditLogDAO.countSince(since)));
                values.put("Tài khoản đang bị khóa", String.valueOf(userDAO.countByStatus("LOCKED")));
                values.put("IP / tài khoản đang bị chặn",
                        String.valueOf(AuthService.sharedRateLimiter().activeBlocks().size()));
                values.put("Theo mức độ", severitySummary(bySeverity));
                SecuritySignals.Analysis analysis = new SecuritySignals(
                        new com.studyconnect.server.model.dao.InsightDAO()).analyze(Math.min(hours, 168));
                alerts = alerts(analysis, sum(byType, BACKUP_TYPES));
                return values;
            }

            @Override
            protected void done() {
                panel.alerts().setLoading(false);
                try {
                    panel.setOverview(get(), protection);
                    panel.alerts().setItems(alerts);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException exception) {
                    panel.setOverview(Map.of("Lỗi", owner.rootMessage(exception)), protection);
                    panel.alerts().setItems(List.of());
                    panel.alerts().showError("Không tải được tổng quan bảo mật: " + owner.rootMessage(exception));
                }
            }
        }.execute();
    }

    private Map<String, String> protectionValues() {
        Map<String, String> values = new LinkedHashMap<>();
        ServerTls.Status tls = owner.tlsStatus;
        TCPServer tcp = owner.server;
        if (tls == null) {
            String mode = ServerConfig.current().getTlsMode();
            values.put("TLS (TCP + File)", "Server chưa khởi động • cấu hình server.tls.mode=" + mode);
        } else {
            values.put("TLS (TCP + File)", tls.ready() ? tls.modeLabel() : tls.detail());
            if (tls.ready()) {
                values.put("Chứng chỉ hết hạn", ServerTheme.formatTime(tls.notAfter()) + " ("
                        + Duration.ofMillis(tls.notAfter() - System.currentTimeMillis()).toDays() + " ngày)");
                values.put("SHA-256 chứng chỉ (để ghim ở Client)", abbreviate(tls.fingerprint()));
            }
        }
        if (tcp != null && tcp.isRunning()) {
            ConnectionGuard guard = tcp.getConnectionGuard();
            values.put("Giới hạn kết nối mỗi IP", guard.maxConcurrent() + " đồng thời, " + guard.maxPerMinute()
                    + " kết nối mới/phút • đã từ chối " + guard.rejectedTotal());
        } else {
            ServerConfig config = ServerConfig.current();
            values.put("Giới hạn kết nối mỗi IP", config.getMaxConnectionsPerIp() + " đồng thời, "
                    + config.getConnectionsPerMinutePerIp() + " kết nối mới/phút (áp dụng khi Server chạy)");
        }
        values.put("Chống dò mật khẩu", LoginRateLimiter.DEFAULT_PAIR_LIMIT + " lần sai/IP + tài khoản, "
                + LoginRateLimiter.DEFAULT_IP_LIMIT + " lần/IP trong 15 phút → chặn 15 phút");
        values.put("Sao lưu", backupSummaryText());
        MaintenanceMode.State maintenance = MaintenanceMode.getDefault().state();
        values.put("Chế độ bảo trì", maintenance.enabled() ? "ĐANG BẬT — " + maintenance.reason() : "Tắt");
        return values;
    }

    private String backupSummaryText() {
        BackupService service = backups;
        if (service == null) return backupError == null ? "Chưa khởi tạo" : "Lỗi cấu hình: " + backupError;
        BackupService.Summary summary = service.summary();
        if (summary.lastGood() == null) return "Chưa có bản sao lưu dùng được";
        return "Gần nhất " + BackupPanel.time(summary.lastGood().createdAt()) + " • "
                + BackupRecord.verifyLabel(summary.lastGood().verifyStatus());
    }

    private List<SecurityCenterPanel.Alert> alerts(SecuritySignals.Analysis analysis, long backupFailures) {
        List<SecurityCenterPanel.Alert> alerts = new ArrayList<>();
        ServerTls.Status tls = owner.tlsStatus;
        String configuredTls = ServerConfig.current().getTlsMode();
        if (tls == null ? "off".equalsIgnoreCase(configuredTls) : tls.mode() == ServerTls.Mode.OFF) {
            alerts.add(new SecurityCenterPanel.Alert("MEDIUM", "TLS đang tắt",
                    "Mật khẩu đăng nhập và token đi dạng rõ giữa Client và Server. Tạo keystore PKCS12, đặt "
                            + "server.tls.mode=optional, phát hành Client có STUDYCONNECT_TLS=on rồi chuyển sang required "
                            + "(xem docs/SECURITY_AUDIT.md)."));
        } else if (tls != null && !tls.ready()) {
            alerts.add(new SecurityCenterPanel.Alert("HIGH", "Không bật được TLS", tls.detail()));
        } else if (tls != null && tls.notAfter() > 0) {
            long days = Duration.ofMillis(tls.notAfter() - System.currentTimeMillis()).toDays();
            if (days < 30) {
                alerts.add(new SecurityCenterPanel.Alert(days < 7 ? "HIGH" : "MEDIUM", "Chứng chỉ TLS sắp hết hạn",
                        "Còn " + days + " ngày. Gia hạn chứng chỉ và cập nhật dấu vân tay ghim ở Client nếu đổi khóa."));
            }
        }
        BackupService service = backups;
        if (service == null) {
            alerts.add(new SecurityCenterPanel.Alert("HIGH", "Sao lưu chưa hoạt động",
                    backupError == null ? "Dịch vụ sao lưu chưa khởi tạo." : backupError));
        } else {
            BackupService.Summary summary = service.summary();
            BackupRecord good = summary.lastGood();
            if (good == null) {
                alerts.add(new SecurityCenterPanel.Alert("HIGH", "Chưa có bản sao lưu dùng được",
                        "Tạo bản sao lưu ở trang Sao lưu & khôi phục và khôi phục thử vào database riêng."));
            } else {
                Instant created = Instant.parse(good.createdAt());
                if (created.isBefore(Instant.now().minus(Duration.ofHours(48)))) {
                    alerts.add(new SecurityCenterPanel.Alert("HIGH", "Bản sao lưu đã cũ",
                            "Bản dùng được gần nhất tạo lúc " + BackupPanel.time(good.createdAt())
                                    + ". Kiểm tra lịch sao lưu và nhật ký lỗi."));
                }
                if (summary.lastVerified() == null) {
                    alerts.add(new SecurityCenterPanel.Alert("MEDIUM", "Chưa khôi phục thử bản sao lưu nào",
                            "Bản sao lưu chưa được coi là hoàn thành khi chưa kiểm thử khả năng khôi phục. Cấu hình "
                                    + "STUDYCONNECT_BACKUP_VERIFY_DB_URL tới database riêng rồi bấm Khôi phục thử."));
                }
            }
            if (summary.lastFailure() != null && (good == null
                    || summary.lastFailure().createdAt().compareTo(good.createdAt()) > 0)) {
                alerts.add(new SecurityCenterPanel.Alert("HIGH", "Lần sao lưu gần nhất thất bại",
                        BackupPanel.time(summary.lastFailure().createdAt()) + ": " + summary.lastFailure().error()));
            }
        }
        if (backupFailures > 0) {
            alerts.add(new SecurityCenterPanel.Alert("HIGH", "Sự kiện sao lưu/khôi phục thử thất bại",
                    backupFailures + " sự kiện BACKUP_FAILED/BACKUP_VERIFY_FAILED trong khoảng thời gian này."));
        }
        MaintenanceMode.State maintenance = MaintenanceMode.getDefault().state();
        if (maintenance.enabled()) {
            alerts.add(new SecurityCenterPanel.Alert("MEDIUM", "Đang bật chế độ bảo trì",
                    "Người dùng không thao tác được. Lý do: " + maintenance.reason() + " • bật bởi "
                            + maintenance.by() + ". Tắt ở trang Sao lưu & khôi phục khi đã kiểm tra xong."));
        }
        for (SecuritySignals.Finding finding : analysis.findings()) {
            if (!"HIGH".equals(finding.severity()) && !"CRITICAL".equals(finding.severity())) continue;
            alerts.add(new SecurityCenterPanel.Alert(finding.severity(), finding.title(), finding.detail()));
        }
        return alerts;
    }

    private void searchEvents() {
        SecurityCenterPanel panel = owner.view.getSecurityPanel();
        AdminSession session = owner.adminSession;
        UserAccess access = access();
        if (access == null || !access.has(Permission.SECURITY_VIEW)) {
            panel.events().setItems(List.of());
            panel.events().showError("Cần quyền SECURITY_VIEW để xem sự kiện bảo mật.");
            return;
        }
        String query = panel.eventQuery().getText();
        int hours = panel.eventHours();
        String severity = panel.eventSeverity();
        owner.load("security-events", panel.events(), () -> {
            owner.adminConsole.require(session, Permission.SECURITY_VIEW);
            long since = hours <= 0 ? 0 : System.currentTimeMillis() - Duration.ofHours(hours).toMillis();
            return owner.securityEventDAO.search(query, since, severity, ServerController.LIST_LIMIT);
        });
    }

    private void refreshRestrictions() {
        SecurityCenterPanel panel = owner.view.getSecurityPanel();
        UserAccess access = access();
        if (access == null || !access.has(Permission.SECURITY_VIEW)) {
            panel.restrictions().setItems(List.of());
            panel.restrictions().showError("Cần quyền SECURITY_VIEW để xem IP và tài khoản bị chặn.");
            return;
        }
        List<SecurityCenterPanel.Restriction> rows = new ArrayList<>();
        for (LoginRateLimiter.Block block : AuthService.sharedRateLimiter().activeBlocks()) {
            String subject = switch (block.kind()) {
                case "PAIR" -> valueOr(block.ip(), "--") + " • " + block.account();
                case "ACCOUNT" -> block.account();
                default -> valueOr(block.ip(), "--");
            };
            rows.add(new SecurityCenterPanel.Restriction("Đăng nhập", block.kindLabel(), subject,
                    "Chặn đến " + ServerTheme.formatTime(block.blockedUntil()),
                    "REGISTER".equals(block.kind()) ? "Vượt giới hạn đăng ký tài khoản mới trong một giờ."
                            : "Nhập sai mật khẩu quá nhiều lần trong 15 phút.", block.key()));
        }
        TCPServer tcp = owner.server;
        if (tcp != null) addGuardRows(rows, "TCP Server", tcp.getConnectionGuard());
        FileTransferServer files = owner.fileTransferServer;
        if (files != null) addGuardRows(rows, "File Server", files.getConnectionGuard());
        panel.restrictions().setItems(rows);
    }

    private static void addGuardRows(List<SecurityCenterPanel.Restriction> rows, String source, ConnectionGuard guard) {
        for (ConnectionGuard.Snapshot snapshot : guard.snapshot()) {
            if (snapshot.rejected() == 0 && snapshot.open() < Math.max(2, guard.maxConcurrent() / 2)) continue;
            rows.add(new SecurityCenterPanel.Restriction(source, "Giới hạn kết nối", snapshot.ip(),
                    snapshot.open() + " kết nối đang mở",
                    snapshot.lastMinute() + " kết nối mới trong phút qua • bị từ chối " + snapshot.rejected() + " lần"
                            + (snapshot.lastRejectedAt() > 0 ? ", lần cuối " + ServerTheme.formatTime(
                            snapshot.lastRejectedAt()) : ""), null));
        }
    }

    private void unblock(SecurityCenterPanel.Restriction row) {
        if (!row.removable()) {
            owner.view.showError("Giới hạn kết nối tự hết sau một phút; không cần gỡ tay.");
            return;
        }
        if (!owner.view.confirm("Gỡ chặn " + row.kind().toLowerCase() + " " + row.subject()
                + "?\nChỉ gỡ khi đã xác nhận đây là người dùng thật (ví dụ quên mật khẩu).")) {
            return;
        }
        owner.runPrivileged("Không thể gỡ chặn", Permission.SECURITY_MANAGE, (access, actor) -> {
            boolean removed = AuthService.sharedRateLimiter().unblock(row.key());
            owner.auditService.success(actor, "SECURITY_UNBLOCK", "LOGIN_LIMIT", null,
                    row.kind() + ": " + row.subject() + (removed ? "" : " (đã hết hạn trước đó)"));
            ServerController.adminLog("Gỡ chặn " + row.kind() + ": " + row.subject());
        }, this::refreshRestrictions);
    }

    // ------------------------------------------------------------------ Sao lưu & khôi phục

    private BackupService requireService() {
        BackupService service = backups;
        if (service == null) {
            owner.view.showError("Sao lưu chưa hoạt động: " + valueOr(backupError, "chưa khởi tạo"));
        }
        return service;
    }

    void refreshBackups() {
        BackupPanel panel = owner.view.getBackupPanel();
        AdminSession session = owner.adminSession;
        UserAccess access = access();
        if (access == null || !access.has(Permission.BACKUP_MANAGE)) {
            panel.backups().setItems(List.of());
            panel.backups().showError("Cần quyền BACKUP_MANAGE (mặc định chỉ SUPER_ADMIN) để quản lý sao lưu.");
            panel.history().setItems(List.of());
            return;
        }
        BackupService service = backups;
        if (service == null) {
            panel.backups().setItems(List.of());
            panel.backups().showError("Sao lưu chưa hoạt động: " + valueOr(backupError, "chưa khởi tạo"));
            return;
        }
        panel.setStatus(statusValues(service));
        owner.load("backups", panel.backups(), () -> {
            owner.adminConsole.require(session, Permission.BACKUP_MANAGE);
            return service.list();
        });
        owner.load("backup-history", panel.history(), () -> {
            owner.adminConsole.require(session, Permission.BACKUP_MANAGE);
            return service.history(200);
        });
    }

    private Map<String, String> statusValues(BackupService service) {
        BackupSettings settings = service.settings();
        Map<String, String> values = new LinkedHashMap<>();
        Path directory = settings.directory().toAbsolutePath();
        values.put("Thư mục sao lưu", directory.toString());
        try {
            Path existing = Files.exists(directory) ? directory : directory.getParent();
            if (existing != null) {
                values.put("Dung lượng trống", BackupService.humanBytes(Files.getFileStore(existing).getUsableSpace())
                        + " (yêu cầu tối thiểu " + BackupService.humanBytes(settings.minFreeBytes()) + ")");
            }
        } catch (java.io.IOException exception) {
            values.put("Dung lượng trống", "Không đọc được: " + exception.getMessage());
        }
        BackupScheduler current = scheduler;
        values.put("Lịch tự động", !settings.scheduleEnabled() ? "Tắt (backup.schedule.enabled=false)"
                : "Hằng ngày " + settings.scheduleTime() + (current == null ? ""
                : " • lần tới " + ServerTheme.formatTime(current.nextRun().toEpochMilli())));
        values.put("Lưu giữ", settings.retentionDays() + " ngày, luôn giữ ít nhất " + settings.minKeep()
                + " bản dùng được và bản khôi phục thử gần nhất");
        values.put("Khôi phục thử", settings.verifyConfigured() ? "Database riêng: "
                + BackupService.databaseNameOf(settings.verifyDbUrl())
                : "Chưa cấu hình STUDYCONNECT_BACKUP_VERIFY_DB_URL (database riêng để khôi phục thử)");
        values.put("Ngoài máy chủ", settings.offsiteDirectory() == null ? "Chưa cấu hình STUDYCONNECT_BACKUP_OFFSITE_DIR"
                : settings.offsiteDirectory().toAbsolutePath().toString());
        values.put("Qdrant / n8n", (settings.qdrantConfigured() ? "Snapshot " + settings.qdrantCollection()
                : "Qdrant chưa cấu hình") + " • " + (settings.n8nConfigured() ? "xuất workflow n8n"
                : "n8n chưa cấu hình NEXORA_N8N_API_KEY"));
        BackupService.Summary summary = service.summary();
        values.put("Bản dùng được gần nhất", summary.lastGood() == null ? "Chưa có"
                : summary.lastGood().name() + " • " + BackupRecord.verifyLabel(summary.lastGood().verifyStatus()));
        values.put("Khôi phục thử thành công gần nhất", summary.lastVerified() == null ? "Chưa có"
                : summary.lastVerified().name());
        MaintenanceMode.State maintenance = service.maintenance().state();
        values.put("Chế độ bảo trì", maintenance.enabled() ? "ĐANG BẬT — " + maintenance.reason()
                + " (bởi " + maintenance.by() + ")" : "Tắt");
        String running = service.currentOperation();
        if (running != null) values.put("Đang chạy", running);
        return values;
    }

    private String actorName(AuditService.Actor actor) {
        return actor.display();
    }

    private void createBackup() {
        BackupService service = requireService();
        if (service == null) return;
        if (!owner.view.confirm("Tạo bản sao lưu ngay?\nDatabase được đọc trong một snapshot nhất quán, người dùng "
                + "vẫn dùng bình thường. Tùy dung lượng có thể mất vài phút.")) {
            return;
        }
        owner.view.getBackupPanel().backups().setStatus("Đang sao lưu…");
        owner.runPrivileged("Sao lưu thất bại", Permission.BACKUP_MANAGE, (access, actor) -> {
            BackupRecord record = service.create(BackupService.Kind.MANUAL, actorName(actor));
            owner.auditService.success(actor, "BACKUP_CREATE", "BACKUP", record.name(),
                    BackupRecord.statusLabel(record.status()) + ", " + BackupService.humanBytes(record.bytes())
                            + ", SHA-256 " + record.sha256());
            ServerController.adminLog("Đã tạo bản sao lưu " + record.name());
        }, this::refreshBackups);
    }

    private void verifyChecksums(BackupRecord row) {
        BackupService service = requireService();
        if (service == null) return;
        AtomicReference<BackupService.CheckResult> result = new AtomicReference<>();
        owner.runPrivileged("Không kiểm tra được", Permission.BACKUP_MANAGE, (access, actor) -> {
            BackupService.CheckResult check = service.verifyChecksums(row.name());
            result.set(check);
            owner.auditService.record(actor, "BACKUP_VERIFY", "BACKUP", row.name(),
                    check.ok() ? AuditService.RESULT_SUCCESS : AuditService.RESULT_FAILED, check.detail());
        }, () -> {
            refreshBackups();
            showResult("Kiểm tra checksum", result.get());
        });
    }

    private void testRestore(BackupRecord row) {
        BackupService service = requireService();
        if (service == null) return;
        if (!service.settings().verifyConfigured()) {
            owner.view.showError("Chưa cấu hình database riêng để khôi phục thử.\nĐặt STUDYCONNECT_BACKUP_VERIFY_DB_URL, "
                    + "STUDYCONNECT_BACKUP_VERIFY_DB_USERNAME, STUDYCONNECT_BACKUP_VERIFY_DB_PASSWORD (tên database phải "
                    + "khác database đang chạy và chứa restore/verify/test/scratch) rồi khởi động lại GUI Server.");
            return;
        }
        if (!owner.view.confirm("Khôi phục thử " + row.name() + " vào database riêng "
                + BackupService.databaseNameOf(service.settings().verifyDbUrl())
                + "?\nDữ liệu thật không bị đụng tới. Database riêng được xóa sạch trước và sau khi kiểm tra.")) {
            return;
        }
        AtomicReference<BackupService.CheckResult> result = new AtomicReference<>();
        owner.view.getBackupPanel().backups().setStatus("Đang khôi phục thử…");
        owner.runPrivileged("Khôi phục thử thất bại", Permission.BACKUP_MANAGE, (access, actor) -> {
            BackupService.CheckResult check = service.testRestore(row.name());
            result.set(check);
            owner.auditService.record(actor, "BACKUP_RESTORE_TEST", "BACKUP", row.name(),
                    check.ok() ? AuditService.RESULT_SUCCESS : AuditService.RESULT_FAILED, check.detail());
            if (!check.ok()) {
                owner.auditService.securityEvent("BACKUP_VERIFY_FAILED", AuditService.SEVERITY_HIGH, null, null, null,
                        row.name() + ": " + check.detail());
            }
        }, () -> {
            refreshBackups();
            showResult("Khôi phục thử", result.get());
        });
    }

    private void showResult(String title, BackupService.CheckResult result) {
        if (result == null) return;
        ServerTheme.showDetail(owner.view, title, (result.ok() ? "Đạt.\n\n" : "KHÔNG ĐẠT.\n\n") + result.detail());
    }

    /** Khôi phục thật: dừng TCP Server, xem kế hoạch, gõ tên bản sao lưu, nhập lại mật khẩu (spec §28, §30). */
    private void restore(BackupRecord row) {
        BackupService service = requireService();
        if (service == null) return;
        if (blocker() != null) {
            owner.view.showError(blocker());
            return;
        }
        AtomicReference<BackupService.RestorePlan> plan = new AtomicReference<>();
        owner.runPrivileged("Không lập được kế hoạch khôi phục", Permission.BACKUP_MANAGE,
                (access, actor) -> plan.set(service.plan(row.name())), () -> {
                    if (plan.get() != null) confirmRestore(service, plan.get());
                });
    }

    private String blocker() {
        TCPServer tcp = owner.server;
        if (tcp != null && tcp.isRunning()) {
            return "Hãy dừng TCP Server trước khi khôi phục (nút Dừng Server). Khôi phục thay thế database và thư mục "
                    + "tệp nên không được chạy khi người dùng đang kết nối.";
        }
        return null;
    }

    private void confirmRestore(BackupService service, BackupService.RestorePlan plan) {
        String name = plan.backup().name();
        JTextArea text = new JTextArea(BackupPanel.planText(plan), 18, 80);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        JTextField typed = new JTextField(40);
        JPasswordField password = new JPasswordField(24);
        JPanel form = new JPanel(new BorderLayout(0, 10));
        form.add(new JScrollPane(text), BorderLayout.CENTER);
        JPanel inputs = new JPanel(new GridLayout(4, 1, 0, 4));
        inputs.add(new JLabel("Gõ đúng tên bản sao lưu để xác nhận:"));
        inputs.add(typed);
        inputs.add(new JLabel("Nhập lại mật khẩu tài khoản quản trị đang đăng nhập:"));
        inputs.add(password);
        form.add(inputs, BorderLayout.SOUTH);
        int choice = JOptionPane.showConfirmDialog(owner.view, form, "Khôi phục dữ liệu", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE);
        char[] secret = password.getPassword();
        password.setText("");
        if (choice != JOptionPane.OK_OPTION) {
            Arrays.fill(secret, '\0');
            return;
        }
        if (!name.equals(typed.getText().trim())) {
            Arrays.fill(secret, '\0');
            owner.view.showError("Tên bản sao lưu không khớp. Chưa khôi phục.");
            return;
        }
        AdminSession session = owner.adminSession;
        AtomicReference<BackupService.RestoreResult> result = new AtomicReference<>();
        owner.view.getBackupPanel().backups().setStatus("Đang khôi phục…");
        owner.runPrivileged("Khôi phục thất bại", Permission.BACKUP_MANAGE, (access, actor) -> {
            owner.adminConsole.confirmPassword(session, secret, "Khôi phục " + name);
            try {
                BackupService.RestoreResult restored = service.restore(name, actorName(actor), this::blocker);
                result.set(restored);
                owner.auditService.success(actor, "BACKUP_RESTORE", "BACKUP", name, "Bản trước khôi phục: "
                        + restored.preRestoreBackup() + ", " + restored.tables() + " bảng, " + restored.rows()
                        + " dòng, " + restored.files() + " tệp");
                owner.auditService.securityEvent("BACKUP_RESTORED", AuditService.SEVERITY_HIGH, actor.userId(),
                        null, null, "Khôi phục từ " + name + " bởi " + actorName(actor));
            } catch (BackupException exception) {
                owner.auditService.record(actor, "BACKUP_RESTORE", "BACKUP", name, AuditService.RESULT_FAILED,
                        exception.getMessage());
                throw exception;
            }
        }, () -> {
            refreshBackups();
            BackupService.RestoreResult restored = result.get();
            if (restored != null) {
                ServerTheme.showDetail(owner.view, "Đã khôi phục", "Đã khôi phục từ " + restored.backup()
                        + "\nBản trước khôi phục: " + restored.preRestoreBackup()
                        + "\n" + restored.tables() + " bảng, " + restored.rows() + " dòng, " + restored.files() + " tệp"
                        + (restored.movedDirectories().isEmpty() ? "" : "\nThư mục cũ giữ lại tại:\n  "
                        + String.join("\n  ", restored.movedDirectories()))
                        + "\n\nChế độ bảo trì vẫn BẬT. Kiểm tra dữ liệu, khởi động Server rồi tắt bảo trì ở trang này.");
            }
        });
    }

    private void copyOffsite(BackupRecord row) {
        BackupService service = requireService();
        if (service == null) return;
        if (service.settings().offsiteDirectory() == null) {
            owner.view.showError("Chưa cấu hình thư mục ngoài máy chủ (STUDYCONNECT_BACKUP_OFFSITE_DIR hoặc "
                    + "backup.offsite.dir), ví dụ ổ mạng hoặc ổ gắn từ máy khác.");
            return;
        }
        owner.runPrivileged("Chép ra ngoài máy chủ thất bại", Permission.BACKUP_MANAGE, (access, actor) -> {
            try {
                BackupRecord copied = service.copyOffsite(row.name());
                owner.auditService.success(actor, "BACKUP_OFFSITE", "BACKUP", row.name(), copied.offsiteStatus());
            } catch (BackupException exception) {
                owner.auditService.record(actor, "BACKUP_OFFSITE", "BACKUP", row.name(), AuditService.RESULT_FAILED,
                        exception.getMessage());
                throw exception;
            }
        }, this::refreshBackups);
    }

    private void applyRetention() {
        BackupService service = requireService();
        if (service == null) return;
        BackupSettings settings = service.settings();
        if (!owner.view.confirm("Xóa các bản sao lưu cũ hơn " + settings.retentionDays() + " ngày?\nLuôn giữ ít nhất "
                + settings.minKeep() + " bản dùng được mới nhất và bản đã khôi phục thử gần nhất.")) {
            return;
        }
        AtomicReference<List<String>> deleted = new AtomicReference<>(List.of());
        owner.runPrivileged("Không dọn được bản cũ", Permission.BACKUP_MANAGE, (access, actor) -> {
            List<String> names = service.applyRetention();
            deleted.set(names);
            if (!names.isEmpty()) {
                owner.auditService.success(actor, "BACKUP_RETENTION_DELETE", "BACKUP", null, String.join(", ", names));
            }
        }, () -> {
            refreshBackups();
            ServerTheme.showDetail(owner.view, "Dọn bản cũ", deleted.get().isEmpty() ? "Không có bản nào cần xóa."
                    : "Đã xóa " + deleted.get().size() + " bản:\n  " + String.join("\n  ", deleted.get()));
        });
    }

    private void toggleMaintenance() {
        MaintenanceMode maintenance = MaintenanceMode.getDefault();
        boolean enable = !maintenance.enabled();
        String reason;
        if (enable) {
            reason = JOptionPane.showInputDialog(owner.view, "Lý do bảo trì (hiển thị cho người dùng):",
                    "Bật chế độ bảo trì", JOptionPane.QUESTION_MESSAGE);
            if (reason == null || reason.isBlank()) return;
        } else {
            if (!owner.view.confirm("Tắt chế độ bảo trì? Người dùng sẽ thao tác lại được ngay.")) return;
            reason = null;
        }
        owner.runPrivileged("Không đổi được chế độ bảo trì", Permission.BACKUP_MANAGE, (access, actor) -> {
            if (enable) {
                maintenance.enable(reason.trim(), actorName(actor));
                owner.auditService.success(actor, "MAINTENANCE_ENABLE", "SYSTEM", null, reason.trim());
            } else {
                maintenance.disable();
                owner.auditService.success(actor, "MAINTENANCE_DISABLE", "SYSTEM", null, null);
            }
            ServerController.adminLog(enable ? "Bật chế độ bảo trì: " + reason.trim() : "Tắt chế độ bảo trì");
        }, this::refreshBackups);
    }

    // ------------------------------------------------------------------ tiện ích

    private static long sum(Map<String, Long> counts, String... types) {
        long total = 0;
        for (String type : types) total += counts.getOrDefault(type, 0L);
        return total;
    }

    private static String severitySummary(Map<String, Long> counts) {
        StringBuilder text = new StringBuilder();
        for (String severity : new String[]{"CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"}) {
            long count = counts.getOrDefault(severity, 0L);
            if (count == 0) continue;
            if (!text.isEmpty()) text.append(" • ");
            text.append(com.studyconnect.server.view.AuditPanel.severityText(severity)).append(' ').append(count);
        }
        return text.isEmpty() ? "Không có sự kiện" : text.toString();
    }

    private static String abbreviate(String fingerprint) {
        return fingerprint == null ? "--" : fingerprint;
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
