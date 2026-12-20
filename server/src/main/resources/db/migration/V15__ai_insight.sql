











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
