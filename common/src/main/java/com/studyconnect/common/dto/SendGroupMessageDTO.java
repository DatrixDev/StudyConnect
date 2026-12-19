package com.studyconnect.common.dto;

import java.io.Serializable;


public class SendGroupMessageDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long groupId;
    private String clientMessageId;
    private String content;
    private long createdAt;

    public SendGroupMessageDTO() {
    }

    public SendGroupMessageDTO(long groupId, String clientMessageId, String content) {
        this.groupId = groupId;
        this.clientMessageId = clientMessageId;
        this.content = content;
        this.createdAt = System.currentTimeMillis();
    }

    public long getGroupId() { return groupId; }
    public void setGroupId(long groupId) { this.groupId = groupId; }
    public String getClientMessageId() { return clientMessageId; }
    public void setClientMessageId(String clientMessageId) { this.clientMessageId = clientMessageId; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
