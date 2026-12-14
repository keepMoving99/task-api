CREATE TABLE app_push_config (
    id INT NOT NULL PRIMARY KEY,
    vapid_public_key VARCHAR(128) NOT NULL,
    vapid_private_key VARCHAR(128) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
