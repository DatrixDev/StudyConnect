package com.studyconnect.server.service.learning;

import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.server.model.dao.LearningStore.Progress;

/**
 * Lịch ôn ngắt quãng (biến thể đơn giản của SM-2, tính ở Server):
 * <ul>
 *   <li>Nhớ: chuỗi nhớ +1; lần 1 ôn lại sau 1 ngày, lần 2 sau 3 ngày, sau đó khoảng cách nhân với hệ số dễ
 *       (2,5, giảm 0,15 cho mỗi lần quên, thấp nhất 1,3), tối đa 365 ngày.</li>
 *   <li>Quên: chuỗi nhớ về 0, số lần quên +1, ôn lại sau 10 phút (cùng buổi học).</li>
 * </ul>
 * Thẻ "đã thuộc" khi khoảng cách ôn từ {@link #MASTERED_INTERVAL_DAYS} ngày trở lên.
 */
public final class SpacedRepetition {
    public static final int MASTERED_INTERVAL_DAYS = 21;
    public static final int MAX_INTERVAL_DAYS = 365;
    public static final long RELEARN_DELAY_MILLIS = 10 * 60_000L;
    static final long DAY_MILLIS = 86_400_000L;

    private SpacedRepetition() {
    }

    public static Progress next(Progress previous, String result, long now) {
        int streak = previous == null ? 0 : previous.streak();
        int interval = previous == null ? 0 : previous.intervalDays();
        int reviews = previous == null ? 0 : previous.reviewCount();
        int lapses = previous == null ? 0 : previous.lapseCount();
        if (LearningCommandDTO.REVIEW_REMEMBERED.equals(result)) {
            int nextStreak = streak + 1;
            int nextInterval;
            if (nextStreak == 1) nextInterval = 1;
            else if (nextStreak == 2) nextInterval = 3;
            else nextInterval = (int) Math.min(MAX_INTERVAL_DAYS, Math.max(interval + 1L, Math.round(interval * ease(lapses))));
            return new Progress(nextStreak, nextInterval, now + nextInterval * DAY_MILLIS,
                    LearningCommandDTO.REVIEW_REMEMBERED, reviews + 1, lapses, now);
        }
        if (LearningCommandDTO.REVIEW_FORGOT.equals(result)) {
            return new Progress(0, 0, now + RELEARN_DELAY_MILLIS, LearningCommandDTO.REVIEW_FORGOT, reviews + 1,
                    lapses + 1, now);
        }
        throw new IllegalArgumentException("Kết quả ôn tập không hợp lệ");
    }

    static double ease(int lapses) {
        return Math.max(1.3, 2.5 - 0.15 * Math.min(lapses, 8));
    }

    public static boolean mastered(Progress progress) {
        return progress != null && progress.intervalDays() >= MASTERED_INTERVAL_DAYS;
    }

    public static boolean due(Progress progress, long now) {
        return progress != null && progress.dueAt() <= now;
    }
}
