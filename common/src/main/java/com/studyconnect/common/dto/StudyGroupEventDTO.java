package com.studyconnect.common.dto;

import java.io.Serializable;


public class StudyGroupEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String CREATED = "CREATED";
    public static final String UPDATED = "UPDATED";
    public static final String MEMBERS_CHANGED = "MEMBERS_CHANGED";
    public static final String REQUESTS_CHANGED = "REQUESTS_CHANGED";
    public static final String POSTS_CHANGED = "POSTS_CHANGED";
    public static final String DOCUMENTS_CHANGED = "DOCUMENTS_CHANGED";

    private long studyGroupId;
    private long chatGroupId;
    private String change;
    private long actorId;
    private long timestamp;

    public StudyGroupEventDTO() {
    }

    public StudyGroupEventDTO(long studyGroupId, long chatGroupId, String change, long actorId) {
        this.studyGroupId = studyGroupId;
        this.chatGroupId = chatGroupId;
        this.change = change;
        this.actorId = actorId;
        this.timestamp = System.currentTimeMillis();
    }

    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public long getChatGroupId() { return chatGroupId; }
    public void setChatGroupId(long chatGroupId) { this.chatGroupId = chatGroupId; }
    public String getChange() { return change; }
    public void setChange(String change) { this.change = change; }
    public long getActorId() { return actorId; }
    public void setActorId(long actorId) { this.actorId = actorId; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
