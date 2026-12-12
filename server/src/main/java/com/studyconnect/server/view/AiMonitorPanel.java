package com.studyconnect.server.view;

import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.server.model.dto.AdminAiDocumentDTO;
import com.studyconnect.server.model.dto.ServiceStatusDTO;
import com.studyconnect.server.network.tcp.RequestStatistics;
import com.studyconnect.server.util.ServerLog;

import javax.swing.*;
import java.awt.*;

/**
 * Menu "Quản lý Nexora AI" — chỉ đọc trạng thái sẵn có, không thay đổi logic AI.
 * Số liệu không có nguồn thật thì hiển thị "Chưa có dữ liệu"/"Không hỗ trợ".
 */
public class AiMonitorPanel extends JPanel {
    private final InfoCardPanel overview = new InfoCardPanel("Tổng quan Nexora AI (lần chạy Server hiện tại)");
    private final DataTablePanel<RequestStatistics.RequestRecord> requests = new DataTablePanel<>(
            new String[]{"Thời gian", "User ID", "Kết quả", "Thời gian xử lý (ms)"},
            record -> new Object[]{ServerTheme.formatTime(record.time()),
                    record.userId() == null ? "--" : String.valueOf(record.userId()),
                    record.status() == StatusCode.SUCCESS ? "Thành công" : "Lỗi (" + record.status() + ")",
                    record.elapsedMillis()},
            record -> record.userId() + " " + record.status(),
            "Tìm theo user hoặc kết quả...");
    private final DataTablePanel<AdminAiDocumentDTO> documents = new DataTablePanel<>(
            new String[]{"ID", "Tên tệp", "Người tải lên", "Định dạng", "Dung lượng", "Trạng thái", "Tạo lúc"},
            document -> new Object[]{document.id(), document.originalName(), document.username(),
                    document.mimeType(), ServerTheme.formatBytes(document.sizeBytes()), document.status(),
                    ServerTheme.formatTime(document.createdAt())},
            document -> document.originalName() + " " + document.username() + " " + document.status(),
            "Tìm tên tệp, người tải lên...");
    private final DataTablePanel<ServiceStatusDTO> services = new DataTablePanel<>(
            new String[]{"Dịch vụ", "Trạng thái", "Chi tiết"},
            service -> new Object[]{service.name(), service.running() ? "Hoạt động" : "Không hoạt động",
                    service.detail()},
            null, "");
    private final DataTablePanel<ServerLog.Entry> logs = new DataTablePanel<>(
            new String[]{"Thời gian", "Mức", "Nội dung"},
            entry -> new Object[]{ServerTheme.formatTime(entry.time()), entry.error() ? "Lỗi" : "Thông tin",
                    entry.message()},
            ServerLog.Entry::message,
            "Tìm trong nhật ký AI...");

    public AiMonitorPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        requests.addFilter("Mọi kết quả", "Thành công", record -> record.status() == StatusCode.SUCCESS);
        requests.addFilter("Mọi kết quả", "Lỗi", record -> record.status() != StatusCode.SUCCESS);
        logs.addFilter("Mọi mức", "Lỗi", ServerLog.Entry::error);
        requests.setEmptyText("Chưa có yêu cầu AI nào kể từ khi TCP Server khởi động.");
        documents.setEmptyText("Chưa có tài liệu AI hoặc chưa đọc được bảng ai_attachments.");
        logs.setEmptyText("Chưa có nhật ký AI trong bộ nhớ.");
        logs.setColumnWidths(150, 80, 900);
        services.setColumnWidths(260, 130, 700);
        overview.setNote("Nội dung câu hỏi/câu trả lời AI không được lưu hay hiển thị ở đây.");

        JPanel overviewPage = new JPanel(new BorderLayout());
        overviewPage.setBackground(ServerTheme.BACKGROUND);
        overviewPage.add(overview, BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Tổng quan", overviewPage);
        tabs.addTab("Yêu cầu AI", requests);
        tabs.addTab("Tài liệu", documents);
        tabs.addTab("Dịch vụ", services);
        tabs.addTab("Nhật ký AI", logs);
        add(tabs, BorderLayout.CENTER);
    }

    public InfoCardPanel overview() { return overview; }
    public DataTablePanel<RequestStatistics.RequestRecord> requests() { return requests; }
    public DataTablePanel<AdminAiDocumentDTO> documents() { return documents; }
    public DataTablePanel<ServiceStatusDTO> services() { return services; }
    public DataTablePanel<ServerLog.Entry> logs() { return logs; }
}
