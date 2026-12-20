package com.studyconnect.common.dto;

import java.io.Serializable;


public class LearningStatusDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private boolean summaryAvailable;
    private boolean quizAvailable;
    private boolean flashcardAvailable;
    private boolean semanticRecommendations;

    private String message;
    private int dailyLimit;
    private int usedToday;
    private int maxPending;

    public boolean isSummaryAvailable() { return summaryAvailable; }
    public void setSummaryAvailable(boolean summaryAvailable) { this.summaryAvailable = summaryAvailable; }
    public boolean isQuizAvailable() { return quizAvailable; }
    public void setQuizAvailable(boolean quizAvailable) { this.quizAvailable = quizAvailable; }
    public boolean isFlashcardAvailable() { return flashcardAvailable; }
    public void setFlashcardAvailable(boolean flashcardAvailable) { this.flashcardAvailable = flashcardAvailable; }
    public boolean isSemanticRecommendations() { return semanticRecommendations; }
    public void setSemanticRecommendations(boolean semanticRecommendations) { this.semanticRecommendations = semanticRecommendations; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public int getDailyLimit() { return dailyLimit; }
    public void setDailyLimit(int dailyLimit) { this.dailyLimit = dailyLimit; }
    public int getUsedToday() { return usedToday; }
    public void setUsedToday(int usedToday) { this.usedToday = usedToday; }
    public int getMaxPending() { return maxPending; }
    public void setMaxPending(int maxPending) { this.maxPending = maxPending; }
}
