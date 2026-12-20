package com.studyconnect.common.dto;

import java.io.Serializable;

/**
 * Dữ liệu sự kiện LEARNING_UPDATED và kết quả các lệnh tạo nội dung học tập: Server đã nhận yêu cầu (QUEUED), đang
 * xử lý (RUNNING) hoặc đã xong (COMPLETED/FAILED/CANCELLED). Client tải lại bản ghi theo {@link #kind} và {@link #id}.
 */
public class LearningEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String kind;
    private long id;
    private Long jobId;
    private String status;
    private String message;

    public LearningEventDTO() {
    }

    public LearningEventDTO(String kind, long id, Long jobId, String status, String message) {
        this.kind = kind;
        this.id = id;
        this.jobId = jobId;
        this.status = status;
        this.message = message;
    }

    public boolean finished() {
        return AiJobEventDTO.COMPLETED.equals(status) || AiJobEventDTO.FAILED.equals(status)
                || AiJobEventDTO.CANCELLED.equals(status);
    }

    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
