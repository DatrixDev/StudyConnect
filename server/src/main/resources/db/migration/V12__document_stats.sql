-- V12 (Giai đoạn 3): thống kê tài liệu, chống tự tăng lượt tải/xem, quota tải lên, phát hiện trùng SHA-256.
--
-- CHƯA ÁP DỤNG TỰ ĐỘNG: chủ dự án sao lưu database rồi chạy thủ công, sau V11.
-- Server dùng cú pháp INSERT ... VALUES (...) AS alias cho quota (MySQL >= 8.0.19; VPS chạy 8.4). Chạy lại file này an toàn (CREATE ... IF NOT EXISTS; cột/index chỉ thêm khi chưa có).
--
-- Nguyên tắc:
--   * Chỉ thêm bảng, thêm một cột có giá trị mặc định (documents.view_count) và thêm index.
--     KHÔNG xóa hay sửa dữ liệu có sẵn. Server bản cũ vẫn chạy được (nó không đọc cột/bảng mới).
--   * document_downloads / document_views lưu từng lượt tải/xem. Cột counted = 1 nghĩa là lượt được tính:
--     không phải người tải lên, mỗi người chỉ được tính 1 lần cho mỗi tài liệu trong 24 giờ.
--     Thời điểm do MySQL ghi (DEFAULT CURRENT_TIMESTAMP) và so sánh bằng NOW() - INTERVAL,
--     nên không phụ thuộc múi giờ của JDBC.
--   * documents.download_count giữ nguyên giá trị cũ; từ V12 chỉ tăng khi lượt tải được tính.
--   * document_quotas chỉ lưu quota riêng của từng người; không có dòng nghĩa là dùng mặc định trong cấu hình Server.
--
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

-- documents.view_count: MySQL không có ADD COLUMN IF NOT EXISTS, nên kiểm tra information_schema trước.
SET @studyconnect_v12_sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'documents' AND COLUMN_NAME = 'view_count') = 0,
    'ALTER TABLE documents ADD COLUMN view_count INT UNSIGNED NOT NULL DEFAULT 0 AFTER download_count',
    'DO 0');
PREPARE studyconnect_v12_statement FROM @studyconnect_v12_sql;
EXECUTE studyconnect_v12_statement;
DEALLOCATE PREPARE studyconnect_v12_statement;

-- Tìm tài liệu trùng theo SHA-256.
SET @studyconnect_v12_sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'documents' AND INDEX_NAME = 'idx_documents_sha256') = 0,
    'ALTER TABLE documents ADD INDEX idx_documents_sha256 (sha256, status)',
    'DO 0');
PREPARE studyconnect_v12_statement FROM @studyconnect_v12_sql;
EXECUTE studyconnect_v12_statement;
DEALLOCATE PREPARE studyconnect_v12_statement;

-- Thống kê theo người tải lên (quota, bảng xếp hạng).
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
