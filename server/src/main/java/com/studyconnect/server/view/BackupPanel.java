package com.studyconnect.server.view;

import com.studyconnect.server.backup.BackupRecord;
import com.studyconnect.server.backup.BackupService;

import javax.swing.*;
import java.awt.*;
import java.util.Map;

/**
 * Trang "Sao lưu &amp; khôi phục" (spec §27–28): danh sách bản sao lưu đọc từ thư mục sao lưu, trạng thái kiểm tra
 * khôi phục, lịch tự động, lịch sử khôi phục. Mọi thao tác chạy phía Server và cần quyền BACKUP_MANAGE.
 */
public class BackupPanel extends JPanel {
    private final InfoCardPanel status = new InfoCardPanel("Trạng thái sao lưu");
    private final DataTablePanel<BackupRecord> backups = new DataTablePanel<>(
            new String[]{"Bản sao lưu", "Loại", "Thời gian", "Trạng thái", "Khôi phục thử", "Dung lượng",
                    "Bảng / dòng", "Tệp", "Ngoài máy chủ", "Người yêu cầu"},
            row -> new Object[]{row.name(), BackupRecord.kindLabel(row.kind()), time(row.createdAt()),
                    BackupRecord.statusLabel(row.status()), BackupRecord.verifyLabel(row.verifyStatus()), BackupService.humanBytes(row.bytes()),
                    row.tables() + " / " + row.rows(), row.files() + (row.missingFiles() > 0
                    ? " (thiếu " + row.missingFiles() + ")" : ""), offsiteText(row.offsiteStatus()),
                    value(row.requestedBy())},
            row -> row.name() + " " + BackupRecord.kindLabel(row.kind()) + " " + BackupRecord.statusLabel(row.status()) + " " + value(row.requestedBy())
                    + " " + value(row.error()),
            "Tìm bản sao lưu...");
    private final DataTablePanel<BackupService.HistoryEntry> history = new DataTablePanel<>(
            new String[]{"Thời gian", "Bản sao lưu", "Người thực hiện", "Bản trước khôi phục", "Kết quả", "Chi tiết"},
            row -> new Object[]{value(row.at()), value(row.backup()), value(row.by()), value(row.preRestoreBackup()),
                    "SUCCESS".equals(row.result()) ? "Thành công" : "Thất bại", value(row.detail())},
            row -> value(row.backup()) + " " + value(row.by()) + " " + value(row.detail()),
            "Tìm trong lịch sử khôi phục...");
    private final JTabbedPane tabs = new JTabbedPane();

    public BackupPanel() {
        setLayout(new BorderLayout(0, 12));
        setBackground(ServerTheme.BACKGROUND);
        status.setNote("Bản sao lưu chỉ được coi là hoàn thành khi đã khôi phục thử thành công vào database riêng. "
                + "Khôi phục thật cần dừng TCP Server, xác nhận lại mật khẩu và gõ đúng tên bản sao lưu.");
        for (String value : new String[]{BackupRecord.COMPLETED, BackupRecord.PARTIAL, BackupRecord.FAILED,
                BackupRecord.MISSING}) {
            backups.addFilter("Mọi trạng thái", BackupRecord.statusLabel(value), row -> value.equals(row.status()));
        }
        for (BackupService.Kind kind : BackupService.Kind.values()) {
            backups.addFilter("Mọi loại", BackupRecord.kindLabel(kind.name()), row -> kind.name().equals(row.kind()));
        }
        backups.setColumnWidths(330, 110, 150, 140, 160, 90, 120, 90, 110, 130);
        backups.setEmptyText("Chưa có bản sao lưu nào trong thư mục sao lưu.");
        history.setColumnWidths(170, 330, 140, 330, 90, 400);
        history.setEmptyText("Chưa khôi phục lần nào.");
        tabs.addTab("Bản sao lưu", backups);
        tabs.addTab("Lịch sử khôi phục", history);
        add(status, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
    }

    public InfoCardPanel status() { return status; }
    public DataTablePanel<BackupRecord> backups() { return backups; }
    public DataTablePanel<BackupService.HistoryEntry> history() { return history; }

    public void setStatus(Map<String, String> values) {
        status.setValues(values);
    }

    public static String detail(BackupRecord row) {
        StringBuilder text = new StringBuilder()
                .append(row.name())
                .append("\nLoại: ").append(BackupRecord.kindLabel(row.kind()))
                .append("\nTạo lúc: ").append(time(row.createdAt()))
                .append(row.durationMillis() > 0 ? " (mất " + Math.max(1, row.durationMillis() / 1000) + " giây)" : "")
                .append("\nTrạng thái: ").append(BackupRecord.statusLabel(row.status()))
                .append("\nKhôi phục thử: ").append(BackupRecord.verifyLabel(row.verifyStatus()))
                .append(row.verifiedAt() == null ? "" : " lúc " + time(row.verifiedAt()))
                .append(row.verifyDetail() == null ? "" : "\n  " + row.verifyDetail())
                .append("\nDung lượng: ").append(BackupService.humanBytes(row.bytes()))
                .append("\nSHA-256: ").append(value(row.sha256()))
                .append("\nDatabase: schema V").append(row.schemaVersion() == null ? "?" : row.schemaVersion())
                .append(", ").append(row.tables()).append(" bảng, ").append(row.rows()).append(" dòng")
                .append("\nTệp: ").append(row.files()).append(" tệp, ").append(BackupService.humanBytes(row.fileBytes()))
                .append(row.missingFiles() > 0 ? "\nTệp database tham chiếu nhưng không có trong kho: "
                        + row.missingFiles() + " (xem manifest.json)" : "")
                .append("\nNgoài máy chủ: ").append(row.offsiteStatus() == null ? "--" : row.offsiteStatus())
                .append("\nNgười yêu cầu: ").append(value(row.requestedBy()));
        if (row.components() != null && !row.components().isEmpty()) {
            text.append("\n\nThành phần:");
            row.components().forEach(component -> text.append("\n  • ").append(component.name()).append(": ")
                    .append(component.status()).append(component.detail() == null ? "" : " — " + component.detail()));
        }
        if (row.error() != null) text.append("\n\nLỗi: ").append(row.error());
        return text.toString();
    }

    public static String planText(BackupService.RestorePlan plan) {
        BackupRecord backup = plan.backup();
        StringBuilder text = new StringBuilder()
                .append("Khôi phục từ: ").append(backup.name())
                .append("\nTạo lúc: ").append(time(backup.createdAt()))
                .append("\nKiểm tra khôi phục: ").append(BackupRecord.verifyLabel(backup.verifyStatus()))
                .append("\n\nDatabase hiện tại: ").append(value(plan.currentDatabase()))
                .append(" (schema V").append(plan.currentSchemaVersion() == null ? "?" : plan.currentSchemaVersion())
                .append(") → bản sao lưu schema V")
                .append(backup.schemaVersion() == null ? "?" : backup.schemaVersion())
                .append("\nSố dòng: hiện tại ").append(plan.currentRows().values().stream().mapToLong(Long::longValue).sum())
                .append(" → sau khôi phục ").append(backup.rows())
                .append("\n\nDữ liệu bị thay thế:")
                .append("\n  • Toàn bộ bảng và view của database ").append(value(plan.currentDatabase()))
                .append(" được xóa rồi tạo lại từ bản sao lưu.");
        plan.currentStorage().forEach(storage -> text.append("\n  • Thư mục ").append(storage.component())
                .append(" (").append(storage.files()).append(" tệp) được đổi tên thành *.before-restore-… và thay bằng tệp "
                        + "trong bản sao lưu (không xóa)."));
        if (!plan.warnings().isEmpty()) {
            text.append("\n\nCảnh báo:");
            plan.warnings().forEach(warning -> text.append("\n  • ").append(warning));
        }
        text.append("\n\nTrước khi khôi phục, Server tạo bản sao lưu \"trước khôi phục\" và bật chế độ bảo trì. "
                + "Nếu khôi phục lỗi, database tự quay về bản đó. Sau khi xong, chế độ bảo trì vẫn bật để bạn kiểm tra.");
        return text.toString();
    }

    public static String historyDetail(BackupService.HistoryEntry row) {
        return "Thời gian: " + value(row.at())
                + "\nBản sao lưu: " + value(row.backup())
                + "\nNgười thực hiện: " + value(row.by())
                + "\nBản trước khôi phục: " + value(row.preRestoreBackup())
                + "\nKết quả: " + ("SUCCESS".equals(row.result()) ? "Thành công" : "Thất bại")
                + "\n\n" + value(row.detail());
    }

    static String offsiteText(String status) {
        if (status == null) return "--";
        if (status.startsWith("OK")) return "Đã chép";
        if (status.startsWith("FAILED")) return "Lỗi";
        return status;
    }

    /** Thời gian ISO-8601 trong bản ghi sao lưu → giờ địa phương. */
    public static String time(String iso) {
        if (iso == null || iso.isBlank()) return "--";
        try {
            return ServerTheme.formatTime(java.time.Instant.parse(iso).toEpochMilli());
        } catch (java.time.format.DateTimeParseException exception) {
            return iso;
        }
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "--" : text;
    }
}
