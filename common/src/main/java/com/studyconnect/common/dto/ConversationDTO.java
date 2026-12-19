package com.studyconnect.common.dto;

import java.io.Serializable;


public class ConversationDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String TYPE_DIRECT = "DIRECT";
    public static final String TYPE_GROUP = "GROUP";

    private long otherUserId;
    private String otherUsername;
    private String otherUserName;
    private String otherUserAvatarUrl;
    private boolean online;
    private MessageDTO lastMessage;
    private int unreadCount;

    private String type;
    private long groupId;
    private String groupName;
    private int memberCount;
    private String myRole;
    private long ownerId;
    private long studyGroupId;
    private long createdAt;
    private String activeCallId;
    private String activeCallType;
    private int activeCallParticipants;

    public ConversationDTO() {
    }

    public long getOtherUserId() { return otherUserId; }
    public void setOtherUserId(long otherUserId) { this.otherUserId = otherUserId; }
    public String getOtherUsername() { return otherUsername; }
    public void setOtherUsername(String otherUsername) { this.otherUsername = otherUsername; }
    public String getOtherUserName() { return otherUserName; }
    public void setOtherUserName(String otherUserName) { this.otherUserName = otherUserName; }
    public String getOtherUserAvatarUrl() { return otherUserAvatarUrl; }
    public void setOtherUserAvatarUrl(String otherUserAvatarUrl) { this.otherUserAvatarUrl = otherUserAvatarUrl; }
    public boolean isOnline() { return online; }
    public void setOnline(boolean online) { this.online = online; }
    public MessageDTO getLastMessage() { return lastMessage; }
    public void setLastMessage(MessageDTO lastMessage) { this.lastMessage = lastMessage; }
    public int getUnreadCount() { return unreadCount; }
    public void setUnreadCount(int unreadCount) { this.unreadCount = unreadCount; }

    public String getType() { return isGroup() ? TYPE_GROUP : TYPE_DIRECT; }
    public void setType(String type) { this.type = type; }
    public boolean isGroup() { return TYPE_GROUP.equals(type) || groupId > 0; }
    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
    public int getMemberCount() { return memberCount; }
    public void setMemberCount(int memberCount) { this.memberCount = memberCount; }
    public String getMyRole() { return myRole; }
    public void setMyRole(String myRole) { this.myRole = myRole; }
    public long getOwnerId() { return ownerId; }
    public void setOwnerId(long ownerId) { this.ownerId = ownerId; }
    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public String getActiveCallId() { return activeCallId; }
    public void setActiveCallId(String activeCallId) { this.activeCallId = activeCallId; }
    public String getActiveCallType() { return activeCallType; }
    public void setActiveCallType(String activeCallType) { this.activeCallType = activeCallType; }
    public int getActiveCallParticipants() { return activeCallParticipants; }
    public void setActiveCallParticipants(int value) { this.activeCallParticipants = value; }


    public String conversationKey() {
        return isGroup() ? groupKey(groupId) : directKey(otherUserId);
    }

    public static String directKey(long userId) {
        return "U:" + userId;
    }

    public static String groupKey(long groupId) {
        return "G:" + groupId;
    }
}
