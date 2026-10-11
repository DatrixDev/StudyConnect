package com.studyconnect.common.dto;

public class CallRequestDTO {
    private long calleeId;
    private String type;
    public CallRequestDTO() {}
    public CallRequestDTO(long calleeId, String type) { this.calleeId = calleeId; this.type = type; }
    public long getCalleeId() { return calleeId; }
    public String getType() { return type; }
    public void setCalleeId(long value) { calleeId = value; }
    public void setType(String value) { type = value; }
}
