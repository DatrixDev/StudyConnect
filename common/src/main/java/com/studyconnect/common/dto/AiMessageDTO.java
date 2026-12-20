package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Một tin nhắn trong cuộc hội thoại Nexora AI. */
public class AiMessageDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ASSISTANT = "ASSISTANT";

    public static final String PENDING = "PENDING";
    public static final String COMPLETED = "COMPLETED";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    /** Trả lời thông thường, không dùng tài liệu. */
    public static final String ANALYSIS_CHAT = "CHAT";
    /** Trả lời dựa trên đoạn tài liệu tìm được. */
    public static final String ANALYSIS_RAG = "RAG";
    /** Ảnh được đọc chữ bằng OCR; model KHÔNG nhìn thấy hình. */
    public static final String ANALYSIS_OCR = "OCR";
    /** Model có Vision đã nhận ảnh. */
    public static final String ANALYSIS_VISION = "VISION";
    /** Đọc nội dung tệp đính kèm (không phải ảnh). */
    public static final String ANALYSIS_FILE = "FILE";

    private long id;
    private long conversationId;
    private String role;
    private String content;
    private String status;
    private Long jobId;
    private String analysis;
    private String model;
    private List<AiSourceDTO> sources = new ArrayList<>();
    private String attachmentName;
    private String errorMessage;
    private long createdAt;
    private Long completedAt;
    private Long latencyMs;

    public boolean isUser() {
        return ROLE_USER.equals(role);
    }

    public boolean isPending() {
        return PENDING.equals(status);
    }

    public static boolean isFinished(String status) {
        return COMPLETED.equals(status) || FAILED.equals(status) || CANCELLED.equals(status);
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getConversationId() { return conversationId; }
    public void setConversationId(long conversationId) { this.conversationId = conversationId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public String getAnalysis() { return analysis; }
    public void setAnalysis(String analysis) { this.analysis = analysis; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public List<AiSourceDTO> getSources() { return sources == null ? List.of() : sources; }
    public void setSources(List<AiSourceDTO> sources) { this.sources = sources == null ? new ArrayList<>() : sources; }
    public String getAttachmentName() { return attachmentName; }
    public void setAttachmentName(String attachmentName) { this.attachmentName = attachmentName; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public Long getCompletedAt() { return completedAt; }
    public void setCompletedAt(Long completedAt) { this.completedAt = completedAt; }
    public Long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Long latencyMs) { this.latencyMs = latencyMs; }
}
