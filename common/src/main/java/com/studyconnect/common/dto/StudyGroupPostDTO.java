package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class StudyGroupPostDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private long studyGroupId;
    private long parentId;
    private long authorId;
    private String authorName;
    private String authorAvatarUrl;
    private String content;
    private long createdAt;
    private int replyCount;
    private boolean canDelete;
    private List<StudyGroupPostDTO> replies = new ArrayList<>();

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public long getParentId() { return parentId; }
    public void setParentId(long parentId) { this.parentId = parentId; }
    public long getAuthorId() { return authorId; }
    public void setAuthorId(long authorId) { this.authorId = authorId; }
    public String getAuthorName() { return authorName; }
    public void setAuthorName(String authorName) { this.authorName = authorName; }
    public String getAuthorAvatarUrl() { return authorAvatarUrl; }
    public void setAuthorAvatarUrl(String authorAvatarUrl) { this.authorAvatarUrl = authorAvatarUrl; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public int getReplyCount() { return replyCount; }
    public void setReplyCount(int replyCount) { this.replyCount = replyCount; }
    public boolean isCanDelete() { return canDelete; }
    public void setCanDelete(boolean canDelete) { this.canDelete = canDelete; }
    public List<StudyGroupPostDTO> getReplies() { return replies == null ? List.of() : replies; }
    public void setReplies(List<StudyGroupPostDTO> replies) {
        this.replies = replies == null ? new ArrayList<>() : new ArrayList<>(replies);
    }
}
