package com.studyconnect.common.dto;

import java.io.Serializable;

/**
 * Bản tóm tắt tài liệu. {@link #pagesCovered}/{@link #pagesTotal} cho biết phần tài liệu đã thực sự được tóm tắt:
 * tài liệu quá dài thì {@link #truncated} = true và giao diện phải ghi rõ, không tuyên bố đã tóm tắt toàn bộ.
 */
public class AiSummaryDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String PENDING = "PENDING";
    public static final String READY = "READY";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    private long id;
    private LearningSourceDTO source;
    private String mode;
    private String language;
    private String status;
    private String content;
    private Integer pagesTotal;
    private Integer pagesCovered;
    private Integer sections;
    private Integer ocrPages;
    private boolean truncated;
    private String model;
    private String errorMessage;
    private Long jobId;
    private String jobStatus;
    private long createdAt;
    private Long completedAt;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public LearningSourceDTO getSource() { return source; }
    public void setSource(LearningSourceDTO source) { this.source = source; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public Integer getPagesTotal() { return pagesTotal; }
    public void setPagesTotal(Integer pagesTotal) { this.pagesTotal = pagesTotal; }
    public Integer getPagesCovered() { return pagesCovered; }
    public void setPagesCovered(Integer pagesCovered) { this.pagesCovered = pagesCovered; }
    public Integer getSections() { return sections; }
    public void setSections(Integer sections) { this.sections = sections; }
    public Integer getOcrPages() { return ocrPages; }
    public void setOcrPages(Integer ocrPages) { this.ocrPages = ocrPages; }
    public boolean isTruncated() { return truncated; }
    public void setTruncated(boolean truncated) { this.truncated = truncated; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public String getJobStatus() { return jobStatus; }
    public void setJobStatus(String jobStatus) { this.jobStatus = jobStatus; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public Long getCompletedAt() { return completedAt; }
    public void setCompletedAt(Long completedAt) { this.completedAt = completedAt; }
}
