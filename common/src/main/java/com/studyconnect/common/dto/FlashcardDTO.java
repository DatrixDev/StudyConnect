package com.studyconnect.common.dto;

import java.io.Serializable;

/** Một thẻ ghi nhớ kèm tiến độ ôn tập của chính người dùng (lịch ôn ngắt quãng do Server tính). */
public class FlashcardDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private long deckId;
    private int position;
    private String front;
    private String back;
    private String topic;
    private String difficulty;
    private Integer sourcePage;
    /** Số lần nhớ liên tiếp (0 = mới hoặc vừa quên). */
    private int streak;
    private int intervalDays;
    private Long dueAt;
    private String lastResult;
    private int reviewCount;
    private int lapseCount;
    private Long lastReviewedAt;

    public boolean isNew() {
        return reviewCount == 0;
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getDeckId() { return deckId; }
    public void setDeckId(long deckId) { this.deckId = deckId; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getFront() { return front; }
    public void setFront(String front) { this.front = front; }
    public String getBack() { return back; }
    public void setBack(String back) { this.back = back; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getDifficulty() { return difficulty; }
    public void setDifficulty(String difficulty) { this.difficulty = difficulty; }
    public Integer getSourcePage() { return sourcePage; }
    public void setSourcePage(Integer sourcePage) { this.sourcePage = sourcePage; }
    public int getStreak() { return streak; }
    public void setStreak(int streak) { this.streak = streak; }
    public int getIntervalDays() { return intervalDays; }
    public void setIntervalDays(int intervalDays) { this.intervalDays = intervalDays; }
    public Long getDueAt() { return dueAt; }
    public void setDueAt(Long dueAt) { this.dueAt = dueAt; }
    public String getLastResult() { return lastResult; }
    public void setLastResult(String lastResult) { this.lastResult = lastResult; }
    public int getReviewCount() { return reviewCount; }
    public void setReviewCount(int reviewCount) { this.reviewCount = reviewCount; }
    public int getLapseCount() { return lapseCount; }
    public void setLapseCount(int lapseCount) { this.lapseCount = lapseCount; }
    public Long getLastReviewedAt() { return lastReviewedAt; }
    public void setLastReviewedAt(Long lastReviewedAt) { this.lastReviewedAt = lastReviewedAt; }
}
