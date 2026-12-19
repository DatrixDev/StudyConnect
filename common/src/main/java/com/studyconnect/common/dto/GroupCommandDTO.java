package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class GroupCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long groupId;
    private long userId;
    private List<Long> userIds = new ArrayList<>();
    private String name;
    private String role;

    public GroupCommandDTO() {
    }

    public GroupCommandDTO(long groupId) {
        this.groupId = groupId;
    }

    public static GroupCommandDTO rename(long groupId, String name) {
        GroupCommandDTO command = new GroupCommandDTO(groupId);
        command.setName(name);
        return command;
    }

    public static GroupCommandDTO forUser(long groupId, long userId) {
        GroupCommandDTO command = new GroupCommandDTO(groupId);
        command.setUserId(userId);
        return command;
    }

    public static GroupCommandDTO setRole(long groupId, long userId, String role) {
        GroupCommandDTO command = forUser(groupId, userId);
        command.setRole(role);
        return command;
    }

    public static GroupCommandDTO forUsers(long groupId, List<Long> userIds) {
        GroupCommandDTO command = new GroupCommandDTO(groupId);
        command.setUserIds(userIds);
        return command;
    }

    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public List<Long> getUserIds() { return userIds == null ? List.of() : userIds; }
    public void setUserIds(List<Long> userIds) {
        this.userIds = userIds == null ? new ArrayList<>() : new ArrayList<>(userIds);
    }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
}
