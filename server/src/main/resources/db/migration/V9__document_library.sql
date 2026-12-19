-- V9 (G4): Thư viện tài liệu.
-- CHƯA ÁP DỤNG TỰ ĐỘNG: chủ dự án xác nhận rồi chạy thủ công trên database đang dùng (cần V6 và V8 trước).
-- Chỉ tạo bảng mới; không sửa, xóa hay truncate bảng/dữ liệu có sẵn.
-- Tệp nằm trong storage.library.dir với tên UUID; bảng chỉ lưu tên lưu trữ, không lưu đường dẫn tuyệt đối.
-- Sao lưu database trước khi áp dụng. Không chạm bảng AI.
USE studyconnect;

CREATE TABLE IF NOT EXISTS documents (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    uploader_id BIGINT UNSIGNED NOT NULL,
    client_request_id VARCHAR(64) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000) NULL,
    subject VARCHAR(100) NOT NULL,
    file_kind ENUM('PDF', 'WORD', 'SLIDE', 'SHEET', 'TEXT', 'IMAGE') NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    extension VARCHAR(10) NOT NULL,
    mime_type VARCHAR(150) NOT NULL,
    size_bytes BIGINT UNSIGNED NOT NULL,
    sha256 CHAR(64) NOT NULL,
    stored_name VARCHAR(80) NOT NULL,
    visibility ENUM('PUBLIC', 'STUDY_GROUP') NOT NULL DEFAULT 'PUBLIC',
    study_group_id BIGINT UNSIGNED NULL,
    status ENUM('ACTIVE', 'HIDDEN', 'DELETED') NOT NULL DEFAULT 'ACTIVE',
    download_count INT UNSIGNED NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted_at TIMESTAMP NULL,
    deleted_by BIGINT UNSIGNED NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_documents_stored_name (stored_name),
    UNIQUE KEY uq_documents_request (uploader_id, client_request_id),
    KEY idx_documents_listing (status, visibility, created_at),
    KEY idx_documents_group (study_group_id, status, created_at),
    KEY idx_documents_subject (subject),
    KEY idx_documents_kind (file_kind, status),
    CONSTRAINT fk_documents_uploader FOREIGN KEY (uploader_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_documents_study_group FOREIGN KEY (study_group_id) REFERENCES study_groups (id) ON DELETE RESTRICT,
    CONSTRAINT fk_documents_deleted_by FOREIGN KEY (deleted_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT chk_documents_group CHECK (
        (visibility = 'PUBLIC' AND study_group_id IS NULL)
        OR (visibility = 'STUDY_GROUP' AND study_group_id IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_reports (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    document_id BIGINT UNSIGNED NOT NULL,
    reporter_id BIGINT UNSIGNED NOT NULL,
    reason ENUM('SPAM', 'COPYRIGHT', 'INAPPROPRIATE', 'WRONG_INFO', 'OTHER') NOT NULL,
    detail VARCHAR(1000) NULL,
    status ENUM('OPEN', 'RESOLVED', 'DISMISSED') NOT NULL DEFAULT 'OPEN',
    open_flag TINYINT GENERATED ALWAYS AS (IF(status = 'OPEN', 1, NULL)) STORED,
    resolution_note VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_document_reports_open (document_id, reporter_id, open_flag),
    KEY idx_document_reports_status (status, created_at),
    CONSTRAINT fk_document_reports_document FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
