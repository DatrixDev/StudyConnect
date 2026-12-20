package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Thống kê học tập của chính người dùng, tính bằng SQL trên dữ liệu đã lưu (không dùng AI). */
public class LearningStatsDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private int summaries;
    private int quizzes;
    private int quizAttempts;
    private Integer averagePercent;
    private Integer bestPercent;
    private int decks;
    private int cards;
    private int masteredCards;
    private int dueCards;
    private int reviewsLast7Days;
    private Integer accuracyLast7Days;
    private int activeDaysStreak;
    private List<Day> days = new ArrayList<>();

    /** Hoạt động một ngày (theo giờ của Server). */
    public static class Day implements Serializable {
        private static final long serialVersionUID = 1L;

        private String label;
        private long startMillis;
        private int reviews;
        private int remembered;
        private int quizAttempts;

        public Day() {
        }

        public Day(String label, long startMillis) {
            this.label = label;
            this.startMillis = startMillis;
        }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public long getStartMillis() { return startMillis; }
        public void setStartMillis(long startMillis) { this.startMillis = startMillis; }
        public int getReviews() { return reviews; }
        public void setReviews(int reviews) { this.reviews = reviews; }
        public int getRemembered() { return remembered; }
        public void setRemembered(int remembered) { this.remembered = remembered; }
        public int getQuizAttempts() { return quizAttempts; }
        public void setQuizAttempts(int quizAttempts) { this.quizAttempts = quizAttempts; }
    }

    public int getSummaries() { return summaries; }
    public void setSummaries(int summaries) { this.summaries = summaries; }
    public int getQuizzes() { return quizzes; }
    public void setQuizzes(int quizzes) { this.quizzes = quizzes; }
    public int getQuizAttempts() { return quizAttempts; }
    public void setQuizAttempts(int quizAttempts) { this.quizAttempts = quizAttempts; }
    public Integer getAveragePercent() { return averagePercent; }
    public void setAveragePercent(Integer averagePercent) { this.averagePercent = averagePercent; }
    public Integer getBestPercent() { return bestPercent; }
    public void setBestPercent(Integer bestPercent) { this.bestPercent = bestPercent; }
    public int getDecks() { return decks; }
    public void setDecks(int decks) { this.decks = decks; }
    public int getCards() { return cards; }
    public void setCards(int cards) { this.cards = cards; }
    public int getMasteredCards() { return masteredCards; }
    public void setMasteredCards(int masteredCards) { this.masteredCards = masteredCards; }
    public int getDueCards() { return dueCards; }
    public void setDueCards(int dueCards) { this.dueCards = dueCards; }
    public int getReviewsLast7Days() { return reviewsLast7Days; }
    public void setReviewsLast7Days(int reviewsLast7Days) { this.reviewsLast7Days = reviewsLast7Days; }
    public Integer getAccuracyLast7Days() { return accuracyLast7Days; }
    public void setAccuracyLast7Days(Integer accuracyLast7Days) { this.accuracyLast7Days = accuracyLast7Days; }
    public int getActiveDaysStreak() { return activeDaysStreak; }
    public void setActiveDaysStreak(int activeDaysStreak) { this.activeDaysStreak = activeDaysStreak; }
    public List<Day> getDays() { return days; }
    public void setDays(List<Day> days) { this.days = days == null ? new ArrayList<>() : days; }
}
