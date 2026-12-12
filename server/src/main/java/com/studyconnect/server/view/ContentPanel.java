package com.studyconnect.server.view;

import com.studyconnect.server.model.dto.AdminCommentDTO;
import com.studyconnect.server.model.dto.AdminLikeDTO;
import com.studyconnect.server.model.dto.AdminPostDTO;

import javax.swing.*;
import java.awt.*;

/** Menu "Quản lý nội dung": bài viết, bình luận, lượt thích. */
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
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Bài viết", posts);
        tabs.addTab("Bình luận", comments);
        tabs.addTab("Lượt thích", likes);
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

    public DataTablePanel<AdminPostDTO> posts() { return posts; }
    public DataTablePanel<AdminCommentDTO> comments() { return comments; }
    public DataTablePanel<AdminLikeDTO> likes() { return likes; }
}
