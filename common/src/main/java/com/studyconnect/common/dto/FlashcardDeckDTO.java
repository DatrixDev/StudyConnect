package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Bộ thẻ ghi nhớ của một người dùng; {@link #cards} chỉ có khi xem chi tiết. */
public class FlashcardDeckDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private String title;
    private String kind;
    private LearningSourceDTO source;
    private String topic;
    private String language;
    private String status;
    private int cardCount;
    private int dueCount;
    private int newCount;
    private int masteredCount;
    private String model;
    private String errorMessage;
    private Long jobId;
    private String jobStatus;
    private long createdAt;
    private long updatedAt;
    private List<FlashcardDTO> cards = new ArrayList<>();

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public LearningSourceDTO getSource() { return source; }
    public void setSource(LearningSourceDTO source) { this.source = source; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getCardCount() { return cardCount; }
    public void setCardCount(int cardCount) { this.cardCount = cardCount; }
    public int getDueCount() { return dueCount; }
    public void setDueCount(int dueCount) { this.dueCount = dueCount; }
    public int getNewCount() { return newCount; }
    public void setNewCount(int newCount) { this.newCount = newCount; }
    public int getMasteredCount() { return masteredCount; }
    public void setMasteredCount(int masteredCount) { this.masteredCount = masteredCount; }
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
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public List<FlashcardDTO> getCards() { return cards; }
    public void setCards(List<FlashcardDTO> cards) { this.cards = cards == null ? new ArrayList<>() : cards; }
}
