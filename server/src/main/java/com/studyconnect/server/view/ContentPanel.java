package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminCommentDTO;
import com.studyconnect.server.model.dto.AdminLikeDTO;
import com.studyconnect.server.model.dto.AdminPostDTO;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.StudyGroupDAO;

import javax.swing.*;
import java.awt.*;


public class ContentPanel extends JPanel {
    private final DataTablePanel<AdminPostDTO> posts = new DataTablePanel<>(
            new String[]{"ID", "Tiêu đề", "Tác giả", "Chủ đề", "Trạng thái", "Thích", "Bình luận", "Tệp",
                    "Tạo lúc", "Sửa lúc"},
            post -> new Object[]{post.id(), post.title(), post.authorName(), post.subject(),
                    statusText(post.status()), post.likeCount(), post.commentCount(), post.attachmentCount(),
                    ServerTheme.formatTime(post.createdAt()), ServerTheme.formatTime(post.updatedAt())},
            post -> post.title() + " " + post.content() + " " + post.authorName() + " " + post.subject(),
            "Tìm tiêu đề, nội dung, tác giả...");
    private final DataTablePanel<AdminCommentDTO> comments = new DataTablePanel<>(
            new String[]{"ID", "Nội dung", "Người viết", "Bài viết", "Trả lời", "Trạng thái", "Thời gian"},
            comment -> new Object[]{comment.id(), comment.content(), comment.authorName(),
                    "#" + comment.postId() + " " + comment.postTitle(),
                    comment.parentCommentId() == null ? "--" : "#" + comment.parentCommentId(),
                    statusText(comment.status()), ServerTheme.formatTime(comment.createdAt())},
            comment -> comment.content() + " " + comment.authorName() + " " + comment.postTitle(),
            "Tìm nội dung, người viết, bài viết...");
    private final DataTablePanel<AdminLikeDTO> likes = new DataTablePanel<>(
            new String[]{"Bài viết", "Tiêu đề", "Trạng thái bài", "User ID", "Người thích", "Thời gian"},
            like -> new Object[]{like.postId(), like.postTitle(), statusText(like.postStatus()), like.userId(),
                    like.username(), ServerTheme.formatTime(like.createdAt())},
            like -> like.postTitle() + " " + like.username(),
            "Tìm bài viết hoặc người thích...");

    private final DataTablePanel<StudyGroupDAO.AdminRow> studyGroups = new DataTablePanel<>(
            new String[]{"ID", "Tên nhóm", "Môn/Chủ đề", "Loại", "Hiển thị", "Tham gia", "Chủ nhóm", "Thành viên",
                    "Bài thảo luận", "Chờ duyệt", "Trạng thái", "Tạo lúc"},
            group -> new Object[]{group.id(), group.name(), group.subject(), groupTypeText(group.groupType()),
                    "PRIVATE".equals(group.visibility()) ? "Riêng tư" : "Công khai", joinPolicyText(group.joinPolicy()),
                    group.ownerName(), group.memberCount(), group.postCount(), group.pendingRequests(),
                    "ACTIVE".equals(group.status()) ? "Hoạt động" : "Đã giải tán", ServerTheme.formatTime(group.createdAt())},
            group -> group.name() + " " + group.subject() + " " + group.ownerName(),
            "Tìm tên nhóm, môn học, chủ nhóm...");
    private final DataTablePanel<StudyGroupDAO.AdminPostRow> studyPosts = new DataTablePanel<>(
            new String[]{"ID", "Nhóm", "Hiển thị nhóm", "Người viết", "Loại", "Độ dài", "Trạng thái", "Thời gian"},
            post -> new Object[]{post.id(), post.groupName(), "PRIVATE".equals(post.visibility()) ? "Riêng tư" : "Công khai",
                    post.authorName(), post.parentId() > 0 ? "Trả lời #" + post.parentId() : "Bài mới",
                    post.contentLength() + " ký tự", "ACTIVE".equals(post.status()) ? "Hiển thị" : "Đã xóa",
                    ServerTheme.formatTime(post.createdAt())},
            post -> post.groupName() + " " + post.authorName(),
            "Tìm nhóm hoặc người viết (không hiển thị nội dung)...");
    private final DataTablePanel<DocumentDAO.AdminDocumentRow> documents = new DataTablePanel<>(
            new String[]{"ID", "Tiêu đề", "Môn học", "Loại", "Dung lượng", "Người tải lên", "Chia sẻ", "Trạng thái",
                    "Lượt tải", "Báo cáo mở", "Tạo lúc"},
            doc -> new Object[]{doc.id(), doc.title(), doc.subject(), DocumentFormats.kindLabel(doc.fileKind()),
                    ServerTheme.formatBytes(doc.sizeBytes()), doc.uploaderName(), shareText(doc),
                    documentStatusText(doc.status()), doc.downloadCount(), doc.openReports(),
                    ServerTheme.formatTime(doc.createdAt())},
            doc -> doc.title() + " " + doc.subject() + " " + doc.uploaderName() + " " + doc.originalName(),
            "Tìm tiêu đề, môn học, người tải lên...");
    private final DataTablePanel<DocumentDAO.AdminReportRow> reports = new DataTablePanel<>(
            new String[]{"ID", "Tài liệu", "Trạng thái tài liệu", "Người báo cáo", "Lý do", "Mô tả", "Xử lý",
                    "Gửi lúc", "Đóng lúc"},
            report -> new Object[]{report.id(), "#" + report.documentId() + " " + report.documentTitle(),
                    documentStatusText(report.documentStatus()), report.reporterName(),
                    DocumentCommandDTO.reasonLabel(report.reason()), report.detail() == null ? "" : report.detail(),
                    reportStatusText(report.status()), ServerTheme.formatTime(report.createdAt()),
                    ServerTheme.formatTime(report.resolvedAt())},
            report -> report.documentTitle() + " " + report.reporterName() + " " + report.detail(),
            "Tìm tài liệu, người báo cáo...");

    public ContentPanel() {
        setLayout(new BorderLayout());
        setBackground(ServerTheme.BACKGROUND);
        for (String status : new String[]{"VISIBLE", "HIDDEN", "DELETED"}) {
            posts.addFilter("Mọi trạng thái", statusText(status), post -> status.equals(post.status()));
            comments.addFilter("Mọi trạng thái", statusText(status), comment -> status.equals(comment.status()));
        }
        posts.setColumnWidths(60, 260, 140, 120, 90, 60, 80, 50, 150, 150);
        comments.setColumnWidths(60, 320, 140, 220, 70, 90, 150);
        posts.setEmptyText("Chưa có bài viết nào trong database.");
        comments.setEmptyText("Chưa có bình luận nào.");
        likes.setEmptyText("Chưa có lượt thích nào.");
        for (String kind : DocumentFormats.kinds()) {
            documents.addFilter("Mọi loại", DocumentFormats.kindLabel(kind), doc -> kind.equals(doc.fileKind()));
        }
        for (String status : new String[]{"ACTIVE", "HIDDEN", "DELETED"}) {
            documents.addFilter("Mọi trạng thái", documentStatusText(status), doc -> status.equals(doc.status()));
        }
        documents.addFilter("Mọi báo cáo", "Có báo cáo đang mở", doc -> doc.openReports() > 0);
        for (String status : new String[]{"OPEN", "RESOLVED", "DISMISSED"}) {
            reports.addFilter("Mọi trạng thái", reportStatusText(status), report -> status.equals(report.status()));
        }
        studyGroups.addFilter("Mọi hiển thị", "Công khai", group -> "PUBLIC".equals(group.visibility()));
        studyGroups.addFilter("Mọi hiển thị", "Riêng tư", group -> "PRIVATE".equals(group.visibility()));
        studyGroups.setEmptyText("Chưa có nhóm học tập (hoặc chưa áp dụng migration V8).");
        studyPosts.setEmptyText("Chưa có bài thảo luận nhóm (hoặc chưa áp dụng migration V8).");
        documents.setEmptyText("Chưa có tài liệu (hoặc chưa áp dụng migration V9).");
        reports.setEmptyText("Chưa có báo cáo tài liệu.");
        documents.setColumnWidths(60, 240, 130, 90, 80, 140, 160, 90, 70, 80, 150);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Bài viết", posts);
        tabs.addTab("Bình luận", comments);
        tabs.addTab("Lượt thích", likes);
        tabs.addTab("Nhóm học tập", studyGroups);
        tabs.addTab("Thảo luận nhóm", studyPosts);
        tabs.addTab("Tài liệu", documents);
        tabs.addTab("Báo cáo tài liệu", reports);
        add(tabs, BorderLayout.CENTER);
    }

    public static String statusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "VISIBLE" -> "Hiển thị";
            case "HIDDEN" -> "Đã ẩn";
            case "DELETED" -> "Đã xóa";
            default -> status;
        };
    }

    public static String documentStatusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "ACTIVE" -> "Hiển thị";
            case "HIDDEN" -> "Bị ẩn";
            case "DELETED" -> "Đã xóa (mềm)";
            default -> status;
        };
    }

    public static String reportStatusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "OPEN" -> "Đang chờ";
            case "RESOLVED" -> "Đã xử lý";
            case "DISMISSED" -> "Bỏ qua";
            default -> status;
        };
    }

    public static String shareText(DocumentDAO.AdminDocumentRow doc) {
        return "STUDY_GROUP".equals(doc.visibility())
                ? "Nhóm: " + (doc.groupName() == null ? "#" + doc.studyGroupId() : doc.groupName()) : "Công khai";
    }

    private static String groupTypeText(String type) {
        if (type == null) return "--";
        return switch (type) {
            case "SUBJECT" -> "Môn học";
            case "CLASS" -> "Lớp học";
            case "TOPIC" -> "Chủ đề";
            default -> type;
        };
    }

    private static String joinPolicyText(String policy) {
        if (policy == null) return "--";
        return switch (policy) {
            case "OPEN" -> "Tự do";
            case "APPROVAL" -> "Cần duyệt";
            case "INVITE_ONLY" -> "Chỉ qua lời mời";
            default -> policy;
        };
    }

    public DataTablePanel<StudyGroupDAO.AdminRow> studyGroups() { return studyGroups; }
    public DataTablePanel<StudyGroupDAO.AdminPostRow> studyPosts() { return studyPosts; }
    public DataTablePanel<DocumentDAO.AdminDocumentRow> documents() { return documents; }
    public DataTablePanel<DocumentDAO.AdminReportRow> reports() { return reports; }
    public DataTablePanel<AdminPostDTO> posts() { return posts; }
    public DataTablePanel<AdminCommentDTO> comments() { return comments; }
    public DataTablePanel<AdminLikeDTO> likes() { return likes; }
}
