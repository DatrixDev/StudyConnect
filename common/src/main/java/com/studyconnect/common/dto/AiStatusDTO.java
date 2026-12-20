package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class AiStatusDTO implements Serializable {
    private static final long serialVersionUID = 1L;


    public static final String READY = "READY";

    public static final String UNAVAILABLE = "UNAVAILABLE";

    public static final String NOT_CONFIGURED = "NOT_CONFIGURED";

    private String state;
    private String message;

    private Boolean visionAvailable;
    private Boolean ocrAvailable;
    private Boolean legacyOfficeAvailable;
    private int maxMessageLength;
    private int maxAttachmentMb;
    private int dailyLimit;
    private int usedToday;
    private int maxPendingPerUser;
    private List<String> extensions = new ArrayList<>();

    public boolean isReady() {
        return READY.equals(state);
    }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Boolean getVisionAvailable() { return visionAvailable; }
    public void setVisionAvailable(Boolean visionAvailable) { this.visionAvailable = visionAvailable; }
    public Boolean getOcrAvailable() { return ocrAvailable; }
    public void setOcrAvailable(Boolean ocrAvailable) { this.ocrAvailable = ocrAvailable; }
    public Boolean getLegacyOfficeAvailable() { return legacyOfficeAvailable; }
    public void setLegacyOfficeAvailable(Boolean legacyOfficeAvailable) { this.legacyOfficeAvailable = legacyOfficeAvailable; }
    public int getMaxMessageLength() { return maxMessageLength; }
    public void setMaxMessageLength(int maxMessageLength) { this.maxMessageLength = maxMessageLength; }
    public int getMaxAttachmentMb() { return maxAttachmentMb; }
    public void setMaxAttachmentMb(int maxAttachmentMb) { this.maxAttachmentMb = maxAttachmentMb; }
    public int getDailyLimit() { return dailyLimit; }
    public void setDailyLimit(int dailyLimit) { this.dailyLimit = dailyLimit; }
    public int getUsedToday() { return usedToday; }
    public void setUsedToday(int usedToday) { this.usedToday = usedToday; }
    public int getMaxPendingPerUser() { return maxPendingPerUser; }
    public void setMaxPendingPerUser(int maxPendingPerUser) { this.maxPendingPerUser = maxPendingPerUser; }
    public List<String> getExtensions() { return extensions == null ? List.of() : extensions; }
    public void setExtensions(List<String> extensions) { this.extensions = extensions == null ? new ArrayList<>() : extensions; }
}
