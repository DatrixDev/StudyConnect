package com.studyconnect.server.service.learning;

import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.model.dao.LearningStore.Card;
import com.studyconnect.server.model.dao.LearningStore.Deck;
import com.studyconnect.server.model.dao.LearningStore.NewCard;

import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

/**
 * Bộ thẻ ghi nhớ của người dùng: tạo tay hoặc bằng Nexora AI, sửa/thêm/xóa thẻ, ôn tập ngắt quãng
 * ({@link SpacedRepetition}). Chỉ chủ bộ thẻ xem và sửa được.
 */
public final class FlashcardService {
    public static final int MAX_CARDS_PER_DECK = 500;

    private final LearningStore store;
    private final LearningGenerator generator;
    private final Clock clock;

    public FlashcardService(LearningStore store, LearningGenerator generator, Clock clock) {
        this.store = store;
        this.generator = generator;
        this.clock = clock;
    }

    public List<FlashcardDeckDTO> list(long userId, LearningCommandDTO command) throws SQLException {
        int[] page = LearningService.page(command);
        List<FlashcardDeckDTO> result = new ArrayList<>();
        for (Deck deck : store.decks(userId, clock.millis(), SpacedRepetition.MASTERED_INTERVAL_DAYS, page[0], page[1])) {
            result.add(toDto(deck, null));
        }
        return result;
    }

    public FlashcardDeckDTO get(long userId, long deckId) throws SQLException {
        Deck deck = requireOwned(userId, deckId);
        List<FlashcardDTO> cards = new ArrayList<>();
        for (Card card : store.cards(deckId, userId)) cards.add(toDto(card));
        return toDto(deck, cards);
    }

    /** Bộ thẻ tự soạn (không dùng AI). */
    public FlashcardDeckDTO create(long userId, LearningCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin bộ thẻ");
        String title = LearningService.requiredTitle(command.getTitle());
        String kind = command.getCardKind() == null || command.getCardKind().isBlank()
                ? LearningCommandDTO.CARDS_TOPIC : command.getCardKind().trim().toUpperCase(Locale.ROOT);
        if (!LearningCommandDTO.isCardKind(kind) || LearningCommandDTO.CARDS_CONVERSATION.equals(kind)
                || LearningCommandDTO.CARDS_DOCUMENT.equals(kind)) {
            throw new IllegalArgumentException("Loại bộ thẻ không hợp lệ");
        }
        String topic = LearningGenerator.optionalText(command.getTopic(), LearningCommandDTO.MAX_TOPIC_LENGTH, "Chủ đề");
        String language = LearningGenerator.language(command.getLanguage());
        Deck deck = store.createDeck(new LearningStore.NewDeck(userId, title, kind, null, null, null, topic, language,
                LearningStore.READY));
        return get(userId, deck.id());
    }

    public FlashcardDeckDTO rename(long userId, long deckId, String title) throws SQLException {
        String clean = LearningService.requiredTitle(title);
        requireOwned(userId, deckId);
        if (!store.renameDeck(deckId, userId, clean)) throw new NoSuchElementException("Không tìm thấy bộ thẻ");
        return get(userId, deckId);
    }

    public void delete(long userId, long deckId) throws SQLException {
        Deck deck = requireOwned(userId, deckId);
        if (LearningStore.PENDING.equals(deck.status()) && generator != null) generator.cancelJob(deck.jobId());
        if (!store.deleteDeck(deckId, userId)) throw new NoSuchElementException("Không tìm thấy bộ thẻ");
    }

    /** Sửa thẻ khi có {@code cardId}; nếu không, thêm thẻ vào bộ {@code id}. */
    public FlashcardDTO save(long userId, LearningCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu nội dung thẻ");
        String front = required(command.getFront(), LearningCommandDTO.MAX_FRONT_LENGTH, "Mặt trước", false);
        String back = required(command.getBack(), LearningCommandDTO.MAX_BACK_LENGTH, "Mặt sau", true);
        String topic = LearningGenerator.optionalText(command.getTopic(), LearningCommandDTO.MAX_TOPIC_LENGTH, "Chủ đề");
        String difficulty = command.getDifficulty() == null || command.getDifficulty().isBlank()
                ? null : command.getDifficulty().trim().toUpperCase(Locale.ROOT);
        if (difficulty != null && (!LearningCommandDTO.isDifficulty(difficulty)
                || LearningCommandDTO.DIFFICULTY_MIXED.equals(difficulty))) {
            throw new IllegalArgumentException("Độ khó không hợp lệ");
        }
        if (command.getCardId() != null) {
            Card card = requireCard(userId, command.getCardId());
            if (!store.updateCard(card.id(), new NewCard(front, back, topic, difficulty, card.sourcePage()))) {
                throw new NoSuchElementException("Không tìm thấy thẻ");
            }
            return toDto(requireCard(userId, card.id()));
        }
        long deckId = LearningService.requireId(command.getId(), "bộ thẻ");
        Deck deck = requireOwned(userId, deckId);
        if (!LearningStore.READY.equals(deck.status())) throw new IllegalStateException("Bộ thẻ chưa sẵn sàng");
        if (store.countCards(deckId) >= MAX_CARDS_PER_DECK) {
            throw new IllegalStateException("Mỗi bộ có tối đa " + MAX_CARDS_PER_DECK + " thẻ");
        }
        return toDto(store.addCard(deckId, new NewCard(front, back, topic, difficulty, null), userId));
    }

    public void deleteCard(long userId, long cardId) throws SQLException {
        Card card = requireCard(userId, cardId);
        if (!store.deleteCard(card.id())) throw new NoSuchElementException("Không tìm thấy thẻ");
    }

    /** Ghi kết quả ôn một thẻ và trả về lịch ôn mới. */
    public FlashcardDTO review(long userId, long cardId, String result) throws SQLException {
        String value = result == null ? "" : result.trim().toUpperCase(Locale.ROOT);
        if (!LearningCommandDTO.REVIEW_REMEMBERED.equals(value) && !LearningCommandDTO.REVIEW_FORGOT.equals(value)) {
            throw new IllegalArgumentException("Kết quả ôn tập không hợp lệ");
        }
        Card card = requireCard(userId, cardId);
        LearningStore.Progress next = SpacedRepetition.next(card.progress(), value, clock.millis());
        store.recordReview(card.id(), userId, next, value);
        return toDto(requireCard(userId, card.id()));
    }

    private Deck requireOwned(long userId, long deckId) throws SQLException {
        if (deckId <= 0) throw new IllegalArgumentException("Mã bộ thẻ không hợp lệ");
        return store.findDeck(deckId, clock.millis(), SpacedRepetition.MASTERED_INTERVAL_DAYS)
                .filter(found -> found.userId() == userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bộ thẻ"));
    }

    private Card requireCard(long userId, long cardId) throws SQLException {
        if (cardId <= 0) throw new IllegalArgumentException("Mã thẻ không hợp lệ");
        return store.findCard(cardId, userId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy thẻ"));
    }

    private static String required(String value, int max, String label, boolean multiline) {
        String clean = value == null ? "" : LearningContentValidator.clean(value, Integer.MAX_VALUE, multiline);
        if (clean.isEmpty()) throw new IllegalArgumentException(label + " không được để trống");
        if (clean.length() > max) throw new IllegalArgumentException(label + " tối đa " + max + " ký tự");
        return clean;
    }

    static FlashcardDTO toDto(Card card) {
        FlashcardDTO dto = new FlashcardDTO();
        dto.setId(card.id());
        dto.setDeckId(card.deckId());
        dto.setPosition(card.position());
        dto.setFront(card.front());
        dto.setBack(card.back());
        dto.setTopic(card.topic());
        dto.setDifficulty(card.difficulty());
        dto.setSourcePage(card.sourcePage());
        LearningStore.Progress progress = card.progress();
        if (progress != null) {
            dto.setStreak(progress.streak());
            dto.setIntervalDays(progress.intervalDays());
            dto.setDueAt(progress.dueAt());
            dto.setLastResult(progress.lastResult());
            dto.setReviewCount(progress.reviewCount());
            dto.setLapseCount(progress.lapseCount());
            dto.setLastReviewedAt(progress.lastReviewedAt());
        }
        return dto;
    }

    static FlashcardDeckDTO toDto(Deck deck, List<FlashcardDTO> cards) {
        FlashcardDeckDTO dto = new FlashcardDeckDTO();
        dto.setId(deck.id());
        dto.setTitle(deck.title());
        dto.setKind(deck.kind());
        if (deck.sourceType() != null) {
            dto.setSource(new LearningSourceDTO(deck.sourceType(), deck.sourceId(), deck.sourceName()));
        }
        dto.setTopic(deck.topic());
        dto.setLanguage(deck.language());
        dto.setStatus(deck.status());
        dto.setCardCount(deck.cardCount());
        dto.setDueCount(deck.dueCount());
        dto.setNewCount(deck.newCount());
        dto.setMasteredCount(deck.masteredCount());
        dto.setModel(deck.model());
        dto.setErrorMessage(deck.errorMessage());
        dto.setJobId(deck.jobId());
        dto.setJobStatus(deck.jobStatus());
        dto.setCreatedAt(deck.createdAt());
        dto.setUpdatedAt(deck.updatedAt());
        if (cards != null) dto.setCards(cards);
        return dto;
    }
}
