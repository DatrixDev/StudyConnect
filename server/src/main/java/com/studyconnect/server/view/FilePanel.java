package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminFileDTO;
import com.studyconnect.server.network.file.FileTransferServer;

import javax.swing.*;
import java.awt.*;

/** Menu "Quản lý tệp": danh sách tệp đính kèm và phiên truyền tải. Không có thao tác xóa tệp. */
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
        transfers.setEmptyText("Chưa có phiên truyền tải nào trong lần chạy File Server hiện tại.");
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Danh sách tệp", files);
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
    public DataTablePanel<FileTransferServer.TransferSnapshot> transfers() { return transfers; }

    /** Tệp kèm kết quả kiểm tra tồn tại trên đĩa (Controller kiểm tra ngoài EDT). */
    public record FileRow(AdminFileDTO file, boolean onDisk) {
    }
}
