package com.studyconnect.common.dto;

public class CallDTO {
    private String callId;
    private long callerId;
    private long calleeId;
    private String type;
    private String status;
    private long createdAt;
    public CallDTO() {}
    public CallDTO(String callId, long callerId, long calleeId, String type, String status, long createdAt) {
        this.callId = callId; this.callerId = callerId; this.calleeId = calleeId;
        this.type = type; this.status = status; this.createdAt = createdAt;
    }
    public String getCallId() { return callId; }
    public long getCallerId() { return callerId; }
    public long getCalleeId() { return calleeId; }
    public String getType() { return type; }
    public String getStatus() { return status; }
    public long getCreatedAt() { return createdAt; }
    public void setCallId(String v) { callId = v; }
    public void setCallerId(long v) { callerId = v; }
    public void setCalleeId(long v) { calleeId = v; }
    public void setType(String v) { type = v; }
    public void setStatus(String v) { status = v; }
    public void setCreatedAt(long v) { createdAt = v; }
}
