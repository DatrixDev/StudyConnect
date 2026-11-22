
CREATE TABLE IF NOT EXISTS ai_attachments (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    user_id BIGINT UNSIGNED NOT NULL,

    original_name VARCHAR(255) NOT NULL,
    mime_type VARCHAR(150) NOT NULL,
    size_bytes BIGINT UNSIGNED NOT NULL,
    storage_path VARCHAR(1000) NOT NULL,

    status ENUM(
        'UPLOADED',
        'PROCESSING',
        'READY',
        'FAILED'
    ) NOT NULL DEFAULT 'UPLOADED',

    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_ai_attachments_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    INDEX idx_ai_attachments_user (user_id),
    INDEX idx_ai_attachments_status (status)
) ENGINE = InnoDB;
