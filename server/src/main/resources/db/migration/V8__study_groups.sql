



USE studyconnect;




CREATE TABLE IF NOT EXISTS study_groups (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,

    chat_group_id BIGINT UNSIGNED NOT NULL,
    description VARCHAR(1000) NULL,
    subject VARCHAR(100) NOT NULL,
    group_type ENUM('SUBJECT', 'CLASS', 'TOPIC') NOT NULL DEFAULT 'SUBJECT',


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
