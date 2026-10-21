-- A routing snapshot must outlive a deleted school, membership and push endpoint.
-- No foreign keys intentionally: identifiers only scope a synchronization hint.
CREATE TABLE mobile_state_outbox (
    id UUID PRIMARY KEY,
    device_id UUID NOT NULL,
    school_id UUID NOT NULL,
    encrypted_token TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    locked_until TIMESTAMPTZ,
    lock_token UUID,
    last_error VARCHAR(64),
    CONSTRAINT mobile_state_outbox_status_valid CHECK (status IN ('PENDING', 'PROCESSING', 'ACCEPTED', 'FAILED', 'EXPIRED')),
    CONSTRAINT mobile_state_outbox_attempts_valid CHECK (attempt_count >= 0),
    CONSTRAINT mobile_state_outbox_expiry_valid CHECK (expires_at > created_at),
    CONSTRAINT mobile_state_outbox_token_lifetime CHECK (
        (status IN ('PENDING', 'PROCESSING') AND encrypted_token IS NOT NULL AND encrypted_token LIKE 'v1:%')
        OR (status NOT IN ('PENDING', 'PROCESSING') AND encrypted_token IS NULL)
    ),
    CONSTRAINT mobile_state_outbox_lock_consistent CHECK (
        (status = 'PROCESSING' AND locked_until IS NOT NULL AND lock_token IS NOT NULL)
        OR (status <> 'PROCESSING' AND locked_until IS NULL AND lock_token IS NULL)
    )
);
CREATE INDEX mobile_state_outbox_pending_idx ON mobile_state_outbox (next_attempt_at, created_at)
    WHERE status = 'PENDING';
CREATE INDEX mobile_state_outbox_processing_idx ON mobile_state_outbox (locked_until)
    WHERE status = 'PROCESSING';
