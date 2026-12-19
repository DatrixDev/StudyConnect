package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.List;

/**
 * Cuộc hội thoại Nexora AI. Danh sách (AI_CONVERSATION_LIST) không kèm tin nhắn;
 * AI_CONVERSATION_GET trả thêm {@link #getMessages()}.
 */
public class AiConversationDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private String title;
    private int messageCount;
    private String lastPreview;
    /** Tài liệu gắn với cuộc hội thoại (hỏi AI về một tài liệu), hoặc null. */
    private String contextType;
    private Long contextId;
    private String contextName;
    private long createdAt;
    private long updatedAt;
    private List<AiMessageDTO> messages;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public int getMessageCount() { return messageCount; }
    public void setMessageCount(int messageCount) { this.messageCount = messageCount; }
    public String getLastPreview() { return lastPreview; }
    public void setLastPreview(String lastPreview) { this.lastPreview = lastPreview; }
    public String getContextType() { return contextType; }
    public void setContextType(String contextType) { this.contextType = contextType; }
    public Long getContextId() { return contextId; }
    public void setContextId(Long contextId) { this.contextId = contextId; }
    public String getContextName() { return contextName; }
    public void setContextName(String contextName) { this.contextName = contextName; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public List<AiMessageDTO> getMessages() { return messages; }
    public void setMessages(List<AiMessageDTO> messages) { this.messages = messages; }
}
