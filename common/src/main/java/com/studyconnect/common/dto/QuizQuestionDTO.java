package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Một câu hỏi trắc nghiệm. {@link #correctIndex} và {@link #explanation} chỉ được Server điền khi đã được phép
 * xem đáp án (đã nộp bài, hoặc câu đã trả lời trong chế độ luyện tập).
 */
public class QuizQuestionDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long id;
    private int position;
    private String question;
    private List<String> options = new ArrayList<>();
    private String difficulty;
    private Integer sourcePage;
    private Integer correctIndex;
    private String explanation;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }
    public List<String> getOptions() { return options; }
    public void setOptions(List<String> options) { this.options = options == null ? new ArrayList<>() : options; }
    public String getDifficulty() { return difficulty; }
    public void setDifficulty(String difficulty) { this.difficulty = difficulty; }
    public Integer getSourcePage() { return sourcePage; }
    public void setSourcePage(Integer sourcePage) { this.sourcePage = sourcePage; }
    public Integer getCorrectIndex() { return correctIndex; }
    public void setCorrectIndex(Integer correctIndex) { this.correctIndex = correctIndex; }
    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }
}
