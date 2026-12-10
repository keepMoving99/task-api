ALTER TABLE tasks
    ADD COLUMN description VARCHAR(1000) NOT NULL DEFAULT '' AFTER title,
    ADD COLUMN priority VARCHAR(10) NOT NULL DEFAULT 'MEDIUM' AFTER completed,
    ADD COLUMN start_at DATETIME NULL AFTER priority,
    ADD COLUMN due_at DATETIME NULL AFTER start_at,
    ADD COLUMN reminder_at DATETIME NULL AFTER due_at,
    ADD COLUMN reminder_sent_at DATETIME NULL AFTER reminder_at,
    ADD COLUMN completed_at DATETIME NULL AFTER reminder_sent_at,
    ADD COLUMN updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP;

CREATE INDEX idx_tasks_user_due ON tasks (user_id, due_at);
CREATE INDEX idx_tasks_user_reminders ON tasks (user_id, completed, reminder_at, reminder_sent_at);
