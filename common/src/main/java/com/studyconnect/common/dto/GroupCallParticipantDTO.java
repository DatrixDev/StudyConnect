package com.studyconnect.common.dto;

import java.io.Serializable;


public class GroupCallParticipantDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String INVITED = "INVITED";
    public static final String JOINED = "JOINED";
    public static final String DECLINED = "DECLINED";
    public static final String MISSED = "MISSED";
    public static final String LEFT = "LEFT";
    
    public static final String REMOVED = "REMOVED";

    private long userId;
    private String displayName;
    private String avatarUrl;
    private String state;
    private boolean micEnabled = true;
    private boolean cameraEnabled = true;
    private long joinedAt;
    private long leftAt;
    private long durationSeconds;
    private String leaveReason;

    public GroupCallParticipantDTO() {
    }

    public GroupCallParticipantDTO(long userId, String displayName, String state) {
        this.userId = userId;
        this.displayName = displayName;
        this.state = state;
    }

    public boolean isJoined() {
        return JOINED.equals(state);
    }

    public boolean isInvited() {
        return INVITED.equals(state);
    }

    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public boolean isMicEnabled() { return micEnabled; }
    public void setMicEnabled(boolean micEnabled) { this.micEnabled = micEnabled; }
    public boolean isCameraEnabled() { return cameraEnabled; }
    public void setCameraEnabled(boolean cameraEnabled) { this.cameraEnabled = cameraEnabled; }
    public long getJoinedAt() { return joinedAt; }
    public void setJoinedAt(long joinedAt) { this.joinedAt = joinedAt; }
    public long getLeftAt() { return leftAt; }
    public void setLeftAt(long leftAt) { this.leftAt = leftAt; }
    public long getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(long durationSeconds) { this.durationSeconds = durationSeconds; }
    public String getLeaveReason() { return leaveReason; }
    public void setLeaveReason(String leaveReason) { this.leaveReason = leaveReason; }
}
