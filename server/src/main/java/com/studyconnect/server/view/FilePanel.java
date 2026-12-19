package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminFileDTO;
import com.studyconnect.server.model.dao.DocumentAdminDAO;
import com.studyconnect.server.network.file.FileTransferServer;

import javax.swing.*;
import java.awt.*;


public class FilePanel extends JPanel {
    private final DataTablePanel<FileRow> files = new DataTablePanel<>(
            new String[]{"ID", "Tên tệp", "Loại", "Dung lượng", "Người tải lên", "Bài viết", "Trạng thái bài",
                    "Trạng thái tệp", "Trên đĩa", "Tạo lúc"},
            row -> new Object[]{row.file().id(), row.file().originalName(), typeText(row.file().attachmentType()),
                    ServerTheme.formatBytes(row.file().sizeBytes()), row.file().uploaderName(),
                    row.file().postId() == null ? "Chưa gắn" : "#" + row.file().postId(),
                    ContentPanel.statusText(row.file().postStatus()), fileStatusText(row.file().status()),
                    row.onDisk() ? "Có" : "Thiếu", ServerTheme.formatTime(row.file().createdAt())},
            row -> row.file().originalName() + " " + row.file().uploaderName() + " " + row.file().mimeType(),
            "Tìm tên tệp, người tải lên...");
    private final DocumentAdminPanel library = new DocumentAdminPanel();
    private final DocumentStatsPanel libraryStats = new DocumentStatsPanel();
    private final DataTablePanel<DocumentAdminDAO.UserUsage> usage = new DataTablePanel<>(
            new String[]{"ID", "Tài khoản", "Họ tên", "Trạng thái", "Hiển thị", "Ẩn / xóa", "Dung lượng", "Quota",
                    "Tải lên 24 giờ", "Lượt tải", "Lượt xem", "Tải lên gần nhất", "Quyền tải lên"},
            row -> new Object[]{row.userId(), row.username(), row.name(),
                    "LOCKED".equals(row.accountStatus()) ? "Bị khóa" : "Hoạt động", row.active(),
                    row.hidden() + " / " + row.deleted(), ServerTheme.formatBytes(row.usedBytes()), quotaText(row),
                    row.uploadsLast24Hours() + " / " + dailyText(row), row.downloads(), row.views(),
                    ServerTheme.formatTime(row.lastUploadAt()), row.uploadRestricted() ? "Bị hạn chế" : "Được phép"},
            row -> row.username() + " " + row.name() + " " + (row.quotaNote() == null ? "" : row.quotaNote()),
            "Tìm tài khoản, họ tên, ghi chú quota...");
    private final DataTablePanel<DocumentAdminDAO.DuplicateGroup> duplicates = new DataTablePanel<>(
            new String[]{"SHA-256", "Số bản", "Số người tải lên", "Tổng dung lượng", "ID tài liệu", "Tiêu đề",
                    "Lần đầu", "Lần gần nhất"},
            row -> new Object[]{row.sha256().substring(0, Math.min(16, row.sha256().length())) + "…", row.documents(),
                    row.uploaders(), ServerTheme.formatBytes(row.totalBytes()), row.documentIds(), row.titles(),
                    ServerTheme.formatTime(row.firstAt()), ServerTheme.formatTime(row.lastAt())},
            row -> row.sha256() + " " + row.titles() + " " + row.documentIds(),
            "Tìm SHA-256, tiêu đề, ID...");
    private final JTabbedPane tabs;
    private long defaultQuotaBytes;
    private int defaultDailyUploads;
    private final DataTablePanel<FileTransferServer.TransferSnapshot> transfers = new DataTablePanel<>(
            new String[]{"Phiên", "Thao tác", "User ID", "Tệp", "Kích thước", "Tiến độ", "Trạng thái", "Lỗi",
                    "IP", "Bắt đầu", "Kết thúc"},
            transfer -> new Object[]{transfer.id().substring(0, 8), operationText(transfer.operation()),
                    transfer.userId() == null ? "--" : String.valueOf(transfer.userId()),
                    transfer.fileName() == null ? "--" : transfer.fileName(),
                    transfer.totalBytes() <= 0 ? "--" : ServerTheme.formatBytes(transfer.totalBytes()),
                    transfer.progress() < 0 ? ServerTheme.formatBytes(transfer.upload()
                            ? transfer.receivedBytes() : transfer.sentBytes()) : transfer.progress() + "%",
                    transferStatusText(transfer.status()), transfer.error() == null ? "" : transfer.error(),
                    transfer.remoteHost(), ServerTheme.formatTime(transfer.startedAt()),
                    ServerTheme.formatTime(transfer.finishedAt())},
            transfer -> transfer.operation() + " " + transfer.fileName() + " " + transfer.error()
                    + " " + transfer.remoteHost(),
            "Tìm thao tác, tệp, lỗi, IP...");

    public FilePanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        files.addFilter("Mọi loại", "Ảnh", row -> "IMAGE".equals(row.file().attachmentType()));
        files.addFilter("Mọi loại", "Tài liệu", row -> "DOCUMENT".equals(row.file().attachmentType()));
        for (String status : new String[]{"TEMPORARY", "ACTIVE", "DELETED"}) {
            files.addFilter("Mọi trạng thái", fileStatusText(status), row -> status.equals(row.file().status()));
        }
        files.addFilter("Mọi vị trí", "Thiếu trên đĩa", row -> !row.onDisk());
        for (String status : new String[]{"RUNNING", "COMPLETED", "FAILED", "CLOSED"}) {
            transfers.addFilter("Mọi trạng thái", transferStatusText(status), item -> status.equals(item.status()));
        }
        files.setColumnWidths(60, 240, 80, 90, 140, 80, 100, 100, 70, 150);
        files.setEmptyText("Chưa có tệp đính kèm nào.");
        usage.addFilter("Mọi người dùng", "Có quota riêng", row -> row.quotaMb() != null || row.quotaDailyUploads() != null);
        usage.addFilter("Mọi người dùng", "Đang bị hạn chế tải lên", DocumentAdminDAO.UserUsage::uploadRestricted);
        usage.addFilter("Mọi người dùng", "Đã dùng từ 80% quota", row -> {
            long quota = row.quotaMb() == null ? defaultQuotaBytes : row.quotaMb() * 1024L * 1024L;
            return quota > 0 && row.usedBytes() * 5 >= quota * 4;
        });
        usage.setColumnWidths(50, 110, 150, 80, 60, 70, 90, 140, 110, 65, 65, 140, 85);
        usage.setEmptyText("Chưa có người dùng nào tải tài liệu lên.");
        duplicates.setColumnWidths(150, 60, 110, 110, 140, 360, 150, 150);
        duplicates.setEmptyText("Không có tài liệu trùng (cùng SHA-256) trong các tài liệu chưa xóa.");
        transfers.setEmptyText("Chưa có phiên truyền tải nào trong lần chạy File Server hiện tại.");
        tabs = new JTabbedPane();
        tabs.addTab("Danh sách tệp", files);
        tabs.addTab("Thư viện tài liệu", library);
        tabs.addTab("Thống kê tài liệu", libraryStats);
        tabs.addTab("Dung lượng & quota", usage);
        tabs.addTab("Tài liệu trùng lặp", duplicates);
        tabs.addTab("Phiên truyền tải", transfers);
        add(tabs, BorderLayout.CENTER);
    }

    private static String typeText(String type) {
        return "IMAGE".equals(type) ? "Ảnh" : "DOCUMENT".equals(type) ? "Tài liệu" : String.valueOf(type);
    }

    private static String fileStatusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "TEMPORARY" -> "Tạm (chưa đăng)";
            case "ACTIVE" -> "Đang dùng";
            case "DELETED" -> "Đã gỡ";
            default -> status;
        };
    }

    private static String operationText(String operation) {
        if (operation == null) return "--";
        return switch (operation) {
            case "UPLOAD_POST_ATTACHMENT" -> "Tải lên tệp bài viết";
            case "DOWNLOAD_POST_ATTACHMENT" -> "Tải xuống tệp bài viết";
            case "UPLOAD_AVATAR" -> "Tải lên ảnh đại diện";
            case "DOWNLOAD_AVATAR" -> "Tải ảnh đại diện";
            case "UPLOAD_AI_ATTACHMENT" -> "Tải lên tài liệu AI";
            case "UPLOAD_DOCUMENT" -> "Tải lên thư viện";
            case "DOWNLOAD_DOCUMENT" -> "Tải xuống thư viện";
            case "PREVIEW_DOCUMENT" -> "Xem trước tài liệu";
            default -> operation;
        };
    }

    private static String transferStatusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "RUNNING" -> "Đang truyền";
            case "COMPLETED" -> "Hoàn tất";
            case "FAILED" -> "Lỗi";
            case "CLOSED" -> "Đã đóng (AI)";
            default -> status;
        };
    }

    public DataTablePanel<FileRow> files() { return files; }
    /** Chuyển sang tab Thư viện tài liệu (từ tab quota hoặc trùng lặp). */
    public void showLibraryTab() {
        tabs.setSelectedComponent(library);
    }

    public void addTabChangeListener(Runnable listener) {
        tabs.addChangeListener(event -> listener.run());
    }

    public Component selectedTab() {
        return tabs.getSelectedComponent();
    }

    public DocumentAdminPanel library() { return library; }
    public DocumentStatsPanel libraryStats() { return libraryStats; }
    public DataTablePanel<DocumentAdminDAO.UserUsage> usage() { return usage; }
    public DataTablePanel<DocumentAdminDAO.DuplicateGroup> duplicates() { return duplicates; }

    /** Quota mặc định trong cấu hình Server, để hiện cột Quota khi người dùng không có quota riêng. */
    public void setDefaultQuota(long quotaBytes, int dailyUploads) {
        this.defaultQuotaBytes = quotaBytes;
        this.defaultDailyUploads = dailyUploads;
    }

    private String quotaText(DocumentAdminDAO.UserUsage row) {
        long quota = row.quotaMb() == null ? defaultQuotaBytes : row.quotaMb() * 1024L * 1024L;
        if (quota <= 0) return "--";
        long percent = Math.round(row.usedBytes() * 100.0 / quota);
        return ServerTheme.formatBytes(quota) + " (" + percent + "%)" + (row.quotaMb() == null ? "" : " riêng");
    }

    private String dailyText(DocumentAdminDAO.UserUsage row) {
        int daily = row.quotaDailyUploads() == null ? defaultDailyUploads : row.quotaDailyUploads();
        return daily <= 0 ? "--" : daily + (row.quotaDailyUploads() == null ? "" : " riêng");
    }
    public DataTablePanel<FileTransferServer.TransferSnapshot> transfers() { return transfers; }


    public record FileRow(AdminFileDTO file, boolean onDisk) {
    }


}
