-- V15 (Giai đoạn 6): Nexora hỗ trợ quản trị — đề xuất kiểm duyệt và báo cáo phân tích bảo mật.
--
-- CHƯA ÁP DỤNG TỰ ĐỘNG: chủ dự án sao lưu database rồi chạy thủ công, sau V14.
-- Chạy lại file này an toàn (CREATE TABLE IF NOT EXISTS; dòng schema_migrations dùng ON DUPLICATE KEY).
--
-- Nguyên tắc:
--   * Chỉ thêm bảng mới. KHÔNG sửa bảng hoặc dữ liệu có sẵn; Server bản cũ không đọc các bảng này.
--   * AI chỉ đề xuất. Quyết định của kiểm duyệt viên vẫn nằm ở content_reports / moderation_actions (V11) và được
--     đối chiếu với đề xuất theo report_id khi đọc; bảng này không thay thế lịch sử kiểm duyệt.
--   * ai_security_reports.findings_json là các phát hiện do Server tính bằng luật (đã che mọi chuỗi giống bí mật),
--     đúng dữ liệu đã gửi cho model, để đối chiếu báo cáo AI với số liệu thật.
--
USE studyconnect;

CREATE TABLE IF NOT EXISTS ai_moderation_reviews (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    report_id BIGINT UNSIGNED NOT NULL,
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    requested_by BIGINT UNSIGNED NULL,
    status ENUM('PENDING', 'READY', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
    category VARCHAR(20) NULL,
    severity VARCHAR(10) NULL,
    confidence TINYINT UNSIGNED NULL,
    summary VARCHAR(1000) NULL,
    explanation TEXT NULL,
    suggested_action VARCHAR(12) NULL,
    signals_json TEXT NULL,
    coverage VARCHAR(10) NULL,
    model VARCHAR(120) NULL,
    error_message VARCHAR(500) NULL,
    job_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at TIMESTAMP(3) NULL,
    PRIMARY KEY (id),
    KEY idx_ai_moderation_reviews_report (report_id, created_at),
    KEY idx_ai_moderation_reviews_status (status, created_at),
    KEY idx_ai_moderation_reviews_requester (requested_by, created_at),
    CONSTRAINT fk_ai_moderation_reviews_report
        FOREIGN KEY (report_id) REFERENCES content_reports (id) ON DELETE CASCADE,
    CONSTRAINT fk_ai_moderation_reviews_requester
        FOREIGN KEY (requested_by) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_security_reports (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    requested_by BIGINT UNSIGNED NULL,
    requested_by_name VARCHAR(100) NULL,
    window_hours SMALLINT UNSIGNED NOT NULL,
    status ENUM('PENDING', 'READY', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
    findings_json MEDIUMTEXT NOT NULL,
    finding_count INT UNSIGNED NOT NULL DEFAULT 0,
    risk_level VARCHAR(10) NULL,
    content MEDIUMTEXT NULL,
    model VARCHAR(120) NULL,
    error_message VARCHAR(500) NULL,
    job_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at TIMESTAMP(3) NULL,
    PRIMARY KEY (id),
    KEY idx_ai_security_reports_created (created_at),
    KEY idx_ai_security_reports_status (status, created_at),
    CONSTRAINT fk_ai_security_reports_requester
        FOREIGN KEY (requested_by) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO schema_migrations (version, description)
VALUES (15, 'ai_moderation_reviews, ai_security_reports')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;
