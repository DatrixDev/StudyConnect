package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class GroupChangeEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String CREATED = "CREATED";
    public static final String RENAMED = "RENAMED";
    public static final String MEMBERS_ADDED = "MEMBERS_ADDED";
    public static final String MEMBER_REMOVED = "MEMBER_REMOVED";
    public static final String MEMBER_LEFT = "MEMBER_LEFT";
    public static final String OWNER_CHANGED = "OWNER_CHANGED";
    public static final String ROLE_CHANGED = "ROLE_CHANGED";
    public static final String DISBANDED = "DISBANDED";

    private long groupId;
    private String change;
    private long actorId;
    private String actorName;
    private List<Long> targetUserIds = new ArrayList<>();
    private String groupName;
    private long ownerId;
    private int memberCount;
    private MessageDTO systemMessage;
    private long timestamp;

    public GroupChangeEventDTO() {
    }

    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public String getChange() { return change; }
    public void setChange(String change) { this.change = change; }
    public long getActorId() { return actorId; }
    public void setActorId(long actorId) { this.actorId = actorId; }
    public String getActorName() { return actorName; }
    public void setActorName(String actorName) { this.actorName = actorName; }
    public List<Long> getTargetUserIds() { return targetUserIds == null ? List.of() : targetUserIds; }
    public void setTargetUserIds(List<Long> ids) {
        this.targetUserIds = ids == null ? new ArrayList<>() : new ArrayList<>(ids);
    }
    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
    public long getOwnerId() { return ownerId; }
    public void setOwnerId(long ownerId) { this.ownerId = ownerId; }
    public int getMemberCount() { return memberCount; }
    public void setMemberCount(int memberCount) { this.memberCount = memberCount; }
    public MessageDTO getSystemMessage() { return systemMessage; }
    public void setSystemMessage(MessageDTO systemMessage) { this.systemMessage = systemMessage; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
