package com.studyconnect.common.dto;

public class CallDecisionDTO {
    private String callId;
    public CallDecisionDTO() {


    }
    public CallDecisionDTO(String callId) {
        this.callId = callId;
    }

    public String getCallId() {
        return callId;
    }

    public void setCallId(String callId) {
        this.callId = callId;
    }
}
