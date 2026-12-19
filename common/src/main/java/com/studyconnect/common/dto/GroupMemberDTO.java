package com.studyconnect.common.dto;

import java.io.Serializable;


public class GroupMemberDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String OWNER = "OWNER";
    public static final String ADMIN = "ADMIN";
    public static final String MEMBER = "MEMBER";

    private long userId;
    private String username;
    private String fullName;
    private String avatarUrl;
    private String role;
    private long joinedAt;
    private boolean online;
    private long visibleFromMessageId;
    private long lastDeliveredMessageId;
    private long lastReadMessageId;

    public GroupMemberDTO() {
    }

    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public boolean isOwner() { return OWNER.equals(role); }
    public boolean isManager() { return OWNER.equals(role) || ADMIN.equals(role); }
    public long getJoinedAt() { return joinedAt; }
    public void setJoinedAt(long joinedAt) { this.joinedAt = joinedAt; }
    public boolean isOnline() { return online; }
    public void setOnline(boolean online) { this.online = online; }
    public long getVisibleFromMessageId() { return visibleFromMessageId; }
    public void setVisibleFromMessageId(long value) { this.visibleFromMessageId = value; }
    public long getLastDeliveredMessageId() { return lastDeliveredMessageId; }
    public void setLastDeliveredMessageId(long value) { this.lastDeliveredMessageId = value; }
    public long getLastReadMessageId() { return lastReadMessageId; }
    public void setLastReadMessageId(long value) { this.lastReadMessageId = value; }

    public String displayName() {
        if (fullName != null && !fullName.isBlank()) return fullName.trim();
        if (username != null && !username.isBlank()) return username;
        return "Người dùng #" + userId;
    }
}
