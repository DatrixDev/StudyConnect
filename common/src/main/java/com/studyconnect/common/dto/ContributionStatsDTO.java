package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Thống kê đóng góp tài liệu của chính người đang đăng nhập (DOCUMENT_MY_STATS). */
public class ContributionStatsDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Tài liệu chưa bị xóa (đang hiển thị + đang bị ẩn). */
    private long totalDocuments;
    private long activeDocuments;
    private long hiddenDocuments;
    /** Tài liệu đang hiển thị nhưng có báo cáo vi phạm chưa xử lý. */
    private long underReviewDocuments;
    private long deletedDocuments;
    private long totalDownloads;
    private long totalViews;
    private long downloadsLast30Days;
    private long viewsLast30Days;
    private long usedBytes;
    private long quotaBytes;
    private long uploadsLast24Hours;
    private int dailyUploadLimit;
    private long maxFileBytes;
    /** false khi database chưa có V12: lượt xem và số liệu theo thời gian của lượt tải chưa có. */
    private boolean detailedStats;
    private long generatedAt;
    private List<StatsPointDTO> timeline = new ArrayList<>();
    private List<DocumentDTO> recentDocuments = new ArrayList<>();
    private List<DocumentDTO> topDocuments = new ArrayList<>();

    public long getTotalDocuments() { return totalDocuments; }
    public void setTotalDocuments(long totalDocuments) { this.totalDocuments = totalDocuments; }
    public long getActiveDocuments() { return activeDocuments; }
    public void setActiveDocuments(long activeDocuments) { this.activeDocuments = activeDocuments; }
    public long getHiddenDocuments() { return hiddenDocuments; }
    public void setHiddenDocuments(long hiddenDocuments) { this.hiddenDocuments = hiddenDocuments; }
    public long getUnderReviewDocuments() { return underReviewDocuments; }
    public void setUnderReviewDocuments(long underReviewDocuments) { this.underReviewDocuments = underReviewDocuments; }
    public long getDeletedDocuments() { return deletedDocuments; }
    public void setDeletedDocuments(long deletedDocuments) { this.deletedDocuments = deletedDocuments; }
    public long getTotalDownloads() { return totalDownloads; }
    public void setTotalDownloads(long totalDownloads) { this.totalDownloads = totalDownloads; }
    public long getTotalViews() { return totalViews; }
    public void setTotalViews(long totalViews) { this.totalViews = totalViews; }
    public long getDownloadsLast30Days() { return downloadsLast30Days; }
    public void setDownloadsLast30Days(long downloadsLast30Days) { this.downloadsLast30Days = downloadsLast30Days; }
    public long getViewsLast30Days() { return viewsLast30Days; }
    public void setViewsLast30Days(long viewsLast30Days) { this.viewsLast30Days = viewsLast30Days; }
    public long getUsedBytes() { return usedBytes; }
    public void setUsedBytes(long usedBytes) { this.usedBytes = usedBytes; }
    public long getQuotaBytes() { return quotaBytes; }
    public void setQuotaBytes(long quotaBytes) { this.quotaBytes = quotaBytes; }
    public long getUploadsLast24Hours() { return uploadsLast24Hours; }
    public void setUploadsLast24Hours(long uploadsLast24Hours) { this.uploadsLast24Hours = uploadsLast24Hours; }
    public int getDailyUploadLimit() { return dailyUploadLimit; }
    public void setDailyUploadLimit(int dailyUploadLimit) { this.dailyUploadLimit = dailyUploadLimit; }
    public long getMaxFileBytes() { return maxFileBytes; }
    public void setMaxFileBytes(long maxFileBytes) { this.maxFileBytes = maxFileBytes; }
    public boolean isDetailedStats() { return detailedStats; }
    public void setDetailedStats(boolean detailedStats) { this.detailedStats = detailedStats; }
    public long getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(long generatedAt) { this.generatedAt = generatedAt; }
    public List<StatsPointDTO> getTimeline() { return timeline; }
    public void setTimeline(List<StatsPointDTO> timeline) { this.timeline = timeline == null ? new ArrayList<>() : timeline; }
    public List<DocumentDTO> getRecentDocuments() { return recentDocuments; }
    public void setRecentDocuments(List<DocumentDTO> recentDocuments) {
        this.recentDocuments = recentDocuments == null ? new ArrayList<>() : recentDocuments;
    }
    public List<DocumentDTO> getTopDocuments() { return topDocuments; }
    public void setTopDocuments(List<DocumentDTO> topDocuments) {
        this.topDocuments = topDocuments == null ? new ArrayList<>() : topDocuments;
    }
}
