package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class GroupCallDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String ACTIVE = "ACTIVE";
    public static final String ENDED = "ENDED";

    public static final String CHANGE_STARTED = "STARTED";
    public static final String CHANGE_JOINED = "JOINED";
    public static final String CHANGE_LEFT = "LEFT";
    public static final String CHANGE_DECLINED = "DECLINED";
    public static final String CHANGE_MISSED = "MISSED";
    public static final String CHANGE_REMOVED = "REMOVED";
    public static final String CHANGE_MEDIA = "MEDIA";
    public static final String CHANGE_ENDED = "ENDED";

    private String callId;
    private long groupId;
    private String groupName;
    private String type;
    private String status;
    private long startedBy;
    private String startedByName;
    private long startedAt;
    private long endedAt;
    private String endReason;
    private int maxParticipants;
    private int peakParticipants;
    private List<GroupCallParticipantDTO> participants = new ArrayList<>();
    private int audioPort;
    private int videoPort;
    private long mediaToken;
    /** Khóa mã hóa media (Base64), chỉ gửi riêng cho người vừa bắt đầu/tham gia; {@code null} = không mã hóa. */
    private String mediaKey;
    private String change;
    private long changedUserId;

    public boolean isActive() {
        return ACTIVE.equals(status);
    }

    public boolean isVideo() {
        return "VIDEO".equalsIgnoreCase(type);
    }

    public int joinedCount() {
        int count = 0;
        for (GroupCallParticipantDTO participant : participants) if (participant.isJoined()) count++;
        return count;
    }

    public GroupCallParticipantDTO participant(long userId) {
        for (GroupCallParticipantDTO participant : participants) {
            if (participant.getUserId() == userId) return participant;
        }
        return null;
    }

    public String getCallId() { return callId; }
    public void setCallId(String callId) { this.callId = callId; }
    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getStartedBy() { return startedBy; }
    public void setStartedBy(long startedBy) { this.startedBy = startedBy; }
    public String getStartedByName() { return startedByName; }
    public void setStartedByName(String startedByName) { this.startedByName = startedByName; }
    public long getStartedAt() { return startedAt; }
    public void setStartedAt(long startedAt) { this.startedAt = startedAt; }
    public long getEndedAt() { return endedAt; }
    public void setEndedAt(long endedAt) { this.endedAt = endedAt; }
    public String getEndReason() { return endReason; }
    public void setEndReason(String endReason) { this.endReason = endReason; }
    public int getMaxParticipants() { return maxParticipants; }
    public void setMaxParticipants(int maxParticipants) { this.maxParticipants = maxParticipants; }
    public int getPeakParticipants() { return peakParticipants; }
    public void setPeakParticipants(int peakParticipants) { this.peakParticipants = peakParticipants; }
    public List<GroupCallParticipantDTO> getParticipants() { return participants; }
    public void setParticipants(List<GroupCallParticipantDTO> participants) {
        this.participants = participants == null ? new ArrayList<>() : participants;
    }
    public int getAudioPort() { return audioPort; }
    public void setAudioPort(int audioPort) { this.audioPort = audioPort; }
    public int getVideoPort() { return videoPort; }
    public void setVideoPort(int videoPort) { this.videoPort = videoPort; }
    public long getMediaToken() { return mediaToken; }
    public void setMediaToken(long mediaToken) { this.mediaToken = mediaToken; }
    public String getMediaKey() { return mediaKey; }
    public void setMediaKey(String mediaKey) { this.mediaKey = mediaKey; }
    public String getChange() { return change; }
    public void setChange(String change) { this.change = change; }
    public long getChangedUserId() { return changedUserId; }
    public void setChangedUserId(long changedUserId) { this.changedUserId = changedUserId; }
}
