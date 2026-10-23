package com.studyconnect.common.dto;

public class CallDTO {
    private static final long serialVersionUID = 1L;
    private String callId;
    private long callerId;
    private long calleeId;
    private String type;
    private String status;
    private long createdAt;

    public CallDTO() {

    }
    public CallDTO(
            String callId,
            long callerId,
            long calleeId,
            String type,
            String status,
            long createdAt
    ){
        this.callId = callId;
        this.callerId = callerId;
        this.calleeId = calleeId;
        this.type = type;
        this.status = status;
        this.createdAt = createdAt;
    }

    public String getCallId() {
        return callId;
    }

    public long getCallerId() {
        return callerId;
    }

    public long getCalleeId() {
        return calleeId;
    }

    public String getType() {
        return type;
    }

    public String getStatus() {
        return status;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCallId(String callId) {
        this.callId = callId;
    }

    public void setCallerId(long callerId) {
        this.callerId = callerId;
    }

    public void setCalleeId(long calleeId) {
        this.calleeId = calleeId;
    }

    public void setType(String type) {
        this.type = type;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

}
