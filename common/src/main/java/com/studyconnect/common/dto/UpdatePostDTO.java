package com.studyconnect.common.dto;

import java.io.Serializable;

public class UpdatePostDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long postId;
    private String title;
    private String content;
    private String subject;

    public UpdatePostDTO() {
    }

    public UpdatePostDTO(long postId, String title, String content, String subject) {
        this.postId = postId;
        this.title = title;
        this.content = content;
        this.subject = subject;
    }

    public long getPostId() { return postId; }
    public void setPostId(long postId) { this.postId = postId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
}
