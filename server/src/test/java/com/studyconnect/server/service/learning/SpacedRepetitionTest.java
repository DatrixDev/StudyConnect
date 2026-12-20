package com.studyconnect.server.service.learning;

import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.server.model.dao.LearningStore.Progress;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpacedRepetitionTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = SpacedRepetition.DAY_MILLIS;

    @Test
    void rememberedCardsAreSpacedFurtherApart() {
        Progress first = SpacedRepetition.next(null, LearningCommandDTO.REVIEW_REMEMBERED, NOW);
        assertEquals(1, first.streak());
        assertEquals(1, first.intervalDays());
        assertEquals(NOW + DAY, first.dueAt());
        assertEquals(1, first.reviewCount());

        Progress second = SpacedRepetition.next(first, LearningCommandDTO.REVIEW_REMEMBERED, NOW);
        assertEquals(3, second.intervalDays());
        Progress third = SpacedRepetition.next(second, LearningCommandDTO.REVIEW_REMEMBERED, NOW);
        assertEquals(8, third.intervalDays(), "3 x 2,5 làm tròn");
        Progress fourth = SpacedRepetition.next(third, LearningCommandDTO.REVIEW_REMEMBERED, NOW);
        assertEquals(20, fourth.intervalDays());
        assertFalse(SpacedRepetition.mastered(fourth));
        Progress fifth = SpacedRepetition.next(fourth, LearningCommandDTO.REVIEW_REMEMBERED, NOW);
        assertTrue(SpacedRepetition.mastered(fifth));
        assertEquals(5, fifth.reviewCount());
    }

    @Test
    void forgettingResetsTheStreakAndComesBackSoon() {
        Progress learned = new Progress(4, 20, NOW, LearningCommandDTO.REVIEW_REMEMBERED, 4, 0, NOW - DAY);
        Progress forgot = SpacedRepetition.next(learned, LearningCommandDTO.REVIEW_FORGOT, NOW);
        assertEquals(0, forgot.streak());
        assertEquals(0, forgot.intervalDays());
        assertEquals(1, forgot.lapseCount());
        assertEquals(NOW + SpacedRepetition.RELEARN_DELAY_MILLIS, forgot.dueAt());
        assertTrue(SpacedRepetition.due(forgot, NOW + SpacedRepetition.RELEARN_DELAY_MILLIS));
        assertFalse(SpacedRepetition.due(forgot, NOW));

        Progress again = SpacedRepetition.next(forgot, LearningCommandDTO.REVIEW_REMEMBERED, NOW);
        assertEquals(1, again.intervalDays(), "Học lại từ đầu sau khi quên");
    }

    @Test
    void cardsThatAreOftenForgottenGrowSlower() {
        assertEquals(2.5, SpacedRepetition.ease(0));
        assertEquals(1.3, SpacedRepetition.ease(20));
        Progress hard = new Progress(2, 10, NOW, LearningCommandDTO.REVIEW_REMEMBERED, 9, 6, NOW);
        assertEquals(16, SpacedRepetition.next(hard, LearningCommandDTO.REVIEW_REMEMBERED, NOW).intervalDays());
        Progress capped = new Progress(9, 300, NOW, LearningCommandDTO.REVIEW_REMEMBERED, 9, 0, NOW);
        assertEquals(SpacedRepetition.MAX_INTERVAL_DAYS,
                SpacedRepetition.next(capped, LearningCommandDTO.REVIEW_REMEMBERED, NOW).intervalDays());
    }

    @Test
    void rejectsUnknownResults() {
        assertThrows(IllegalArgumentException.class, () -> SpacedRepetition.next(null, "MAYBE", NOW));
    }
}
