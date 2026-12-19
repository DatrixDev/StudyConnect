package com.studyconnect.common.dto;

import java.io.Serializable;


public class GroupReceiptDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long groupId;
    private long userId;
    private long lastDeliveredMessageId;
    private long lastReadMessageId;
    private long timestamp;

    public GroupReceiptDTO() {
    }

    public GroupReceiptDTO(long groupId, long userId, long lastDeliveredMessageId,
                           long lastReadMessageId, long timestamp) {
        this.groupId = groupId;
        this.userId = userId;
        this.lastDeliveredMessageId = lastDeliveredMessageId;
        this.lastReadMessageId = lastReadMessageId;
        this.timestamp = timestamp;
    }

    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }
    public long getLastDeliveredMessageId() { return lastDeliveredMessageId; }
    public void setLastDeliveredMessageId(long value) { this.lastDeliveredMessageId = value; }
    public long getLastReadMessageId() { return lastReadMessageId; }
    public void setLastReadMessageId(long value) { this.lastReadMessageId = value; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
