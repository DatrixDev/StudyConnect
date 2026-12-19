CREATE DATABASE IF NOT EXISTS studyconnect
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE studyconnect;

-- ==============================
-- BẢNG NGƯỜI DÙNGG
-- ==============================

CREATE TABLE IF NOT EXISTS users (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    username VARCHAR(50) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(255) NOT NULL,
    avatar_url VARCHAR(500),

    role ENUM('USER', 'ADMIN') NOT NULL DEFAULT 'USER',
    status ENUM('ACTIVE', 'LOCKED') NOT NULL DEFAULT 'ACTIVE',

    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,
    last_seen DATETIME,

    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE = InnoDB;


-- ==============================
-- BẢNG BÀI ĐĂNG
-- ==============================

CREATE TABLE IF NOT EXISTS posts (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    author_id BIGINT UNSIGNED NOT NULL,

    title VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    subject VARCHAR(100),
    attachment_url VARCHAR(500),

    status ENUM('VISIBLE', 'HIDDEN', 'DELETED')
        NOT NULL DEFAULT 'VISIBLE',

    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_posts_author
        FOREIGN KEY (author_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    INDEX idx_posts_author (author_id),
    INDEX idx_posts_subject (subject),
    INDEX idx_posts_created_at (created_at)
) ENGINE = InnoDB;


-- ==============================
-- BẢNG LƯỢT THÍCH BÀI VIẾT
-- ==============================

CREATE TABLE IF NOT EXISTS post_likes (
    post_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (post_id, user_id),

    CONSTRAINT fk_post_likes_post
        FOREIGN KEY (post_id)
        REFERENCES posts(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_post_likes_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    INDEX idx_post_likes_user (user_id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;


-- ==============================
-- BẢNG BÌNH LUẬN
-- ==============================

CREATE TABLE IF NOT EXISTS comments (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    post_id BIGINT UNSIGNED NOT NULL,
    author_id BIGINT UNSIGNED NOT NULL,

    /*
     * NULL: bình luận trực tiếp vào bài viết.
     * Có giá trị: trả lời một bình luận khác.
     */
    parent_comment_id BIGINT UNSIGNED NULL,

    content TEXT NOT NULL,

    status ENUM('VISIBLE', 'HIDDEN', 'DELETED')
        NOT NULL DEFAULT 'VISIBLE',

    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_comments_post
        FOREIGN KEY (post_id)
        REFERENCES posts(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_comments_author
        FOREIGN KEY (author_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_comments_parent
        FOREIGN KEY (parent_comment_id)
        REFERENCES comments(id)
        ON DELETE CASCADE,

    INDEX idx_comments_post (post_id),
    INDEX idx_comments_author (author_id),
    INDEX idx_comments_parent (parent_comment_id),
    INDEX idx_comments_created_at (created_at)
) ENGINE = InnoDB;


-- ==============================
-- BẢNG TIN NHẮN
-- ==============================

CREATE TABLE IF NOT EXISTS messages (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    client_message_id VARCHAR(36) NOT NULL,
    sender_id BIGINT UNSIGNED NOT NULL,
    receiver_id BIGINT UNSIGNED NOT NULL,
    content TEXT NOT NULL,
    delivery_mode VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    delivered_at TIMESTAMP NULL,
    read_at TIMESTAMP NULL,

    CONSTRAINT fk_messages_sender
        FOREIGN KEY (sender_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_messages_receiver
        FOREIGN KEY (receiver_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT uk_messages_client_message_id UNIQUE (client_message_id),
    INDEX idx_messages_conversation (
        sender_id,
        receiver_id,
        created_at
    ),
    INDEX idx_messages_receiver_status (receiver_id, status)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- ==============================
-- BẢNG ATTACHMENT CHO BÀI ĐĂNG
-- ==============================

CREATE TABLE IF NOT EXISTS post_attachments (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    post_id BIGINT UNSIGNED NULL,
    uploader_id BIGINT UNSIGNED NOT NULL,

    original_name VARCHAR(255) NOT NULL,
    stored_name VARCHAR(255) NOT NULL,
    mime_type VARCHAR(100) NOT NULL,

    attachment_type ENUM(
        'IMAGE',
        'DOCUMENT'
    ) NOT NULL,

    size_bytes BIGINT UNSIGNED NOT NULL,
    storage_path VARCHAR(500) NOT NULL,

    status ENUM(
        'TEMPORARY',
        'ACTIVE',
        'DELETED'
    ) NOT NULL DEFAULT 'TEMPORARY',

    created_at DATETIME NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_post_attachments_post
        FOREIGN KEY (post_id)
        REFERENCES posts(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_post_attachments_uploader
        FOREIGN KEY (uploader_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    INDEX idx_post_attachments_post(post_id),
    INDEX idx_post_attachments_uploader(uploader_id),
    INDEX idx_post_attachments_status(status)
) ENGINE = InnoDB;


-- ==============================
-- THEO DÕI, THÔNG BÁO, LỊCH SỬ CUỘC GỌI (giống V5)
-- ==============================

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

-- ===== V6 (G1): Hội thoại nhóm — giống db/migration/V6__group_conversations.sql =====
-- Một hội thoại nhóm. Nhóm học tập (G3) liên kết 1–1 tới bảng này và dùng chung danh sách
-- thành viên chat_group_members, nên không có hai danh sách thành viên độc lập.
CREATE TABLE IF NOT EXISTS chat_groups (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    name VARCHAR(100) NOT NULL,
    owner_id BIGINT UNSIGNED NOT NULL,
    created_by BIGINT UNSIGNED NOT NULL,
    -- UUID do Client sinh khi tạo nhóm; gửi lại cùng mã không tạo nhóm thứ hai.
    create_request_id VARCHAR(36) NULL,
    status ENUM('ACTIVE', 'DISBANDED') NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    -- RESTRICT: không xóa người dùng đang sở hữu/tạo nhóm làm mất dữ liệu của thành viên khác.
    CONSTRAINT fk_chat_groups_owner
        FOREIGN KEY (owner_id)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_chat_groups_creator
        FOREIGN KEY (created_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_chat_groups_create_request UNIQUE (created_by, create_request_id),
    INDEX idx_chat_groups_owner (owner_id),
    INDEX idx_chat_groups_status (status, updated_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Nguồn quyền thành viên duy nhất cho chat nhóm (và nhóm học tập liên kết).
-- Chỉ status = 'ACTIVE' có quyền đọc/gửi/nhận sự kiện. Rời/bị xóa giữ dòng để lưu lịch sử,
-- mất quyền truy cập ngay. visible_from_message_id: thành viên chỉ đọc tin có id lớn hơn mốc này.
CREATE TABLE IF NOT EXISTS chat_group_members (
    group_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,

    role ENUM('OWNER', 'ADMIN', 'MEMBER') NOT NULL DEFAULT 'MEMBER',
    status ENUM('ACTIVE', 'LEFT', 'REMOVED') NOT NULL DEFAULT 'ACTIVE',

    joined_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    left_at TIMESTAMP NULL,
    added_by BIGINT UNSIGNED NULL,

    visible_from_message_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    last_delivered_message_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    last_read_message_id BIGINT UNSIGNED NOT NULL DEFAULT 0,

    PRIMARY KEY (group_id, user_id),

    CONSTRAINT fk_chat_group_members_group
        FOREIGN KEY (group_id)
        REFERENCES chat_groups(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_chat_group_members_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_chat_group_members_added_by
        FOREIGN KEY (added_by)
        REFERENCES users(id)
        ON DELETE SET NULL,

    -- Danh sách nhóm của một người dùng và kiểm tra quyền theo user.
    INDEX idx_chat_group_members_user (user_id, status),
    -- Danh sách thành viên đang hoạt động của một nhóm.
    INDEX idx_chat_group_members_group_status (group_id, status)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Tin nhắn nhóm. Khóa chống trùng là (sender_id, client_message_id): mã do Client sinh chỉ có
-- ý nghĩa cùng danh tính người gửi; Server còn kiểm tra group_id khi gửi lại.
CREATE TABLE IF NOT EXISTS chat_group_messages (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    group_id BIGINT UNSIGNED NOT NULL,
    sender_id BIGINT UNSIGNED NOT NULL,
    client_message_id VARCHAR(36) NOT NULL,
    message_type ENUM('TEXT', 'SYSTEM') NOT NULL DEFAULT 'TEXT',
    content TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_chat_group_messages_group
        FOREIGN KEY (group_id)
        REFERENCES chat_groups(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_chat_group_messages_sender
        FOREIGN KEY (sender_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT uk_chat_group_messages_sender_client UNIQUE (sender_id, client_message_id),
    -- Lịch sử phân trang theo nhóm (id giảm dần) và đếm chưa đọc (id > mốc đọc).
    INDEX idx_chat_group_messages_group (group_id, id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- ===== V7 (G2): Cuộc gọi nhóm — giống db/migration/V7__group_calls.sql =====
CREATE TABLE IF NOT EXISTS group_calls (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    call_id VARCHAR(36) NOT NULL,
    group_id BIGINT UNSIGNED NOT NULL,
    -- SET NULL: giữ lịch sử nhóm khi tài khoản người bắt đầu bị xóa.
    started_by BIGINT UNSIGNED NULL,
    call_type VARCHAR(10) NOT NULL,
    status ENUM('ACTIVE', 'ENDED') NOT NULL DEFAULT 'ACTIVE',
    max_participants TINYINT UNSIGNED NOT NULL,
    peak_participants TINYINT UNSIGNED NOT NULL DEFAULT 1,
    started_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ended_at TIMESTAMP NULL,
    end_reason VARCHAR(30) NULL,

    CONSTRAINT uk_group_calls_call_id UNIQUE (call_id),

    CONSTRAINT fk_group_calls_group
        FOREIGN KEY (group_id)
        REFERENCES chat_groups(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_group_calls_starter
        FOREIGN KEY (started_by)
        REFERENCES users(id)
        ON DELETE SET NULL,

    -- Lịch sử theo nhóm (mới nhất trước) và danh sách đang diễn ra cho quản trị.
    INDEX idx_group_calls_group (group_id, started_at),
    INDEX idx_group_calls_status (status, started_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Một dòng cho mỗi thành viên được mời; cập nhật khi tham gia/rời/từ chối/bỏ lỡ.
CREATE TABLE IF NOT EXISTS group_call_participants (
    call_id VARCHAR(36) NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,

    result ENUM('INVITED', 'JOINED', 'DECLINED', 'MISSED', 'LEFT', 'REMOVED') NOT NULL DEFAULT 'INVITED',
    joined_at TIMESTAMP NULL,
    left_at TIMESTAMP NULL,
    duration_seconds INT UNSIGNED NOT NULL DEFAULT 0,
    leave_reason VARCHAR(30) NULL,

    PRIMARY KEY (call_id, user_id),

    CONSTRAINT fk_group_call_participants_call
        FOREIGN KEY (call_id)
        REFERENCES group_calls(call_id)
        ON DELETE CASCADE,

    CONSTRAINT fk_group_call_participants_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    -- "Lịch sử cuộc gọi nhóm của tôi" chỉ gồm các cuộc mình được mời.
    INDEX idx_group_call_participants_user (user_id, call_id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- ===== V8 (G3): Nhóm học tập — giống db/migration/V8__study_groups.sql =====
-- Thông tin nhóm học tập. Tên, chủ nhóm, trạng thái và DANH SÁCH THÀNH VIÊN lấy từ nhóm chat
-- liên kết (chat_groups / chat_group_members) — nguồn quyền duy nhất, không có bảng thành viên riêng.
-- Mỗi nhóm chat liên kết tối đa một nhóm học tập; nhóm chat thường không bắt buộc có dòng ở đây.
CREATE TABLE IF NOT EXISTS study_groups (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    chat_group_id BIGINT UNSIGNED NOT NULL,
    description VARCHAR(1000) NULL,
    subject VARCHAR(100) NOT NULL,
    group_type ENUM('SUBJECT', 'CLASS', 'TOPIC') NOT NULL DEFAULT 'SUBJECT',
    -- PUBLIC: ai cũng tìm thấy, tham gia tự do hoặc chờ duyệt. PRIVATE: chỉ qua lời mời,
    -- không xuất hiện trong tìm kiếm với người ngoài.
    visibility ENUM('PUBLIC', 'PRIVATE') NOT NULL DEFAULT 'PUBLIC',
    join_policy ENUM('OPEN', 'APPROVAL', 'INVITE_ONLY') NOT NULL DEFAULT 'APPROVAL',
    created_by BIGINT UNSIGNED NOT NULL,

    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uk_study_groups_chat_group UNIQUE (chat_group_id),

    CONSTRAINT fk_study_groups_chat_group
        FOREIGN KEY (chat_group_id)
        REFERENCES chat_groups(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_groups_creator
        FOREIGN KEY (created_by)
        REFERENCES users(id)
        ON DELETE RESTRICT,

    INDEX idx_study_groups_visibility (visibility, updated_at),
    INDEX idx_study_groups_subject (subject),
    INDEX idx_study_groups_type (group_type, visibility)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Yêu cầu tham gia (REQUEST, người dùng gửi) và lời mời (INVITE, chủ nhóm/quản trị viên gửi).
-- Mỗi người chỉ có tối đa một yêu cầu/lời mời PENDING cho một nhóm (pending_flag NULL khi đã xử lý,
-- nên nhiều dòng lịch sử đã xử lý không vi phạm khóa duy nhất).
CREATE TABLE IF NOT EXISTS study_group_requests (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    study_group_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('REQUEST', 'INVITE') NOT NULL,
    status ENUM('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
    message VARCHAR(500) NULL,
    created_by BIGINT UNSIGNED NOT NULL,
    decided_by BIGINT UNSIGNED NULL,

    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMP NULL,

    pending_flag TINYINT
        GENERATED ALWAYS AS (IF(status = 'PENDING', 1, NULL)) STORED,

    CONSTRAINT uk_study_group_requests_pending UNIQUE (study_group_id, user_id, pending_flag),

    CONSTRAINT fk_study_group_requests_group
        FOREIGN KEY (study_group_id)
        REFERENCES study_groups(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_group_requests_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_group_requests_creator
        FOREIGN KEY (created_by)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_group_requests_decider
        FOREIGN KEY (decided_by)
        REFERENCES users(id)
        ON DELETE SET NULL,

    INDEX idx_study_group_requests_user (user_id, status),
    INDEX idx_study_group_requests_group (study_group_id, status, created_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Bài thảo luận của nhóm học tập. Bảng riêng, không dùng bảng posts của Bảng tin, nên nội dung
-- nhóm (kể cả nhóm riêng tư) không thể lọt vào Bảng tin hay tìm kiếm bài viết công khai.
-- parent_id: trả lời một bài (một cấp). (author_id, client_request_id) chống đăng trùng khi gửi lại.
CREATE TABLE IF NOT EXISTS study_group_posts (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    study_group_id BIGINT UNSIGNED NOT NULL,
    author_id BIGINT UNSIGNED NOT NULL,
    parent_id BIGINT UNSIGNED NULL,
    client_request_id VARCHAR(36) NOT NULL,
    content TEXT NOT NULL,
    status ENUM('ACTIVE', 'DELETED') NOT NULL DEFAULT 'ACTIVE',
    deleted_by BIGINT UNSIGNED NULL,

    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uk_study_group_posts_request UNIQUE (author_id, client_request_id),

    CONSTRAINT fk_study_group_posts_group
        FOREIGN KEY (study_group_id)
        REFERENCES study_groups(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_group_posts_author
        FOREIGN KEY (author_id)
        REFERENCES users(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_group_posts_parent
        FOREIGN KEY (parent_id)
        REFERENCES study_group_posts(id)
        ON DELETE CASCADE,

    CONSTRAINT fk_study_group_posts_deleted_by
        FOREIGN KEY (deleted_by)
        REFERENCES users(id)
        ON DELETE SET NULL,

    INDEX idx_study_group_posts_group (study_group_id, status, parent_id, id),
    INDEX idx_study_group_posts_parent (parent_id, status, id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- ===== V9 (G4): Thư viện tài liệu — giống db/migration/V9__document_library.sql =====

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

-- ==============================
-- NEXORA AI: TỆP ĐÍNH KÈM (giống V4__ai_chat_attachments.sql)
-- ==============================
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
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ==============================
-- PHÂN QUYỀN RBAC, AUDIT, BẢO MẬT (giống V10__rbac_audit_security.sql)
-- ==============================

CREATE TABLE IF NOT EXISTS schema_migrations (
    version INT UNSIGNED NOT NULL,
    description VARCHAR(200) NOT NULL,
    applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (version)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Vai trò. rank_level dùng để chống leo thang quyền: người thao tác chỉ gán được vai trò
-- có rank_level không vượt quá vai trò cao nhất của chính mình.
CREATE TABLE IF NOT EXISTS roles (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500) NULL,
    rank_level SMALLINT UNSIGNED NOT NULL,
    is_system BOOLEAN NOT NULL DEFAULT FALSE,
    status ENUM('ACTIVE', 'DISABLED') NOT NULL DEFAULT 'ACTIVE',
    created_by BIGINT UNSIGNED NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL
        DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_roles_code UNIQUE (code),
    CONSTRAINT fk_roles_created_by
        FOREIGN KEY (created_by)
        REFERENCES users(id)
        ON DELETE SET NULL
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Danh mục quyền. Mã quyền khớp enum com.studyconnect.common.protocol.Permission.
CREATE TABLE IF NOT EXISTS permissions (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(60) NOT NULL,
    category ENUM('USER', 'MODERATION', 'ADMIN', 'SYSTEM') NOT NULL,
    description VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_permissions_code UNIQUE (code)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS role_permissions (
    role_id BIGINT UNSIGNED NOT NULL,
    permission_id BIGINT UNSIGNED NOT NULL,
    granted_by BIGINT UNSIGNED NULL,
    granted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_permissions_role
        FOREIGN KEY (role_id)
        REFERENCES roles(id)
        ON DELETE CASCADE,
    CONSTRAINT fk_role_permissions_permission
        FOREIGN KEY (permission_id)
        REFERENCES permissions(id)
        ON DELETE CASCADE,
    CONSTRAINT fk_role_permissions_granted_by
        FOREIGN KEY (granted_by)
        REFERENCES users(id)
        ON DELETE SET NULL,
    INDEX idx_role_permissions_permission (permission_id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Một người dùng có thể có nhiều vai trò; quyền hiệu lực là hợp các quyền của vai trò ACTIVE.
-- RESTRICT: không xóa được vai trò khi còn người dùng đang giữ.
CREATE TABLE IF NOT EXISTS user_roles (
    user_id BIGINT UNSIGNED NOT NULL,
    role_id BIGINT UNSIGNED NOT NULL,
    assigned_by BIGINT UNSIGNED NULL,
    assigned_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role
        FOREIGN KEY (role_id)
        REFERENCES roles(id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_user_roles_assigned_by
        FOREIGN KEY (assigned_by)
        REFERENCES users(id)
        ON DELETE SET NULL,
    INDEX idx_user_roles_role (role_id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Nhật ký kiểm toán: chỉ ghi thêm. Không lưu mật khẩu, token, secret.
-- actor_name lưu tên tại thời điểm thao tác để vẫn đọc được khi tài khoản đổi tên/bị xóa.
CREATE TABLE IF NOT EXISTS audit_logs (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    actor_user_id BIGINT UNSIGNED NULL,
    actor_type ENUM('USER', 'OPERATOR', 'SYSTEM') NOT NULL,
    actor_name VARCHAR(100) NULL,
    action VARCHAR(60) NOT NULL,
    target_type VARCHAR(30) NULL,
    target_id VARCHAR(64) NULL,
    result ENUM('SUCCESS', 'DENIED', 'FAILED') NOT NULL,
    detail VARCHAR(1000) NULL,
    source_ip VARCHAR(45) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_audit_logs_actor
        FOREIGN KEY (actor_user_id)
        REFERENCES users(id)
        ON DELETE SET NULL,
    INDEX idx_audit_logs_created (created_at),
    INDEX idx_audit_logs_actor (actor_user_id, created_at),
    INDEX idx_audit_logs_action (action, created_at),
    INDEX idx_audit_logs_target (target_type, target_id)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- Chặn sửa/xóa audit_logs ở tầng database (kể cả từ ứng dụng). Hành động ON DELETE SET NULL
-- của khóa ngoại không kích hoạt trigger nên xóa người dùng vẫn hoạt động.
CREATE TRIGGER IF NOT EXISTS trg_audit_logs_no_update
    BEFORE UPDATE ON audit_logs
    FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_logs chi cho phep ghi them';

CREATE TRIGGER IF NOT EXISTS trg_audit_logs_no_delete
    BEFORE DELETE ON audit_logs
    FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_logs chi cho phep ghi them';

-- Sự kiện bảo mật (đăng nhập sai, bị chặn do rate limit, bị từ chối quyền, đổi vai trò...).
-- login_name chỉ lưu tên đăng nhập người dùng gõ (cắt ngắn), không bao giờ lưu mật khẩu.
CREATE TABLE IF NOT EXISTS security_events (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    event_type VARCHAR(40) NOT NULL,
    severity ENUM('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL') NOT NULL,
    user_id BIGINT UNSIGNED NULL,
    login_name VARCHAR(100) NULL,
    source_ip VARCHAR(45) NULL,
    detail VARCHAR(500) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_security_events_user
        FOREIGN KEY (user_id)
        REFERENCES users(id)
        ON DELETE SET NULL,
    INDEX idx_security_events_created (created_at),
    INDEX idx_security_events_type (event_type, created_at),
    INDEX idx_security_events_severity (severity, created_at),
    INDEX idx_security_events_ip (source_ip, created_at)
) ENGINE = InnoDB
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- ===== Dữ liệu khởi tạo =====

INSERT INTO roles (code, name, description, rank_level, is_system) VALUES
    ('USER', 'Người dùng', 'Sử dụng các chức năng học tập và giao tiếp', 10, TRUE),
    ('MODERATOR', 'Kiểm duyệt viên', 'Xử lý báo cáo, kiểm duyệt nội dung, hạn chế quyền người dùng', 40, TRUE),
    ('ADMIN', 'Quản trị viên', 'Quản lý người dùng, nội dung, tài liệu, cuộc gọi và theo dõi hệ thống', 70, TRUE),
    ('SUPER_ADMIN', 'Quản trị viên cấp cao', 'Quản lý vai trò, quyền, cấu hình, sao lưu và bảo mật cấp cao', 100, TRUE)
ON DUPLICATE KEY UPDATE code = roles.code;

INSERT INTO permissions (code, category, description) VALUES
    ('PROFILE_UPDATE', 'USER', 'Sửa hồ sơ cá nhân và ảnh đại diện'),
    ('USER_FOLLOW', 'USER', 'Theo dõi người dùng khác'),
    ('POST_CREATE', 'USER', 'Đăng bài viết và tệp đính kèm'),
    ('POST_UPDATE_OWN', 'USER', 'Sửa bài viết của mình'),
    ('POST_LIKE', 'USER', 'Thích bài viết'),
    ('COMMENT_CREATE', 'USER', 'Bình luận bài viết'),
    ('CONTENT_REPORT', 'USER', 'Báo cáo nội dung vi phạm'),
    ('MESSAGE_SEND', 'USER', 'Gửi tin nhắn 1-1'),
    ('AUDIO_CALL', 'USER', 'Gọi thoại 1-1'),
    ('VIDEO_CALL', 'USER', 'Gọi video 1-1'),
    ('GROUP_CREATE', 'USER', 'Tạo nhóm chat'),
    ('GROUP_MESSAGE_SEND', 'USER', 'Gửi tin nhắn nhóm'),
    ('GROUP_CALL', 'USER', 'Bắt đầu hoặc tham gia cuộc gọi nhóm'),
    ('STUDY_GROUP_CREATE', 'USER', 'Tạo nhóm học tập'),
    ('STUDY_GROUP_POST_CREATE', 'USER', 'Đăng bài thảo luận trong nhóm học tập'),
    ('DOCUMENT_UPLOAD', 'USER', 'Tải tài liệu lên thư viện và sửa tài liệu của mình'),
    ('DOCUMENT_DOWNLOAD', 'USER', 'Tải về và xem trước tài liệu'),
    ('AI_CHAT', 'USER', 'Hỏi đáp với Nexora AI'),
    ('AI_GENERATE_QUIZ', 'USER', 'Tạo đề trắc nghiệm bằng Nexora AI'),
    ('AI_GENERATE_FLASHCARD', 'USER', 'Tạo flashcard bằng Nexora AI'),
    ('CONTENT_MODERATE', 'MODERATION', 'Ẩn, khôi phục, xóa bài viết, bình luận, tài liệu của người khác'),
    ('REPORT_VIEW', 'MODERATION', 'Xem danh sách báo cáo vi phạm'),
    ('REPORT_HANDLE', 'MODERATION', 'Xử lý báo cáo vi phạm'),
    ('USER_WARN', 'MODERATION', 'Cảnh báo người dùng'),
    ('USER_RESTRICT', 'MODERATION', 'Hạn chế quyền của người dùng có thời hạn'),
    ('MODERATION_HISTORY_VIEW', 'MODERATION', 'Xem lịch sử kiểm duyệt'),
    ('DASHBOARD_VIEW', 'ADMIN', 'Xem Dashboard và thống kê'),
    ('USER_VIEW', 'ADMIN', 'Xem danh sách, chi tiết và vai trò người dùng'),
    ('USER_LOCK', 'ADMIN', 'Khóa và mở khóa tài khoản'),
    ('SESSION_MANAGE', 'ADMIN', 'Quản lý phiên đăng nhập, ngắt kết nối Client'),
    ('GROUP_MANAGE', 'ADMIN', 'Quản lý nhóm chat và nhóm học tập'),
    ('DOCUMENT_MANAGE', 'ADMIN', 'Quản lý tài liệu và tệp toàn hệ thống'),
    ('CALL_MANAGE', 'ADMIN', 'Theo dõi và kết thúc cuộc gọi'),
    ('NETWORK_MONITOR', 'ADMIN', 'Theo dõi mạng TCP/UDP'),
    ('AI_MONITOR', 'ADMIN', 'Theo dõi hoạt động Nexora AI'),
    ('SECURITY_VIEW', 'ADMIN', 'Xem sự kiện bảo mật'),
    ('ROLE_MANAGE', 'SYSTEM', 'Gán và thu hồi vai trò'),
    ('PERMISSION_MANAGE', 'SYSTEM', 'Tạo, sửa vai trò và phân quyền'),
    ('ADMIN_ACCOUNT_MANAGE', 'SYSTEM', 'Quản lý tài khoản có vai trò quản trị'),
    ('SYSTEM_CONFIG', 'SYSTEM', 'Thay đổi cấu hình hệ thống'),
    ('BACKUP_MANAGE', 'SYSTEM', 'Sao lưu và khôi phục dữ liệu'),
    ('SECURITY_MANAGE', 'SYSTEM', 'Quản lý bảo mật cấp cao'),
    ('AUDIT_LOG_VIEW', 'SYSTEM', 'Xem nhật ký kiểm toán')
ON DUPLICATE KEY UPDATE code = permissions.code;

-- Quyền mặc định theo nhóm quyền: USER ⊂ MODERATOR ⊂ ADMIN ⊂ SUPER_ADMIN.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p
WHERE r.code = 'USER' AND p.category IN ('USER')
ON DUPLICATE KEY UPDATE granted_at = role_permissions.granted_at;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p
WHERE r.code = 'MODERATOR' AND p.category IN ('USER', 'MODERATION')
ON DUPLICATE KEY UPDATE granted_at = role_permissions.granted_at;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p
WHERE r.code = 'ADMIN' AND p.category IN ('USER', 'MODERATION', 'ADMIN')
ON DUPLICATE KEY UPDATE granted_at = role_permissions.granted_at;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p
WHERE r.code = 'SUPER_ADMIN' AND p.category IN ('USER', 'MODERATION', 'ADMIN', 'SYSTEM')
ON DUPLICATE KEY UPDATE granted_at = role_permissions.granted_at;

-- Chuyển vai trò hiện có: users.role USER/ADMIN -> user_roles. Không ai được nâng lên SUPER_ADMIN.
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u JOIN roles r ON r.code = u.role
ON DUPLICATE KEY UPDATE assigned_at = user_roles.assigned_at;

INSERT INTO schema_migrations (version, description)
VALUES (10, 'RBAC, audit_logs, security_events')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;

-- ==============================
-- BÁO CÁO VI PHẠM, KIỂM DUYỆT, HẠN CHẾ QUYỀN (giống V11__moderation.sql)
-- ==============================

-- Báo cáo vi phạm cho bài viết, bình luận, tài liệu và tài khoản.
CREATE TABLE IF NOT EXISTS content_reports (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    target_type ENUM('POST', 'COMMENT', 'DOCUMENT', 'USER') NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    -- Chủ nội dung tại thời điểm báo cáo (tác giả bài/bình luận, người tải tài liệu, tài khoản bị báo cáo).
    target_owner_id BIGINT UNSIGNED NULL,
    reporter_id BIGINT UNSIGNED NOT NULL,
    reason ENUM('SPAM', 'INAPPROPRIATE', 'HARASSMENT', 'SCAM', 'COPYRIGHT', 'MALWARE', 'MISINFORMATION', 'OTHER')
        NOT NULL,
    detail VARCHAR(1000) NULL,
    status ENUM('PENDING', 'IN_REVIEW', 'RESOLVED', 'DISMISSED') NOT NULL DEFAULT 'PENDING',
    -- 1 khi còn mở; NULL khi đã đóng. Cho phép mỗi người chỉ có một báo cáo mở cho cùng nội dung.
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

-- Lịch sử kiểm duyệt (ai làm gì với nội dung/người dùng nào, theo báo cáo nào). Chỉ ghi thêm.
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

-- Hạn chế một quyền của một người dùng trong một khoảng thời gian (expires_at NULL = vô thời hạn).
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

-- Chép báo cáo tài liệu cũ (V9). OPEN -> PENDING, WRONG_INFO -> MISINFORMATION.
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

-- ==============================
-- THỐNG KÊ TÀI LIỆU, QUOTA TẢI LÊN, PHÁT HIỆN TRÙNG (giống V12__document_stats.sql)
-- ==============================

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

-- ==============================
-- NEXORA AI: HỘI THOẠI, HÀNG ĐỢI, THỐNG KÊ, LẬP CHỈ MỤC (giống V13__nexora_ai.sql)
-- ==============================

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

-- ==============================
-- HỌC TẬP VỚI NEXORA AI: TÓM TẮT, TRẮC NGHIỆM, THẺ GHI NHỚ, GỢI Ý (giống V14__ai_learning.sql)
-- ==============================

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

-- V15 (Giai đoạn 6): đề xuất kiểm duyệt của Nexora và báo cáo phân tích bảo mật.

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
