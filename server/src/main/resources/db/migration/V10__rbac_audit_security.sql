-- V10 (Giai đoạn 1): phân quyền RBAC, nhật ký kiểm toán, sự kiện bảo mật, sổ ghi migration.
--
-- CHƯA ÁP DỤNG TỰ ĐỘNG: chủ dự án sao lưu database (mysqldump) rồi chạy thủ công.
-- Cần MySQL >= 8.0.29 (CREATE TRIGGER IF NOT EXISTS). Production đang dùng 8.4.
-- Cần V6–V9 trước (không tham chiếu trực tiếp nhưng là thứ tự đã thống nhất).
--
-- Nguyên tắc:
--   * Chỉ tạo bảng mới và chèn dữ liệu khởi tạo; KHÔNG sửa/xóa bảng hay dữ liệu cũ.
--   * Cột users.role (USER/ADMIN) được giữ nguyên để Server/Client bản cũ vẫn chạy.
--     Server mới đồng bộ cột này: 'ADMIN' nếu người dùng có vai trò ADMIN/SUPER_ADMIN.
--   * Không tự cấp SUPER_ADMIN cho ai. SUPER_ADMIN đầu tiên được gán trong GUI Server
--     (chỉ khi hệ thống chưa có SUPER_ADMIN nào) và được ghi vào audit_logs.
--   * Chạy lại file này an toàn: CREATE ... IF NOT EXISTS và INSERT ... ON DUPLICATE KEY.
--     Lưu ý: chạy lại sẽ cấp lại quyền mặc định cho 4 vai trò hệ thống.
--
-- Hoàn tác (chỉ khi chủ dự án quyết định, sau khi sao lưu; theo đúng thứ tự):
--   DROP TRIGGER IF EXISTS trg_audit_logs_no_update;
--   DROP TRIGGER IF EXISTS trg_audit_logs_no_delete;
--   DROP TABLE IF EXISTS security_events, audit_logs, user_roles, role_permissions, permissions, roles;
--   DELETE FROM schema_migrations WHERE version = 10;
-- Server mới tự quay về chế độ tương thích (đọc users.role) khi không còn bảng RBAC.

USE studyconnect;

-- Sổ ghi các migration đã áp dụng. Các phiên bản trước V10 không có dòng ở đây;
-- Server kiểm tra chúng bằng sự tồn tại của bảng.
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
SELECT u.id, r.id FROM users u JOIN roles r ON r.code = u.role COLLATE utf8mb4_unicode_ci
ON DUPLICATE KEY UPDATE assigned_at = user_roles.assigned_at;

INSERT INTO schema_migrations (version, description)
VALUES (10, 'RBAC, audit_logs, security_events')
ON DUPLICATE KEY UPDATE version = schema_migrations.version;
