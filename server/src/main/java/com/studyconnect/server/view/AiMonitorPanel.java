package com.studyconnect.server.view;

import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.model.dto.AdminAiDocumentDTO;
import com.studyconnect.server.model.dto.ServiceStatusDTO;
import com.studyconnect.server.network.tcp.RequestStatistics;
import com.studyconnect.server.util.ServerLog;

import javax.swing.*;
import java.awt.*;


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
    private final InfoCardPanel gateway = new InfoCardPanel("Hàng đợi Nexora AI và lập chỉ mục tài liệu");
    private final DataTablePanel<AiJobStore.Job> jobs = new DataTablePanel<>(
            new String[]{"ID", "Loại", "Trạng thái", "Người dùng", "Đối tượng", "Lần gọi", "Xử lý (ms)", "Lỗi",
                    "Tạo lúc"},
            job -> new Object[]{job.id(), kindLabel(job.kind()), statusLabel(job.status()),
                    job.userName() == null ? (job.userId() == null ? "--" : "#" + job.userId()) : job.userName(),
                    job.targetType() == null ? (job.conversationId() == null ? "--" : "Hội thoại #" + job.conversationId())
                            : targetLabel(job.targetType()) + (job.targetId() == null ? "" : " #" + job.targetId()),
                    job.attempts(), job.latencyMs() == null ? "--" : String.valueOf(job.latencyMs()),
                    job.errorMessage() == null ? "" : job.errorMessage(), ServerTheme.formatTime(job.createdAt())},
            job -> job.kind() + " " + job.status() + " " + job.userName() + " " + job.errorCode() + " " + job.errorMessage(),
            "Tìm theo loại, trạng thái, người dùng, lỗi...");
    private final DataTablePanel<AiGateway.ErrorEntry> errors = new DataTablePanel<>(
            new String[]{"Thời gian", "Workflow", "Mã lỗi", "Nội dung", "Correlation ID"},
            entry -> new Object[]{ServerTheme.formatTime(entry.at()), entry.target(), entry.code(), entry.message(),
                    entry.correlationId()},
            entry -> entry.target() + " " + entry.code() + " " + entry.message() + " " + entry.correlationId(),
            "Tìm lỗi...");
    private final DataTablePanel<AiJobStore.UserUsage> usage = new DataTablePanel<>(
            new String[]{"Người dùng", "Yêu cầu (30 ngày)", "Thành công", "Lỗi", "Đã hủy", "Xử lý TB (ms)"},
            row -> new Object[]{row.userName() + " (#" + row.userId() + ")", row.requests(), row.succeeded(),
                    row.failed(), row.cancelled(), row.averageLatencyMs()},
            row -> row.userName() + " " + row.userId(),
            "Tìm người dùng...");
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
        overview.setNote("Chỉ số liệu đo được: yêu cầu đọc từ ai_jobs, chỉ mục từ ai_document_index, nội dung học tập "
                + "từ các bảng V14, hàng đợi từ lần chạy Server hiện tại. Nội dung câu hỏi/câu trả lời không hiển thị ở đây.");
        usage.setEmptyText("Chưa có người dùng nào gửi yêu cầu AI trong 30 ngày (hoặc database chưa chạy V13).");
        usage.setColumnWidths(260, 130, 110, 90, 90, 120);
        jobs.addFilter("Mọi loại", "Hỏi đáp", job -> AiJobStore.KIND_CHAT.equals(job.kind()));
        jobs.addFilter("Mọi loại", "Lập chỉ mục", job -> AiJobStore.KIND_INDEX.equals(job.kind())
                || AiJobStore.KIND_REMOVE_INDEX.equals(job.kind()));
        jobs.addFilter("Mọi loại", "Học tập", job -> AiJobStore.KIND_SUMMARY.equals(job.kind())
                || AiJobStore.KIND_QUIZ.equals(job.kind()) || AiJobStore.KIND_FLASHCARD.equals(job.kind())
                || AiJobStore.KIND_RECOMMEND.equals(job.kind()));
        jobs.addFilter("Mọi loại", "Quản trị (kiểm duyệt, bảo mật)", job -> AiJobStore.KIND_MODERATION.equals(job.kind())
                || AiJobStore.KIND_SECURITY.equals(job.kind()));
        jobs.addFilter("Mọi trạng thái", "Đang chờ/chạy", job -> !job.finished());
        jobs.addFilter("Mọi trạng thái", "Thất bại", job -> "FAILED".equals(job.status()));
        jobs.setEmptyText("Chưa có yêu cầu nào trong bảng ai_jobs (hoặc database chưa chạy V13).");
        jobs.setColumnWidths(60, 110, 110, 130, 150, 70, 90, 420, 150);
        errors.setEmptyText("Không có lỗi workflow nào kể từ khi Server khởi động.");
        errors.setColumnWidths(150, 90, 120, 620, 280);
        gateway.setNote("Số liệu hàng đợi tính từ lần khởi động Server hiện tại; trạng thái chỉ mục đọc từ ai_document_index.");

        JPanel overviewPage = new JPanel(new BorderLayout());
        overviewPage.setBackground(ServerTheme.BACKGROUND);
        overviewPage.add(overview, BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Tổng quan", overviewPage);
        JPanel gatewayPage = new JPanel(new BorderLayout(0, 10));
        gatewayPage.setBackground(ServerTheme.BACKGROUND);
        gatewayPage.add(gateway, BorderLayout.NORTH);
        gatewayPage.add(errors, BorderLayout.CENTER);
        tabs.addTab("Hàng đợi & chỉ mục", gatewayPage);
        tabs.addTab("Yêu cầu AI", requests);
        tabs.addTab("Lịch sử xử lý", jobs);
        tabs.addTab("Theo người dùng", usage);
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
    public InfoCardPanel gateway() { return gateway; }
    public DataTablePanel<AiJobStore.Job> jobs() { return jobs; }
    public DataTablePanel<AiGateway.ErrorEntry> errors() { return errors; }
    public DataTablePanel<AiJobStore.UserUsage> usage() { return usage; }

    public static String kindLabel(String kind) {
        return switch (kind == null ? "" : kind) {
            case AiJobStore.KIND_CHAT -> "Hỏi đáp";
            case AiJobStore.KIND_INDEX -> "Lập chỉ mục";
            case AiJobStore.KIND_REMOVE_INDEX -> "Gỡ chỉ mục";
            case AiJobStore.KIND_SUMMARY -> "Tóm tắt";
            case AiJobStore.KIND_QUIZ -> "Tạo trắc nghiệm";
            case AiJobStore.KIND_FLASHCARD -> "Tạo thẻ ghi nhớ";
            case AiJobStore.KIND_RECOMMEND -> "Gợi ý tài liệu";
            case AiJobStore.KIND_MODERATION -> "Gợi ý kiểm duyệt";
            case AiJobStore.KIND_SECURITY -> "Phân tích bảo mật";
            default -> kind;
        };
    }

    static String statusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "QUEUED" -> "Đang chờ";
            case "RUNNING" -> "Đang xử lý";
            case "COMPLETED" -> "Hoàn tất";
            case "FAILED" -> "Thất bại";
            case "CANCELLED" -> "Đã hủy";
            default -> status;
        };
    }

    private static String targetLabel(String type) {
        return switch (type) {
            case "document" -> "Tài liệu";
            case "ai_attachment" -> "Tệp gửi AI";
            case "post_attachment" -> "Tệp bài viết";
            case "summary" -> "Bản tóm tắt";
            case "quiz" -> "Đề trắc nghiệm";
            case "flashcard_deck" -> "Bộ thẻ";
            case "recommendation" -> "Gợi ý";
            case "report" -> "Báo cáo vi phạm";
            case "security_report" -> "Báo cáo bảo mật";
            default -> type;
        };
    }
}
