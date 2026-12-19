package com.studyconnect.common.dto;

import java.io.Serializable;


public class GetGroupMessagesDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long groupId;
    private Long beforeMessageId;
    private Long afterMessageId;
    private int limit;

    public GetGroupMessagesDTO() {
    }

    public GetGroupMessagesDTO(long groupId, Long beforeMessageId, Long afterMessageId, int limit) {
        this.groupId = groupId;
        this.beforeMessageId = beforeMessageId;
        this.afterMessageId = afterMessageId;
        this.limit = limit;
    }

    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public Long getBeforeMessageId() { return beforeMessageId; }
    public void setBeforeMessageId(Long beforeMessageId) { this.beforeMessageId = beforeMessageId; }
    public Long getAfterMessageId() { return afterMessageId; }
    public void setAfterMessageId(Long afterMessageId) { this.afterMessageId = afterMessageId; }
    public int getLimit() { return limit; }
    public void setLimit(int limit) { this.limit = limit; }
}
