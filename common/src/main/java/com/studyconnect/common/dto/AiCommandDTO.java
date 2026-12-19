package com.studyconnect.common.dto;

import java.io.Serializable;

/**
 * Dữ liệu cho các action Nexora AI của protocol v3 (AI_STATUS, AI_CONVERSATION_*, AI_CHAT_*).
 * Mỗi action chỉ đọc các trường cần thiết; Server tự kiểm tra quyền với mọi mã được gửi lên.
 */
public class AiCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Tự chọn: có tài liệu phù hợp trong phạm vi được phép thì trả lời theo tài liệu, không thì trả lời thông thường. */
    public static final String MODE_AUTO = "AUTO";
    /** Hỏi đáp thông thường, không tra cứu tài liệu. */
    public static final String MODE_CHAT = "CHAT";
    /** Chỉ trả lời từ tài liệu; không tìm thấy thì báo không có thông tin. */
    public static final String MODE_DOCUMENTS = "DOCUMENTS";

    public static final String SOURCE_AI_ATTACHMENT = "ai_attachment";
    public static final String SOURCE_POST_ATTACHMENT = "post_attachment";
    public static final String SOURCE_DOCUMENT = "document";

    public static final int MAX_MESSAGE_LENGTH = 4000;
    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_PAGE_SIZE = 100;

    private Long conversationId;
    private Long messageId;
    private Long jobId;
    private String message;
    private Long attachmentId;
    private String sourceType;
    private String mode;
    private String title;
    private String query;
    private int offset;
    private int limit;

    public static boolean isMode(String value) {
        return MODE_AUTO.equals(value) || MODE_CHAT.equals(value) || MODE_DOCUMENTS.equals(value);
    }

    public static boolean isSourceType(String value) {
        return SOURCE_AI_ATTACHMENT.equals(value) || SOURCE_POST_ATTACHMENT.equals(value)
                || SOURCE_DOCUMENT.equals(value);
    }

    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
    public Long getMessageId() { return messageId; }
    public void setMessageId(Long messageId) { this.messageId = messageId; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Long getAttachmentId() { return attachmentId; }
    public void setAttachmentId(Long attachmentId) { this.attachmentId = attachmentId; }
    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public int getOffset() { return offset; }
    public void setOffset(int offset) { this.offset = offset; }
    public int getLimit() { return limit; }
    public void setLimit(int limit) { this.limit = limit; }
}
