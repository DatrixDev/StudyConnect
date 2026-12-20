-- V13 (Giai đoạn 4): Nexora AI — hội thoại lưu ở Server, hàng đợi yêu cầu AI, thống kê sử dụng, trạng thái lập chỉ mục.
--
-- CHƯA ÁP DỤNG TỰ ĐỘNG: chủ dự án sao lưu database rồi chạy thủ công, sau V12.
-- Chạy lại file này an toàn (CREATE TABLE IF NOT EXISTS; dòng schema_migrations dùng ON DUPLICATE KEY).
--
-- Nguyên tắc:
--   * Chỉ thêm bảng mới. KHÔNG sửa bảng hoặc dữ liệu có sẵn; Server bản cũ không đọc các bảng này.
--   * ai_conversations / ai_messages: lịch sử hội thoại của từng người. Người dùng xóa cuộc hội thoại thì
--     tin nhắn bị xóa theo (ON DELETE CASCADE); ai_jobs và ai_usage chỉ giữ số liệu, không giữ nội dung.
--   * ai_jobs: mỗi yêu cầu gửi tới n8n (trả lời, lập chỉ mục, gỡ chỉ mục). Trạng thái
--     QUEUED -> RUNNING -> COMPLETED / FAILED / CANCELLED. Khi Server khởi động lại, yêu cầu còn dở được đánh
--     dấu FAILED vì luồng xử lý trong bộ nhớ đã mất.
--   * ai_usage: số yêu cầu theo người/ngày/loại để tính quota ngày và thống kê; ngày do Server tính theo múi giờ
--     của Server và truyền vào (không phụ thuộc múi giờ của MySQL).
--   * ai_document_index: trạng thái nạp từng tài liệu vào Qdrant. Chỉ phản ánh kết quả workflow trả về.
--
USE studyconnect;

CREATE TABLE IF NOT EXISTS ai_conversations (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(120) NOT NULL,
    context_type VARCHAR(32) NULL,
    context_id BIGINT UNSIGNED NULL,
    context_name VARCHAR(255) NULL,
    message_count INT UNSIGNED NOT NULL DEFAULT 0,
    last_preview VARCHAR(200) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_conversations_user (user_id, updated_at),
    CONSTRAINT fk_ai_conversations_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_messages (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT UNSIGNED NOT NULL,
    role ENUM('USER', 'ASSISTANT') NOT NULL,
    content MEDIUMTEXT NOT NULL,
    status ENUM('PENDING', 'COMPLETED', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'COMPLETED',
    job_id BIGINT UNSIGNED NULL,
    analysis VARCHAR(16) NULL,
    model VARCHAR(120) NULL,
    sources_json TEXT NULL,
    attachment_type VARCHAR(32) NULL,
    attachment_id BIGINT UNSIGNED NULL,
    attachment_name VARCHAR(255) NULL,
    error_message VARCHAR(500) NULL,
    latency_ms INT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at TIMESTAMP(3) NULL,
    PRIMARY KEY (id),
    KEY idx_ai_messages_conversation (conversation_id, id),
    KEY idx_ai_messages_status (status),
    CONSTRAINT fk_ai_messages_conversation
        FOREIGN KEY (conversation_id) REFERENCES ai_conversations (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_jobs (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    correlation_id CHAR(36) NOT NULL,
    user_id BIGINT UNSIGNED NULL,
    kind VARCHAR(32) NOT NULL,
    status ENUM('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'QUEUED',
    conversation_id BIGINT UNSIGNED NULL,
    message_id BIGINT UNSIGNED NULL,
    target_type VARCHAR(32) NULL,
    target_id BIGINT UNSIGNED NULL,
    attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
    error_code VARCHAR(32) NULL,
    error_message VARCHAR(500) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    started_at TIMESTAMP(3) NULL,
    finished_at TIMESTAMP(3) NULL,
    latency_ms INT UNSIGNED NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_jobs_correlation (correlation_id),
    KEY idx_ai_jobs_status (status, created_at),
    KEY idx_ai_jobs_user (user_id, created_at),
    KEY idx_ai_jobs_kind (kind, created_at),
    KEY idx_ai_jobs_target (target_type, target_id),
    CONSTRAINT fk_ai_jobs_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT fk_ai_jobs_conversation
        FOREIGN KEY (conversation_id) REFERENCES ai_conversations (id) ON DELETE SET NULL,
    CONSTRAINT fk_ai_jobs_message
        FOREIGN KEY (message_id) REFERENCES ai_messages (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_usage (
    user_id BIGINT UNSIGNED NOT NULL,
    usage_date DATE NOT NULL,
    kind VARCHAR(32) NOT NULL,
    requests INT UNSIGNED NOT NULL DEFAULT 0,
    succeeded INT UNSIGNED NOT NULL DEFAULT 0,
    failed INT UNSIGNED NOT NULL DEFAULT 0,
    cancelled INT UNSIGNED NOT NULL DEFAULT 0,
    total_latency_ms BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, usage_date, kind),
    KEY idx_ai_usage_date (usage_date, kind),
    CONSTRAINT fk_ai_usage_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_document_index (
    source_type VARCHAR(32) NOT NULL,
    source_id BIGINT UNSIGNED NOT NULL,
    status ENUM('PENDING', 'INDEXING', 'INDEXED', 'FAILED', 'REMOVED') NOT NULL DEFAULT 'PENDING',
    chunks INT UNSIGNED NULL,
    pages INT UNSIGNED NULL,
    ocr_pages INT UNSIGNED NULL,
    characters INT UNSIGNED NULL,
    attempts INT UNSIGNED NOT NULL DEFAULT 0,
    error_message VARCHAR(500) NULL,
    requested_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    indexed_at TIMESTAMP(3) NULL,
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (source_type, source_id),
    KEY idx_ai_document_index_status (status, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO schema_migrations (version, description)
VALUES (13, 'ai_conversations, ai_messages, ai_jobs, ai_usage, ai_document_index')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;
