package com.studyconnect.common.dto;

import java.io.Serializable;

/** Một cột trong biểu đồ theo thời gian (ngày, tuần hoặc tháng theo giờ của Server). */
public class StatsPointDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String label;
    private long startMillis;
    private long uploads;
    private long uploadBytes;
    private long downloads;
    private long views;

    public StatsPointDTO() {
    }

    public StatsPointDTO(String label, long startMillis) {
        this.label = label;
        this.startMillis = startMillis;
    }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public long getStartMillis() { return startMillis; }
    public void setStartMillis(long startMillis) { this.startMillis = startMillis; }
    public long getUploads() { return uploads; }
    public void setUploads(long uploads) { this.uploads = uploads; }
    public long getUploadBytes() { return uploadBytes; }
    public void setUploadBytes(long uploadBytes) { this.uploadBytes = uploadBytes; }
    public long getDownloads() { return downloads; }
    public void setDownloads(long downloads) { this.downloads = downloads; }
    public long getViews() { return views; }
    public void setViews(long views) { this.views = views; }
}
