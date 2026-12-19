package com.studyconnect.common.dto;

import java.io.Serializable;

/** Nguồn nội dung của một bản tóm tắt, đề trắc nghiệm hoặc bộ thẻ (tên lấy từ database của Server). */
public class LearningSourceDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String type;
    private Long id;
    private String name;

    public LearningSourceDTO() {
    }

    public LearningSourceDTO(String type, Long id, String name) {
        this.type = type;
        this.id = id;
        this.name = name;
    }

    /** Nhãn ngắn cho giao diện, ví dụ "Tài liệu thư viện". */
    public static String typeLabel(String type) {
        if (type == null) return "Chủ đề";
        return switch (type) {
            case LearningCommandDTO.SOURCE_DOCUMENT -> "Tài liệu thư viện";
            case LearningCommandDTO.SOURCE_AI_ATTACHMENT -> "Tệp gửi Nexora";
            case LearningCommandDTO.SOURCE_POST_ATTACHMENT -> "Tệp bài viết";
            case LearningCommandDTO.SOURCE_CONVERSATION -> "Cuộc hội thoại Nexora";
            default -> type;
        };
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
}
