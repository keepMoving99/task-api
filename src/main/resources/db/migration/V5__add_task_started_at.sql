-- noinspection SqlNoDataSourceInspection
ALTER TABLE tasks
    ADD COLUMN started_at DATETIME NULL AFTER start_at;
