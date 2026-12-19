-- V7 (G2): Lịch sử cuộc gọi nhóm. Trạng thái đang diễn ra nằm trong bộ nhớ Server;
-- bảng chỉ lưu bắt đầu/kết thúc và kết quả tham gia của từng thành viên.
-- Chỉ tạo bảng mới (CREATE TABLE IF NOT EXISTS); không sửa/xóa bảng hay dữ liệu hiện có,
-- không chạm call_history của cuộc gọi 1–1 và bảng AI. Cần V6 (chat_groups) trước.
-- Server KHÔNG tự chạy migration; chủ dự án sao lưu database, xác nhận rồi chạy thủ công.
USE studyconnect;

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
