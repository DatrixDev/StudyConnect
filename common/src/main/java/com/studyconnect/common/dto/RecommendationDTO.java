package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;





public class RecommendationDTO implements Serializable {
    private static final long serialVersionUID = 1L;


    public static final String SEMANTIC_READY = "READY";

    public static final String SEMANTIC_PENDING = "PENDING";

    public static final String SEMANTIC_UNAVAILABLE = "UNAVAILABLE";

    public static final String SEMANTIC_OFF = "OFF";

    public static final String REASON_SIMILAR = "SIMILAR";
    public static final String REASON_SUBJECT = "SUBJECT";
    public static final String REASON_INTEREST = "INTEREST";
    public static final String REASON_POPULAR = "POPULAR";
    public static final String REASON_NEW = "NEW";

    private List<Item> items = new ArrayList<>();
    private String semanticState;
    private String message;
    private boolean useHistory;
    private String interests;
    private long generatedAt;

    public static class Item implements Serializable {
        private static final long serialVersionUID = 1L;

        private long documentId;
        private String title;
        private String subject;
        private String fileType;
        private String ownerName;
        private long downloads;
        private String reason;
        private String reasonText;
        private double score;

        public long getDocumentId() { return documentId; }
        public void setDocumentId(long documentId) { this.documentId = documentId; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getFileType() { return fileType; }
        public void setFileType(String fileType) { this.fileType = fileType; }
        public String getOwnerName() { return ownerName; }
        public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
        public long getDownloads() { return downloads; }
        public void setDownloads(long downloads) { this.downloads = downloads; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
        public String getReasonText() { return reasonText; }
        public void setReasonText(String reasonText) { this.reasonText = reasonText; }
        public double getScore() { return score; }
        public void setScore(double score) { this.score = score; }
    }

    public List<Item> getItems() { return items; }
    public void setItems(List<Item> items) { this.items = items == null ? new ArrayList<>() : items; }
    public String getSemanticState() { return semanticState; }
    public void setSemanticState(String semanticState) { this.semanticState = semanticState; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public boolean isUseHistory() { return useHistory; }
    public void setUseHistory(boolean useHistory) { this.useHistory = useHistory; }
    public String getInterests() { return interests; }
    public void setInterests(String interests) { this.interests = interests; }
    public long getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(long generatedAt) { this.generatedAt = generatedAt; }
}
