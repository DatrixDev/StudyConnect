package com.studyconnect.common.dto;

import java.io.Serializable;

/**
 * Dữ liệu event khi bài viết hoặc bình luận không còn hiển thị
 * (tác giả xóa hoặc quản trị viên ẩn).
 */
public class ContentRemovedEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long postId;
    private Long commentId;
    private int commentCount;
    private String reason;
    private long timestamp;

    public ContentRemovedEventDTO() {
    }

    public ContentRemovedEventDTO(long postId, Long commentId, int commentCount, String reason, long timestamp) {
        this.postId = postId;
        this.commentId = commentId;
        this.commentCount = commentCount;
        this.reason = reason;
        this.timestamp = timestamp;
    }

    public long getPostId() { return postId; }
    public void setPostId(long postId) { this.postId = postId; }
    public Long getCommentId() { return commentId; }
    public void setCommentId(Long commentId) { this.commentId = commentId; }
    public int getCommentCount() { return commentCount; }
    public void setCommentCount(int commentCount) { this.commentCount = commentCount; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
