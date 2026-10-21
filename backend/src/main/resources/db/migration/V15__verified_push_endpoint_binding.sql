-- Every new route needs proof delivered through Pushy. Existing routes remain usable during rollout.
ALTER TABLE push_endpoints ADD COLUMN binding_version UUID NOT NULL DEFAULT gen_random_uuid();
CREATE INDEX ix_push_endpoints_binding_lookup ON push_endpoints(provider_id,token,created_at DESC,id DESC);

CREATE TABLE push_binding_challenges (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    request_id UUID NOT NULL,
    token VARCHAR(512) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expected_endpoint_id UUID,
    expected_endpoint_version UUID,
    expected_owner_id UUID,
    nonce_hash CHAR(64) NOT NULL,
    encrypted_nonce TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','CONFIRMED','EXPIRED','REJECTED')),
    confirmed_endpoint_id UUID,
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    locked_until TIMESTAMPTZ,
    lock_token UUID,
    last_error VARCHAR(64),
    delivery_finished BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(device_id, request_id),
    CHECK (expires_at > created_at),
    CHECK ((expected_endpoint_id IS NULL) = (expected_endpoint_version IS NULL)),
    CHECK ((expected_endpoint_id IS NULL) = (expected_owner_id IS NULL)),
    CHECK (status <> 'PENDING' OR encrypted_nonce IS NOT NULL),
    CHECK (status <> 'CONFIRMED' OR confirmed_endpoint_id IS NOT NULL),
    CHECK ((locked_until IS NULL) = (lock_token IS NULL)),
    CHECK (lock_token IS NULL OR status = 'PENDING')
);
CREATE INDEX ix_push_binding_pending ON push_binding_challenges(next_attempt_at, expires_at)
    WHERE status = 'PENDING';
CREATE INDEX ix_push_binding_token ON push_binding_challenges(token_hash) WHERE status = 'PENDING';

-- Token-scoped token bucket is durable and cannot be bypassed by repeatedly joining as new installations.
CREATE TABLE push_binding_rate_limits (
    token_hash CHAR(64) PRIMARY KEY,
    available_tokens INTEGER NOT NULL CHECK (available_tokens >= 0),
    refilled_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
