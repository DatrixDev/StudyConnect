-- V6 (G1): Hội thoại nhóm trong mục Tin nhắn.
-- Chỉ tạo bảng mới (CREATE TABLE IF NOT EXISTS); không sửa/xóa bảng hay dữ liệu hiện có,
-- không chạm bảng AI và bảng messages của chat 1–1. Sao lưu database trước khi áp dụng.
-- Server KHÔNG tự chạy migration; chủ dự án xác nhận rồi chạy thủ công.
USE studyconnect;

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
