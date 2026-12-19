package com.studyconnect.common.dto;

import java.io.Serializable;

/**
 * Kết quả AI_CHAT_SEND/AI_CHAT_RETRY (yêu cầu đã vào hàng đợi) và dữ liệu sự kiện AI_JOB_UPDATED
 * (yêu cầu bắt đầu chạy, hoàn tất, lỗi hoặc bị hủy).
 */
public class AiJobEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String QUEUED = "QUEUED";
    public static final String RUNNING = "RUNNING";
    public static final String COMPLETED = "COMPLETED";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    private long jobId;
    private String status;
    private AiConversationDTO conversation;
    /** Câu hỏi vừa gửi; chỉ có trong kết quả AI_CHAT_SEND. */
    private AiMessageDTO userMessage;
    /** Câu trả lời (đang chờ hoặc đã xong). */
    private AiMessageDTO message;

    public long getJobId() { return jobId; }
    public void setJobId(long jobId) { this.jobId = jobId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public AiConversationDTO getConversation() { return conversation; }
    public void setConversation(AiConversationDTO conversation) { this.conversation = conversation; }
    public AiMessageDTO getUserMessage() { return userMessage; }
    public void setUserMessage(AiMessageDTO userMessage) { this.userMessage = userMessage; }
    public AiMessageDTO getMessage() { return message; }
    public void setMessage(AiMessageDTO message) { this.message = message; }
}
