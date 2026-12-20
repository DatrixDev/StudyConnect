package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Một lần làm bài. Điểm do Server chấm; câu hỏi kèm đáp án chỉ khi đã được phép xem (xem {@link QuizQuestionDTO}). */
public class QuizAttemptDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String SUBMITTED = "SUBMITTED";

    private long id;
    private long quizId;
    private String quizTitle;
    private String mode;
    private String status;
    private long startedAt;
    private Long submittedAt;
    private Integer score;
    private int total;
    private Integer durationSeconds;
    private List<QuizQuestionDTO> questions = new ArrayList<>();
    private List<Answer> answers = new ArrayList<>();

    /** Câu trả lời đã lưu; {@link #correct} chỉ có khi được phép xem đáp án của câu đó. */
    public static class Answer implements Serializable {
        private static final long serialVersionUID = 1L;

        private long questionId;
        private Integer selectedIndex;
        private Boolean correct;

        public Answer() {
        }

        public Answer(long questionId, Integer selectedIndex, Boolean correct) {
            this.questionId = questionId;
            this.selectedIndex = selectedIndex;
            this.correct = correct;
        }

        public long getQuestionId() { return questionId; }
        public void setQuestionId(long questionId) { this.questionId = questionId; }
        public Integer getSelectedIndex() { return selectedIndex; }
        public void setSelectedIndex(Integer selectedIndex) { this.selectedIndex = selectedIndex; }
        public Boolean getCorrect() { return correct; }
        public void setCorrect(Boolean correct) { this.correct = correct; }
    }

    public boolean submitted() {
        return SUBMITTED.equals(status);
    }

    public Integer percent() {
        if (score == null || total <= 0) return null;
        return Math.round(score * 100f / total);
    }

    public Answer answerFor(long questionId) {
        for (Answer answer : answers) if (answer.getQuestionId() == questionId) return answer;
        return null;
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getQuizId() { return quizId; }
    public void setQuizId(long quizId) { this.quizId = quizId; }
    public String getQuizTitle() { return quizTitle; }
    public void setQuizTitle(String quizTitle) { this.quizTitle = quizTitle; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getStartedAt() { return startedAt; }
    public void setStartedAt(long startedAt) { this.startedAt = startedAt; }
    public Long getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Long submittedAt) { this.submittedAt = submittedAt; }
    public Integer getScore() { return score; }
    public void setScore(Integer score) { this.score = score; }
    public int getTotal() { return total; }
    public void setTotal(int total) { this.total = total; }
    public Integer getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(Integer durationSeconds) { this.durationSeconds = durationSeconds; }
    public List<QuizQuestionDTO> getQuestions() { return questions; }
    public void setQuestions(List<QuizQuestionDTO> questions) { this.questions = questions == null ? new ArrayList<>() : questions; }
    public List<Answer> getAnswers() { return answers; }
    public void setAnswers(List<Answer> answers) { this.answers = answers == null ? new ArrayList<>() : answers; }
}
