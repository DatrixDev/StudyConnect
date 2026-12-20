
















USE studyconnect;


CREATE TABLE IF NOT EXISTS content_reports (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    target_type ENUM('POST', 'COMMENT', 'DOCUMENT', 'USER') NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,

    target_owner_id BIGINT UNSIGNED NULL,
    reporter_id BIGINT UNSIGNED NOT NULL,
    reason ENUM('SPAM', 'INAPPROPRIATE', 'HARASSMENT', 'SCAM', 'COPYRIGHT', 'MALWARE', 'MISINFORMATION', 'OTHER')
        NOT NULL,
    detail VARCHAR(1000) NULL,
    status ENUM('PENDING', 'IN_REVIEW', 'RESOLVED', 'DISMISSED') NOT NULL DEFAULT 'PENDING',

    open_flag TINYINT GENERATED ALWAYS AS (IF(status IN ('PENDING', 'IN_REVIEW'), 1, NULL)) STORED,
    assigned_to BIGINT UNSIGNED NULL,
    resolution_note VARCHAR(500) NULL,
    resolved_by BIGINT UNSIGNED NULL,
    legacy_document_report_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP NULL,
    CONSTRAINT uk_content_reports_open UNIQUE (target_type, target_id, reporter_id, open_flag),
    CONSTRAINT uk_content_reports_legacy UNIQUE (legacy_document_report_id),
    CONSTRAINT fk_content_reports_reporter
        FOREIGN KEY (reporter_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_content_reports_owner
        FOREIGN KEY (target_owner_id) REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT fk_content_reports_assigned
        FOREIGN KEY (assigned_to) REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT fk_content_reports_resolved_by
        FOREIGN KEY (resolved_by) REFERENCES users(id) ON DELETE SET NULL,
    INDEX idx_content_reports_status (status, created_at),
    INDEX idx_content_reports_target (target_type, target_id, status),
    INDEX idx_content_reports_reporter (reporter_id, created_at),
    INDEX idx_content_reports_owner (target_owner_id, status)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS moderation_actions (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    actor_user_id BIGINT UNSIGNED NULL,
    actor_name VARCHAR(100) NULL,
    action VARCHAR(40) NOT NULL,
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    target_user_id BIGINT UNSIGNED NULL,
    report_id BIGINT UNSIGNED NULL,
    reason VARCHAR(500) NULL,
    detail VARCHAR(500) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_moderation_actions_actor
        FOREIGN KEY (actor_user_id) REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT fk_moderation_actions_target_user
        FOREIGN KEY (target_user_id) REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT fk_moderation_actions_report
        FOREIGN KEY (report_id) REFERENCES content_reports(id) ON DELETE SET NULL,
    INDEX idx_moderation_actions_created (created_at),
    INDEX idx_moderation_actions_target (target_type, target_id),
    INDEX idx_moderation_actions_target_user (target_user_id, created_at),
    INDEX idx_moderation_actions_actor (actor_user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS user_restrictions (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    permission_code VARCHAR(60) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    report_id BIGINT UNSIGNED NULL,
    created_by BIGINT UNSIGNED NULL,
    starts_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NULL,
    status ENUM('ACTIVE', 'LIFTED', 'EXPIRED') NOT NULL DEFAULT 'ACTIVE',
    lifted_by BIGINT UNSIGNED NULL,
    lifted_at TIMESTAMP NULL,
    lift_reason VARCHAR(500) NULL,
    CONSTRAINT fk_user_restrictions_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_user_restrictions_permission
        FOREIGN KEY (permission_code) REFERENCES permissions(code) ON UPDATE CASCADE,
    CONSTRAINT fk_user_restrictions_report
        FOREIGN KEY (report_id) REFERENCES content_reports(id) ON DELETE SET NULL,
    CONSTRAINT fk_user_restrictions_created_by
        FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT fk_user_restrictions_lifted_by
        FOREIGN KEY (lifted_by) REFERENCES users(id) ON DELETE SET NULL,
    INDEX idx_user_restrictions_user (user_id, status, expires_at),
    INDEX idx_user_restrictions_status (status, expires_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;


INSERT INTO content_reports (target_type, target_id, target_owner_id, reporter_id, reason, detail, status,
                             resolution_note, legacy_document_report_id, created_at, resolved_at)
SELECT 'DOCUMENT', r.document_id, d.uploader_id, r.reporter_id,
       CASE r.reason WHEN 'WRONG_INFO' THEN 'MISINFORMATION' ELSE r.reason END,
       r.detail,
       CASE r.status WHEN 'OPEN' THEN 'PENDING' ELSE r.status END,
       r.resolution_note, r.id, r.created_at, r.resolved_at
  FROM document_reports r
  JOIN documents d ON d.id = r.document_id
ON DUPLICATE KEY UPDATE legacy_document_report_id = content_reports.legacy_document_report_id;

INSERT INTO schema_migrations (version, description)
VALUES (11, 'content_reports, moderation_actions, user_restrictions')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;
