package com.studyconnect.common.dto;

public class CallRequestDTO {
    private long calleeId;
    private String type;

    public CallRequestDTO() {

    }

    public CallRequestDTO(long calleeId, String type) {
        this.calleeId = calleeId;
        this.type = type;
    }

    public long getCalleeId() {
        return calleeId;
    }

    public void setCalleeId(long calleeId) {
        this.calleeId = calleeId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }
}
