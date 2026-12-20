














USE studyconnect;

CREATE TABLE IF NOT EXISTS document_downloads (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    document_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    counted TINYINT(1) NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_document_downloads_dedupe (document_id, user_id, counted, created_at),
    KEY idx_document_downloads_period (counted, created_at, document_id),
    KEY idx_document_downloads_user (user_id, counted, created_at),
    CONSTRAINT fk_document_downloads_document
        FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_downloads_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_views (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    document_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    counted TINYINT(1) NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_document_views_dedupe (document_id, user_id, counted, created_at),
    KEY idx_document_views_period (counted, created_at, document_id),
    KEY idx_document_views_user (user_id, counted, created_at),
    CONSTRAINT fk_document_views_document
        FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_views_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_quotas (
    user_id BIGINT UNSIGNED NOT NULL,
    max_total_mb INT UNSIGNED NULL,
    max_daily_uploads INT UNSIGNED NULL,
    note VARCHAR(500) NULL,
    updated_by BIGINT UNSIGNED NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_document_quotas_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_quotas_updated_by
        FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE SET NULL
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;


SET @studyconnect_v12_sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'documents' AND COLUMN_NAME = 'view_count') = 0,
    'ALTER TABLE documents ADD COLUMN view_count INT UNSIGNED NOT NULL DEFAULT 0 AFTER download_count',
    'DO 0');
PREPARE studyconnect_v12_statement FROM @studyconnect_v12_sql;
EXECUTE studyconnect_v12_statement;
DEALLOCATE PREPARE studyconnect_v12_statement;


SET @studyconnect_v12_sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'documents' AND INDEX_NAME = 'idx_documents_sha256') = 0,
    'ALTER TABLE documents ADD INDEX idx_documents_sha256 (sha256, status)',
    'DO 0');
PREPARE studyconnect_v12_statement FROM @studyconnect_v12_sql;
EXECUTE studyconnect_v12_statement;
DEALLOCATE PREPARE studyconnect_v12_statement;


SET @studyconnect_v12_sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'documents' AND INDEX_NAME = 'idx_documents_uploader_stats') = 0,
    'ALTER TABLE documents ADD INDEX idx_documents_uploader_stats (uploader_id, status, created_at)',
    'DO 0');
PREPARE studyconnect_v12_statement FROM @studyconnect_v12_sql;
EXECUTE studyconnect_v12_statement;
DEALLOCATE PREPARE studyconnect_v12_statement;
SET @studyconnect_v12_sql = NULL;

INSERT INTO schema_migrations (version, description)
VALUES (12, 'document_downloads, document_views, document_quotas, documents.view_count')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;
