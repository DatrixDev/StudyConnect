package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.List;


public class DocumentCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    
    public static final String SCOPE_ALL = "ALL";
    public static final String SCOPE_PUBLIC = "PUBLIC";
    public static final String SCOPE_GROUPS = "GROUPS";
    public static final String SCOPE_MINE = "MINE";

    public static final String REASON_SPAM = "SPAM";
    public static final String REASON_COPYRIGHT = "COPYRIGHT";
    public static final String REASON_INAPPROPRIATE = "INAPPROPRIATE";
    public static final String REASON_WRONG_INFO = "WRONG_INFO";
    public static final String REASON_OTHER = "OTHER";

    private long documentId;
    private String requestId;
    private String title;
    private String description;
    private String subject;
    private String visibility;
    private long studyGroupId;
    private String query;
    private String fileKind;
    private String scope;
    private int offset;
    private int limit;
    private String reason;
    private String detail;

    public static DocumentCommandDTO forDocument(long documentId) {
        DocumentCommandDTO command = new DocumentCommandDTO();
        command.setDocumentId(documentId);
        return command;
    }

    public static DocumentCommandDTO search(String scope, long studyGroupId, String query, String subject,
                                            String fileKind, int offset, int limit) {
        DocumentCommandDTO command = new DocumentCommandDTO();
        command.setScope(scope);
        command.setStudyGroupId(studyGroupId);
        command.setQuery(query);
        command.setSubject(subject);
        command.setFileKind(fileKind);
        command.setOffset(offset);
        command.setLimit(limit);
        return command;
    }

    public static DocumentCommandDTO report(long documentId, String reason, String detail) {
        DocumentCommandDTO command = forDocument(documentId);
        command.setReason(reason);
        command.setDetail(detail);
        return command;
    }

    public static List<String> reasons() {
        return List.of(REASON_WRONG_INFO, REASON_SPAM, REASON_COPYRIGHT, REASON_INAPPROPRIATE, REASON_OTHER);
    }

    public static String reasonLabel(String reason) {
        if (reason == null) return "Khác";
        return switch (reason) {
            case REASON_SPAM -> "Spam / quảng cáo";
            case REASON_COPYRIGHT -> "Vi phạm bản quyền";
            case REASON_INAPPROPRIATE -> "Nội dung không phù hợp";
            case REASON_WRONG_INFO -> "Sai thông tin / sai môn";
            default -> "Khác";
        };
    }

    public long getDocumentId() { return documentId; }
    public void setDocumentId(long documentId) { this.documentId = documentId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }
    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public String getFileKind() { return fileKind; }
    public void setFileKind(String fileKind) { this.fileKind = fileKind; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public int getOffset() { return offset; }
    public void setOffset(int offset) { this.offset = offset; }
    public int getLimit() { return limit; }
    public void setLimit(int limit) { this.limit = limit; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}
