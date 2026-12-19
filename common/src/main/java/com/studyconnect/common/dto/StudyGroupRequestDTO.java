package com.studyconnect.common.dto;

import java.io.Serializable;


public class StudyGroupRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String KIND_REQUEST = "REQUEST";
    public static final String KIND_INVITE = "INVITE";

    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String CANCELLED = "CANCELLED";

    private long id;
    private long studyGroupId;
    private String groupName;
    private String subject;
    private long userId;
    private String userName;
    private String userAvatarUrl;
    private String kind;
    private String status;
    private String message;
    private long createdBy;
    private String createdByName;
    private long createdAt;
    private long decidedBy;
    private long decidedAt;

    public boolean isInvite() {
        return KIND_INVITE.equals(kind);
    }

    public boolean isPending() {
        return PENDING.equals(status);
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getUserAvatarUrl() { return userAvatarUrl; }
    public void setUserAvatarUrl(String userAvatarUrl) { this.userAvatarUrl = userAvatarUrl; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public long getCreatedBy() { return createdBy; }
    public void setCreatedBy(long createdBy) { this.createdBy = createdBy; }
    public String getCreatedByName() { return createdByName; }
    public void setCreatedByName(String createdByName) { this.createdByName = createdByName; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getDecidedBy() { return decidedBy; }
    public void setDecidedBy(long decidedBy) { this.decidedBy = decidedBy; }
    public long getDecidedAt() { return decidedAt; }
    public void setDecidedAt(long decidedAt) { this.decidedAt = decidedAt; }
}
