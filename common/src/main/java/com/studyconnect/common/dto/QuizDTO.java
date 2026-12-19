package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Đề trắc nghiệm của một người dùng. Danh sách câu hỏi chỉ có khi xem chi tiết và không chứa đáp án. */
public class QuizDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private String title;
    private LearningSourceDTO source;
    private String topic;
    private String scope;
    private String difficulty;
    private String language;
    private int requestedCount;
    private int questionCount;
    private String status;
    private String model;
    private String errorMessage;
    private Long jobId;
    private String jobStatus;
    private long createdAt;
    private int attempts;
    private Integer bestPercent;
    private Integer lastPercent;
    /** Lần làm bài chưa nộp (để tiếp tục), nếu có. */
    private Long openAttemptId;
    private List<QuizQuestionDTO> questions = new ArrayList<>();

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public LearningSourceDTO getSource() { return source; }
    public void setSource(LearningSourceDTO source) { this.source = source; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getDifficulty() { return difficulty; }
    public void setDifficulty(String difficulty) { this.difficulty = difficulty; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public int getRequestedCount() { return requestedCount; }
    public void setRequestedCount(int requestedCount) { this.requestedCount = requestedCount; }
    public int getQuestionCount() { return questionCount; }
    public void setQuestionCount(int questionCount) { this.questionCount = questionCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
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
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public Integer getBestPercent() { return bestPercent; }
    public void setBestPercent(Integer bestPercent) { this.bestPercent = bestPercent; }
    public Integer getLastPercent() { return lastPercent; }
    public void setLastPercent(Integer lastPercent) { this.lastPercent = lastPercent; }
    public Long getOpenAttemptId() { return openAttemptId; }
    public void setOpenAttemptId(Long openAttemptId) { this.openAttemptId = openAttemptId; }
    public List<QuizQuestionDTO> getQuestions() { return questions; }
    public void setQuestions(List<QuizQuestionDTO> questions) { this.questions = questions == null ? new ArrayList<>() : questions; }
}
