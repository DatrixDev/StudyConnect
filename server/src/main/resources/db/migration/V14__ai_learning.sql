-- V14 (Giai đoạn 5): học tập với Nexora AI — tóm tắt, trắc nghiệm chấm ở Server, thẻ ghi nhớ ôn ngắt quãng,
-- tùy chọn gợi ý tài liệu.
--
-- CHƯA ÁP DỤNG TỰ ĐỘNG: chủ dự án sao lưu database rồi chạy thủ công, sau V13.
-- Chạy lại file này an toàn (CREATE TABLE IF NOT EXISTS; dòng schema_migrations dùng ON DUPLICATE KEY).
--
-- Nguyên tắc:
--   * Chỉ thêm bảng mới. KHÔNG sửa bảng hoặc dữ liệu có sẵn; Server bản cũ không đọc các bảng này.
--   * Mọi nội dung học tập thuộc về một người dùng (xóa người dùng thì xóa theo). Nguồn tài liệu chỉ lưu loại, mã và
--     tên lúc tạo; quyền xem tài liệu luôn được Server kiểm tra lại khi dùng, không suy ra từ các bảng này.
--   * quiz_questions.correct_index không bao giờ gửi cho Client trước khi được phép xem đáp án.
--   * flashcard_reviews là nhật ký từng lần ôn (để thống kê); flashcard_progress là trạng thái hiện tại của thẻ.
--   * learning_preferences.use_history mặc định 0: chỉ dùng lịch sử xem/tải tài liệu để gợi ý khi người dùng bật.
--
USE studyconnect;

CREATE TABLE IF NOT EXISTS ai_summaries (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    source_id BIGINT UNSIGNED NOT NULL,
    source_name VARCHAR(255) NOT NULL,
    mode VARCHAR(16) NOT NULL,
    language VARCHAR(8) NOT NULL DEFAULT 'vi',
    status ENUM('PENDING', 'READY', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
    content MEDIUMTEXT NULL,
    pages_total INT UNSIGNED NULL,
    pages_covered INT UNSIGNED NULL,
    sections INT UNSIGNED NULL,
    ocr_pages INT UNSIGNED NULL,
    truncated TINYINT(1) NOT NULL DEFAULT 0,
    model VARCHAR(120) NULL,
    error_message VARCHAR(500) NULL,
    job_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at TIMESTAMP(3) NULL,
    PRIMARY KEY (id),
    KEY idx_ai_summaries_user (user_id, created_at),
    KEY idx_ai_summaries_status (status, created_at),
    CONSTRAINT fk_ai_summaries_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS quiz_sets (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(120) NOT NULL,
    source_type VARCHAR(32) NULL,
    source_id BIGINT UNSIGNED NULL,
    source_name VARCHAR(255) NULL,
    topic VARCHAR(200) NULL,
    scope VARCHAR(300) NULL,
    page_from INT UNSIGNED NULL,
    page_to INT UNSIGNED NULL,
    difficulty VARCHAR(16) NOT NULL,
    language VARCHAR(8) NOT NULL DEFAULT 'vi',
    requested_count TINYINT UNSIGNED NOT NULL,
    question_count TINYINT UNSIGNED NOT NULL DEFAULT 0,
    status ENUM('PENDING', 'READY', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
    model VARCHAR(120) NULL,
    error_message VARCHAR(500) NULL,
    job_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_quiz_sets_user (user_id, created_at),
    KEY idx_quiz_sets_status (status, created_at),
    CONSTRAINT fk_quiz_sets_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS quiz_questions (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    quiz_id BIGINT UNSIGNED NOT NULL,
    position SMALLINT UNSIGNED NOT NULL,
    question TEXT NOT NULL,
    options_json TEXT NOT NULL,
    correct_index TINYINT UNSIGNED NOT NULL,
    explanation TEXT NULL,
    difficulty VARCHAR(16) NOT NULL,
    source_page INT UNSIGNED NULL,
    PRIMARY KEY (id),
    KEY idx_quiz_questions_quiz (quiz_id, position),
    CONSTRAINT fk_quiz_questions_quiz
        FOREIGN KEY (quiz_id) REFERENCES quiz_sets (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS quiz_attempts (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    quiz_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    mode ENUM('PRACTICE', 'EXAM') NOT NULL,
    status ENUM('IN_PROGRESS', 'SUBMITTED') NOT NULL DEFAULT 'IN_PROGRESS',
    score SMALLINT UNSIGNED NULL,
    total SMALLINT UNSIGNED NOT NULL,
    started_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    submitted_at TIMESTAMP(3) NULL,
    duration_seconds INT UNSIGNED NULL,
    PRIMARY KEY (id),
    KEY idx_quiz_attempts_user (user_id, started_at),
    KEY idx_quiz_attempts_quiz (quiz_id, user_id, status),
    CONSTRAINT fk_quiz_attempts_quiz
        FOREIGN KEY (quiz_id) REFERENCES quiz_sets (id) ON DELETE CASCADE,
    CONSTRAINT fk_quiz_attempts_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS quiz_attempt_answers (
    attempt_id BIGINT UNSIGNED NOT NULL,
    question_id BIGINT UNSIGNED NOT NULL,
    selected_index TINYINT UNSIGNED NOT NULL,
    is_correct TINYINT(1) NOT NULL,
    answered_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (attempt_id, question_id),
    CONSTRAINT fk_quiz_answers_attempt
        FOREIGN KEY (attempt_id) REFERENCES quiz_attempts (id) ON DELETE CASCADE,
    CONSTRAINT fk_quiz_answers_question
        FOREIGN KEY (question_id) REFERENCES quiz_questions (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS flashcard_decks (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(120) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    source_type VARCHAR(32) NULL,
    source_id BIGINT UNSIGNED NULL,
    source_name VARCHAR(255) NULL,
    topic VARCHAR(200) NULL,
    language VARCHAR(8) NOT NULL DEFAULT 'vi',
    status ENUM('PENDING', 'READY', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'READY',
    model VARCHAR(120) NULL,
    error_message VARCHAR(500) NULL,
    job_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_flashcard_decks_user (user_id, updated_at),
    KEY idx_flashcard_decks_status (status, created_at),
    CONSTRAINT fk_flashcard_decks_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS flashcards (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    deck_id BIGINT UNSIGNED NOT NULL,
    position INT UNSIGNED NOT NULL,
    front TEXT NOT NULL,
    back TEXT NOT NULL,
    topic VARCHAR(200) NULL,
    difficulty VARCHAR(16) NULL,
    source_page INT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_flashcards_deck (deck_id, position),
    CONSTRAINT fk_flashcards_deck
        FOREIGN KEY (deck_id) REFERENCES flashcard_decks (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS flashcard_progress (
    card_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    streak SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    interval_days SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    due_at TIMESTAMP(3) NOT NULL,
    last_result ENUM('REMEMBERED', 'FORGOT') NOT NULL,
    review_count INT UNSIGNED NOT NULL DEFAULT 0,
    lapse_count INT UNSIGNED NOT NULL DEFAULT 0,
    last_reviewed_at TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (card_id, user_id),
    KEY idx_flashcard_progress_due (user_id, due_at),
    CONSTRAINT fk_flashcard_progress_card
        FOREIGN KEY (card_id) REFERENCES flashcards (id) ON DELETE CASCADE,
    CONSTRAINT fk_flashcard_progress_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS flashcard_reviews (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    card_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    result ENUM('REMEMBERED', 'FORGOT') NOT NULL,
    reviewed_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_flashcard_reviews_user (user_id, reviewed_at),
    CONSTRAINT fk_flashcard_reviews_card
        FOREIGN KEY (card_id) REFERENCES flashcards (id) ON DELETE CASCADE,
    CONSTRAINT fk_flashcard_reviews_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS learning_preferences (
    user_id BIGINT UNSIGNED NOT NULL,
    use_history TINYINT(1) NOT NULL DEFAULT 0,
    interests VARCHAR(300) NULL,
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id),
    CONSTRAINT fk_learning_preferences_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO schema_migrations (version, description)
VALUES (14, 'ai_summaries, quiz_sets, quiz_questions, quiz_attempts, quiz_attempt_answers, flashcard_decks, flashcards, flashcard_progress, flashcard_reviews, learning_preferences')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;
