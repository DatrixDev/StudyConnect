package com.studyconnect.common.dto;

import java.io.Serializable;


public class GroupCallCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long groupId;
    private String callId;
    private String type;
    private boolean micEnabled = true;
    private boolean cameraEnabled = true;
    private int limit;

    public GroupCallCommandDTO() {
    }

    public static GroupCallCommandDTO start(long groupId, String type) {
        GroupCallCommandDTO command = new GroupCallCommandDTO();
        command.groupId = groupId;
        command.type = type;
        return command;
    }

    public static GroupCallCommandDTO forCall(String callId) {
        GroupCallCommandDTO command = new GroupCallCommandDTO();
        command.callId = callId;
        return command;
    }

    public static GroupCallCommandDTO forGroup(long groupId) {
        GroupCallCommandDTO command = new GroupCallCommandDTO();
        command.groupId = groupId;
        return command;
    }

    public static GroupCallCommandDTO media(String callId, boolean micEnabled, boolean cameraEnabled) {
        GroupCallCommandDTO command = forCall(callId);
        command.micEnabled = micEnabled;
        command.cameraEnabled = cameraEnabled;
        return command;
    }

    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public String getCallId() { return callId; }
    public void setCallId(String callId) { this.callId = callId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public boolean isMicEnabled() { return micEnabled; }
    public void setMicEnabled(boolean micEnabled) { this.micEnabled = micEnabled; }
    public boolean isCameraEnabled() { return cameraEnabled; }
    public void setCameraEnabled(boolean cameraEnabled) { this.cameraEnabled = cameraEnabled; }
    public int getLimit() { return limit; }
    public void setLimit(int limit) { this.limit = limit; }
}
