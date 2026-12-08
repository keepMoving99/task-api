ALTER TABLE tasks
    ADD COLUMN user_id BIGINT NULL AFTER completed;

CREATE INDEX idx_tasks_user_id ON tasks (user_id);

ALTER TABLE tasks
    ADD CONSTRAINT fk_tasks_user
    FOREIGN KEY (user_id) REFERENCES app_users (id)
    ON DELETE CASCADE;