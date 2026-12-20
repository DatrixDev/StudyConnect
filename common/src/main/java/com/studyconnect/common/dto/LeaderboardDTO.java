package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Bảng xếp hạng đóng góp tài liệu công khai (DOCUMENT_LEADERBOARD).
 * Chỉ tính tài liệu công khai đang hiển thị của tài khoản đang hoạt động; tài liệu nhóm, bị ẩn hoặc đã xóa không được tính.
 */
public class LeaderboardDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String WEEK = "WEEK";
    public static final String MONTH = "MONTH";
    public static final String ALL = "ALL";
    public static final int MAX_ENTRIES = 10;

    private String period;
    private long generatedAt;
    /** false khi database chưa có V12: bảng tuần/tháng của lượt tải chưa có dữ liệu. */
    private boolean downloadsAvailable = true;
    private List<Entry> topUploaders = new ArrayList<>();
    private List<Entry> topDocuments = new ArrayList<>();
    private List<Entry> topDownloadedUploaders = new ArrayList<>();

    public static List<String> periods() {
        return List.of(WEEK, MONTH, ALL);
    }

    public static boolean isPeriod(String value) {
        return periods().contains(value);
    }

    /** Khoảng thời gian tính bằng giây; 0 = toàn thời gian. */
    public static long periodSeconds(String period) {
        if (WEEK.equals(period)) return 7L * 24 * 3600;
        if (MONTH.equals(period)) return 30L * 24 * 3600;
        return 0L;
    }

    public static String periodLabel(String period) {
        if (WEEK.equals(period)) return "Tuần (7 ngày qua)";
        if (MONTH.equals(period)) return "Tháng (30 ngày qua)";
        if (ALL.equals(period)) return "Toàn thời gian";
        return String.valueOf(period);
    }

    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }
    public long getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(long generatedAt) { this.generatedAt = generatedAt; }
    public boolean isDownloadsAvailable() { return downloadsAvailable; }
    public void setDownloadsAvailable(boolean downloadsAvailable) { this.downloadsAvailable = downloadsAvailable; }
    public List<Entry> getTopUploaders() { return topUploaders; }
    public void setTopUploaders(List<Entry> topUploaders) { this.topUploaders = list(topUploaders); }
    public List<Entry> getTopDocuments() { return topDocuments; }
    public void setTopDocuments(List<Entry> topDocuments) { this.topDocuments = list(topDocuments); }
    public List<Entry> getTopDownloadedUploaders() { return topDownloadedUploaders; }
    public void setTopDownloadedUploaders(List<Entry> topDownloadedUploaders) {
        this.topDownloadedUploaders = list(topDownloadedUploaders);
    }

    private static List<Entry> list(List<Entry> value) {
        return value == null ? new ArrayList<>() : value;
    }

    /** Một dòng xếp hạng: người dùng (documentId = 0) hoặc tài liệu. */
    public static class Entry implements Serializable {
        private static final long serialVersionUID = 1L;

        private int rank;
        private long userId;
        private String userName;
        private String avatarUrl;
        private long documentId;
        private String documentTitle;
        private String subject;
        private long value;

        public Entry() {
        }

        public Entry(long userId, String userName, String avatarUrl, long value) {
            this.userId = userId;
            this.userName = userName;
            this.avatarUrl = avatarUrl;
            this.value = value;
        }

        public static Entry document(long documentId, String title, String subject, long userId, String userName,
                                     long value) {
            Entry entry = new Entry(userId, userName, null, value);
            entry.documentId = documentId;
            entry.documentTitle = title;
            entry.subject = subject;
            return entry;
        }

        public int getRank() { return rank; }
        public void setRank(int rank) { this.rank = rank; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getUserName() { return userName; }
        public void setUserName(String userName) { this.userName = userName; }
        public String getAvatarUrl() { return avatarUrl; }
        public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
        public long getDocumentId() { return documentId; }
        public void setDocumentId(long documentId) { this.documentId = documentId; }
        public String getDocumentTitle() { return documentTitle; }
        public void setDocumentTitle(String documentTitle) { this.documentTitle = documentTitle; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public long getValue() { return value; }
        public void setValue(long value) { this.value = value; }
    }
}
