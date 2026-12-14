ALTER TABLE tasks
    ADD COLUMN project VARCHAR(100) NULL,
    ADD COLUMN tags_json TEXT NULL,
    ADD COLUMN subtasks_json TEXT NULL;

ALTER TABLE task_templates
    ADD COLUMN project VARCHAR(100) NULL,
    ADD COLUMN tags_json TEXT NULL,
    ADD COLUMN subtasks_json TEXT NULL;
