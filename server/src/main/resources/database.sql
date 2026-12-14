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
