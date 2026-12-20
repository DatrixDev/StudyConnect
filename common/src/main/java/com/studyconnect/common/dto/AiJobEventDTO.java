package com.studyconnect.common.dto;

import java.io.Serializable;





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

    private AiMessageDTO userMessage;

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
