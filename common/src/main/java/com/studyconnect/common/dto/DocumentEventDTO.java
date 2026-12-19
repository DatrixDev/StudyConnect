package com.studyconnect.common.dto;

import java.io.Serializable;


public class DocumentEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String CREATED = "CREATED";
    public static final String UPDATED = "UPDATED";
    public static final String DELETED = "DELETED";

    private long documentId;
    private long studyGroupId;
    private String change;
    private long actorId;
    private long timestamp;

    public DocumentEventDTO() {
    }

    public DocumentEventDTO(long documentId, long studyGroupId, String change, long actorId) {
        this.documentId = documentId;
        this.studyGroupId = studyGroupId;
        this.change = change;
        this.actorId = actorId;
        this.timestamp = System.currentTimeMillis();
    }

    public long getDocumentId() { return documentId; }
    public void setDocumentId(long documentId) { this.documentId = documentId; }
    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public String getChange() { return change; }
    public void setChange(String change) { this.change = change; }
    public long getActorId() { return actorId; }
    public void setActorId(long actorId) { this.actorId = actorId; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
