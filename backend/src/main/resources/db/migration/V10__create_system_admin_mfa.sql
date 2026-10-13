CREATE TABLE system_admin_mfa (
    username VARCHAR(255) PRIMARY KEY,
    encrypted_secret TEXT NOT NULL,
    enabled_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_step BIGINT NOT NULL,

    CONSTRAINT system_admin_mfa_username_not_blank CHECK (btrim(username) <> ''),
    CONSTRAINT system_admin_mfa_secret_not_blank CHECK (btrim(encrypted_secret) <> ''),
    CONSTRAINT system_admin_mfa_step_valid CHECK (last_used_step >= 0)
);
