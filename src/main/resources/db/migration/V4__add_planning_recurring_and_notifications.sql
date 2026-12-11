ALTER TABLE tasks
    ADD COLUMN planned_date DATE NULL,
    ADD COLUMN estimated_minutes INT NOT NULL DEFAULT 30,
    ADD COLUMN focus_rank TINYINT NULL,
    ADD COLUMN recurrence_rule VARCHAR(16) NULL,
    ADD COLUMN recurrence_anchor_date DATE NULL,
    ADD COLUMN series_id BIGINT NULL,
    ADD COLUMN skipped BOOLEAN NOT NULL DEFAULT FALSE;

CREATE UNIQUE INDEX uk_tasks_user_plan_focus
    ON tasks (user_id, planned_date, focus_rank);
CREATE INDEX idx_tasks_series ON tasks (user_id, series_id, planned_date);

CREATE TABLE task_templates (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    title VARCHAR(255) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    priority VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
    estimated_minutes INT NOT NULL DEFAULT 30,
    recurrence_rule VARCHAR(16) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT fk_task_templates_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    INDEX idx_task_templates_user (user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_preferences (
    user_id BIGINT NOT NULL,
    daily_capacity_minutes INT NOT NULL DEFAULT 240,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_user_preferences_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE push_subscriptions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    endpoint TEXT NOT NULL,
    endpoint_hash CHAR(64) NOT NULL,
    p256dh VARCHAR(255) NOT NULL,
    auth_secret VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_push_endpoint_hash UNIQUE (endpoint_hash),
    CONSTRAINT fk_push_subscriptions_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    INDEX idx_push_subscriptions_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
