-- V5: Theo dõi người dùng, thông báo và lịch sử cuộc gọi.
-- Chỉ tạo bảng mới (CREATE TABLE IF NOT EXISTS); không sửa/xóa bảng hoặc dữ liệu hiện có,
-- không chạm các bảng AI. Sao lưu database trước khi áp dụng.
USE studyconnect;

CREATE TABLE IF NOT EXISTS user_follows (
    follower_id BIGINT UNSIGNED NOT NULL,
    following_id BIGINT UNSIGNED NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (follower_id, following_id),

    CONSTRAINT fk_user_follows_follower
        FOREIGN KEY (follower_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_user_follows_following
        FOREIGN KEY (following_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    INDEX idx_user_follows_following (following_id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS notifications (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    user_id BIGINT UNSIGNED NOT NULL,
    actor_id BIGINT UNSIGNED NULL,
    type VARCHAR(30) NOT NULL,
    reference_type VARCHAR(30) NULL,
    reference_id VARCHAR(64) NULL,
    content VARCHAR(255) NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at TIMESTAMP NULL,

    CONSTRAINT fk_notifications_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_notifications_actor
        FOREIGN KEY (actor_id)
        REFERENCES users(id)
        ON DELETE SET NULL,

    INDEX idx_notifications_user_read (user_id, is_read, created_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS call_history (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    call_id VARCHAR(36) NOT NULL,
    caller_id BIGINT UNSIGNED NOT NULL,
    callee_id BIGINT UNSIGNED NOT NULL,
    call_type VARCHAR(10) NOT NULL,
    status VARCHAR(20) NOT NULL,
    started_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    answered_at TIMESTAMP NULL,
    ended_at TIMESTAMP NULL,
    end_reason VARCHAR(50) NULL,

    CONSTRAINT uk_call_history_call_id UNIQUE (call_id),

    CONSTRAINT fk_call_history_caller
        FOREIGN KEY (caller_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_call_history_callee
        FOREIGN KEY (callee_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    INDEX idx_call_history_caller (caller_id, started_at),
    INDEX idx_call_history_callee (callee_id, started_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;
