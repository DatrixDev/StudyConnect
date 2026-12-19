package com.studyconnect.common.dto;

public class CallDTO {
    private static final long serialVersionUID = 1L;
    private String callId;
    private long callerId;
    private long calleeId;
    private String type;
    private String status;
    private long createdAt;
    private long answeredAt;
    private long endedAt;
    private String endReason;
    private String callerName;
    private String calleeName;
    private int audioPort;
    private int videoPort;
    /** Khóa mã hóa media (Base64) khi cả hai bên dùng Client hỗ trợ; {@code null} = không mã hóa. */
    private String mediaKey;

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


    public long getAnsweredAt() {
        return answeredAt;
    }

    public void setAnsweredAt(long answeredAt) {
        this.answeredAt = answeredAt;
    }

    public long getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(long endedAt) {
        this.endedAt = endedAt;
    }

    public String getEndReason() {
        return endReason;
    }

    public void setEndReason(String endReason) {
        this.endReason = endReason;
    }

    public String getCallerName() {
        return callerName;
    }

    public void setCallerName(String callerName) {
        this.callerName = callerName;
    }

    public String getCalleeName() {
        return calleeName;
    }

    public void setCalleeName(String calleeName) {
        this.calleeName = calleeName;
    }

    public int getAudioPort() {
        return audioPort;
    }

    public void setAudioPort(int audioPort) {
        this.audioPort = audioPort;
    }

    public int getVideoPort() {
        return videoPort;
    }

    public void setVideoPort(int videoPort) {
        this.videoPort = videoPort;
    }

    public String getMediaKey() {
        return mediaKey;
    }

    public void setMediaKey(String mediaKey) {
        this.mediaKey = mediaKey;
    }
}
