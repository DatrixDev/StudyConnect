package com.studyconnect.common.dto;

import java.io.Serializable;

/** Nguồn trích dẫn của một câu trả lời. Tên tài liệu do Server cung cấp, không lấy từ nội dung model sinh ra. */
public class AiSourceDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String sourceType;
    private long id;
    private String title;
    private Integer page;
    private Double score;

    public AiSourceDTO() {
    }

    public AiSourceDTO(String sourceType, long id, String title, Integer page, Double score) {
        this.sourceType = sourceType;
        this.id = id;
        this.title = title;
        this.page = page;
        this.score = score;
    }

    /** "Tên tài liệu – trang 3" */
    public String label() {
        String name = title == null || title.isBlank() ? "Tài liệu #" + id : title;
        return page == null || page <= 0 ? name : name + " – trang " + page;
    }

    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }
    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Integer getPage() { return page; }
    public void setPage(Integer page) { this.page = page; }
    public Double getScore() { return score; }
    public void setScore(Double score) { this.score = score; }
}
