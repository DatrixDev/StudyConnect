package com.studyconnect.server.model.database;

/**
 * So sánh mốc thời gian của Server với cột do MySQL tự ghi ({@code DEFAULT CURRENT_TIMESTAMP}).
 *
 * <p>Truyền thẳng {@code java.sql.Timestamp} chỉ đúng khi {@code serverTimezone} trong {@code db.url} trùng múi giờ phiên
 * của MySQL; lệch (ví dụ URL ghi Asia/Ho_Chi_Minh còn container MySQL chạy UTC) sẽ dời mốc vài giờ. Ở đây mốc được đổi
 * sang đồng hồ của chính MySQL: {@code NOW(3)} trừ đi khoảng thời gian đã trôi qua kể từ mốc đó, nên không phụ thuộc
 * múi giờ.
 */
public final class DatabaseTime {
    /** Biểu thức SQL cho "mốc cách đây ? micro giây theo đồng hồ MySQL"; tham số lấy từ {@link #agoMicros(long)}. */
    public static final String MOMENT = "(NOW(3) - INTERVAL ? MICROSECOND)";

    private DatabaseTime() {
    }

    /** Số micro giây từ {@code serverMillis} tới hiện tại (âm nếu mốc ở tương lai). */
    public static long agoMicros(long serverMillis) {
        return (System.currentTimeMillis() - serverMillis) * 1_000L;
    }
}
