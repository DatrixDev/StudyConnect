package com.studyconnect.common.dto;

import java.io.Serializable;

public class UserProfileDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private UserDTO user;
    private String role;
    private long createdAt;
    private int postCount;
    private int followerCount;
    private int followingCount;
    private boolean followedByCurrentUser;

    public UserProfileDTO() {
    }

    public UserProfileDTO(UserDTO user, String role, long createdAt) {
        this.user = user;
        this.role = role;
        this.createdAt = createdAt;
    }

    public UserDTO getUser() { return user; }
    public void setUser(UserDTO user) { this.user = user; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public int getPostCount() { return postCount; }
    public void setPostCount(int postCount) { this.postCount = postCount; }
    public int getFollowerCount() { return followerCount; }
    public void setFollowerCount(int followerCount) { this.followerCount = followerCount; }
    public int getFollowingCount() { return followingCount; }
    public void setFollowingCount(int followingCount) { this.followingCount = followingCount; }
    public boolean isFollowedByCurrentUser() { return followedByCurrentUser; }
    public void setFollowedByCurrentUser(boolean followedByCurrentUser) { this.followedByCurrentUser = followedByCurrentUser; }
}
