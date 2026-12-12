package com.studyconnect.common.dto;

import java.io.Serializable;

public class FollowDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long followerId;
    private long followingId;
    private boolean following;
    private int followerCount;
    private int followingCount;
    private long updatedAt;

    public FollowDTO() {
    }

    public FollowDTO(long followerId, long followingId, boolean following,
                     int followerCount, int followingCount, long updatedAt) {
        this.followerId = followerId;
        this.followingId = followingId;
        this.following = following;
        this.followerCount = followerCount;
        this.followingCount = followingCount;
        this.updatedAt = updatedAt;
    }

    public long getFollowerId() { return followerId; }
    public void setFollowerId(long followerId) { this.followerId = followerId; }
    public long getFollowingId() { return followingId; }
    public void setFollowingId(long followingId) { this.followingId = followingId; }
    public boolean isFollowing() { return following; }
    public void setFollowing(boolean following) { this.following = following; }
    /** Số người theo dõi của followingId sau thao tác. */
    public int getFollowerCount() { return followerCount; }
    public void setFollowerCount(int followerCount) { this.followerCount = followerCount; }
    /** Số người mà followerId đang theo dõi sau thao tác. */
    public int getFollowingCount() { return followingCount; }
    public void setFollowingCount(int followingCount) { this.followingCount = followingCount; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
}
