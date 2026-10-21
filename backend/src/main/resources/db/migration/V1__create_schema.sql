-- Initial application schema. Dictionary rows are seeded by V2.
CREATE TABLE schools (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT schools_name_not_blank CHECK (btrim(name) <> '')
);

CREATE TABLE platforms (
    id SMALLINT PRIMARY KEY,
    code VARCHAR(32) NOT NULL,

    CONSTRAINT platforms_code_unique UNIQUE (code),
    CONSTRAINT platforms_code_not_blank CHECK (btrim(code) <> '')
);

CREATE TABLE roles (
    id SMALLINT PRIMARY KEY,
    code VARCHAR(32) NOT NULL,

    CONSTRAINT roles_code_unique UNIQUE (code),
    CONSTRAINT roles_code_not_blank CHECK (btrim(code) <> '')
);

CREATE TABLE school_join_codes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    role_id SMALLINT NOT NULL DEFAULT 1,
    code VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,

    CONSTRAINT school_join_codes_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT school_join_codes_role_fk FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT school_join_codes_code_unique UNIQUE (code),
    CONSTRAINT school_join_codes_code_not_blank CHECK (btrim(code) <> ''),
    CONSTRAINT school_join_codes_expires_after_creation CHECK (expires_at IS NULL OR expires_at > created_at)
);

CREATE INDEX school_join_codes_school_id_idx ON school_join_codes (school_id);

CREATE TABLE persons (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT persons_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT persons_id_school_unique UNIQUE (id, school_id),
    CONSTRAINT persons_first_name_valid CHECK (btrim(first_name) <> '' AND first_name !~ '[[:cntrl:]]'),
    CONSTRAINT persons_last_name_valid CHECK (btrim(last_name) <> '' AND last_name !~ '[[:cntrl:]]')
);

CREATE INDEX persons_school_id_idx ON persons (school_id);

CREATE TABLE devices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    platform_id SMALLINT NOT NULL,
    role_id SMALLINT NOT NULL DEFAULT 1,
    person_id UUID,
    api_token_hash VARCHAR(64), -- NULL revokes the device's API token.
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT devices_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT devices_platform_fk FOREIGN KEY (platform_id) REFERENCES platforms (id),
    CONSTRAINT devices_role_fk FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT devices_person_school_fk FOREIGN KEY (person_id, school_id) REFERENCES persons (id, school_id),
    -- The role seed in V2 assigns ID 2 to TEACHER.
    CONSTRAINT devices_teacher_person_required CHECK (role_id <> 2 OR person_id IS NOT NULL),
    CONSTRAINT devices_api_token_hash_unique UNIQUE (api_token_hash),
    CONSTRAINT devices_api_token_hash_format CHECK (api_token_hash IS NULL OR api_token_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX devices_school_id_idx ON devices (school_id);
CREATE INDEX devices_person_id_idx ON devices (person_id);

CREATE TABLE push_providers (
    id SMALLINT PRIMARY KEY,
    name VARCHAR(64) NOT NULL,

    CONSTRAINT push_providers_name_unique UNIQUE (name),
    CONSTRAINT push_providers_name_not_blank CHECK (btrim(name) <> '')
);

CREATE TABLE push_endpoints (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL,
    provider_id SMALLINT NOT NULL,
    token TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    released_for_reassignment BOOLEAN NOT NULL DEFAULT FALSE,
    binding_version UUID NOT NULL DEFAULT gen_random_uuid(),

    CONSTRAINT push_endpoints_device_fk FOREIGN KEY (device_id) REFERENCES devices (id),
    CONSTRAINT push_endpoints_provider_fk FOREIGN KEY (provider_id) REFERENCES push_providers (id),
    CONSTRAINT push_endpoints_token_not_blank CHECK (btrim(token) <> ''),
    CONSTRAINT push_endpoints_released_inactive CHECK (NOT released_for_reassignment OR NOT active)
);

CREATE INDEX push_endpoints_device_id_idx ON push_endpoints (device_id);
CREATE UNIQUE INDEX push_endpoints_active_device_provider_unique
    ON push_endpoints (device_id, provider_id) WHERE active;
CREATE UNIQUE INDEX push_endpoints_active_provider_token_unique
    ON push_endpoints (provider_id, token) WHERE active;
CREATE INDEX ix_push_endpoints_binding_lookup
    ON push_endpoints (provider_id, token, created_at DESC, id DESC);

CREATE TABLE alarm_categories (
    id SMALLINT PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    message TEXT NOT NULL,
    threat_level SMALLINT NOT NULL,
    system_code VARCHAR(32) UNIQUE,

    CONSTRAINT alarm_categories_name_unique UNIQUE (name),
    CONSTRAINT alarm_categories_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT alarm_categories_message_not_blank CHECK (btrim(message) <> ''),
    CONSTRAINT alarm_categories_threat_level_range CHECK (threat_level BETWEEN 0 AND 3)
);

CREATE TABLE alarm_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    alarm_category_id SMALLINT NOT NULL,
    message TEXT NOT NULL,
    triggered_by_device_id UUID,
    started_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    cancelled_at TIMESTAMPTZ,
    cancelled_by_device_id UUID,
    start_event_id UUID NOT NULL DEFAULT gen_random_uuid() UNIQUE,
    cancel_event_id UUID UNIQUE,
    revision INTEGER NOT NULL DEFAULT 1,
    triggered_by_name VARCHAR(201),

    CONSTRAINT alarm_history_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT alarm_history_category_fk FOREIGN KEY (alarm_category_id) REFERENCES alarm_categories (id),
    CONSTRAINT alarm_history_triggered_by_device_fk FOREIGN KEY (triggered_by_device_id)
        REFERENCES devices (id) ON DELETE SET NULL,
    CONSTRAINT alarm_history_cancelled_by_device_fk FOREIGN KEY (cancelled_by_device_id)
        REFERENCES devices (id) ON DELETE SET NULL,
    CONSTRAINT alarm_history_message_not_blank CHECK (btrim(message) <> ''),
    CONSTRAINT alarm_history_expiry_after_start CHECK (expires_at > started_at),
    CONSTRAINT alarm_history_cancellation_consistent CHECK (cancelled_at IS NOT NULL OR cancelled_by_device_id IS NULL),
    CONSTRAINT alarm_history_cancellation_after_start CHECK (cancelled_at IS NULL OR cancelled_at >= started_at),
    CONSTRAINT alarm_history_revision_consistent CHECK (
        (revision = 1 AND cancelled_at IS NULL AND cancel_event_id IS NULL)
        OR (revision = 2 AND cancelled_at IS NOT NULL AND cancel_event_id IS NOT NULL)
    )
);

CREATE INDEX alarm_history_school_started_at_idx ON alarm_history (school_id, started_at DESC);
CREATE INDEX alarm_history_triggered_by_device_idx ON alarm_history (triggered_by_device_id)
    WHERE triggered_by_device_id IS NOT NULL;
CREATE INDEX alarm_history_cancelled_by_device_idx ON alarm_history (cancelled_by_device_id)
    WHERE cancelled_by_device_id IS NOT NULL;

CREATE TABLE notification_outbox (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alarm_history_id UUID,
    push_endpoint_id UUID NOT NULL,
    event_type VARCHAR(16) NOT NULL,
    message TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    locked_until TIMESTAMPTZ,
    lock_token UUID,
    accepted_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    request_id UUID,
    provider_message_id VARCHAR(128),
    event_id UUID,
    alarm_revision INTEGER,

    CONSTRAINT notification_outbox_alarm_fk FOREIGN KEY (alarm_history_id) REFERENCES alarm_history (id),
    CONSTRAINT notification_outbox_endpoint_fk FOREIGN KEY (push_endpoint_id) REFERENCES push_endpoints (id),
    CONSTRAINT notification_outbox_event_unique UNIQUE (alarm_history_id, push_endpoint_id, event_type),
    CONSTRAINT notification_outbox_event_type_valid CHECK (event_type IN ('START', 'CANCEL', 'TEST')),
    CONSTRAINT notification_outbox_message_not_blank CHECK (btrim(message) <> ''),
    CONSTRAINT notification_outbox_status_valid CHECK (status IN ('PENDING', 'PROCESSING', 'ACCEPTED', 'FAILED', 'EXPIRED', 'SKIPPED')),
    CONSTRAINT notification_outbox_attempt_count_valid CHECK (attempt_count >= 0),
    CONSTRAINT notification_outbox_expiry_after_creation CHECK (expires_at > created_at),
    CONSTRAINT notification_outbox_processing_lock_consistent CHECK (
        (status = 'PROCESSING' AND locked_until IS NOT NULL AND lock_token IS NOT NULL)
        OR (status <> 'PROCESSING' AND locked_until IS NULL AND lock_token IS NULL)
    ),
    CONSTRAINT notification_outbox_acceptance_consistent CHECK (
        (status = 'ACCEPTED' AND accepted_at IS NOT NULL)
        OR (status <> 'ACCEPTED' AND accepted_at IS NULL)
    ),
    CONSTRAINT notification_outbox_acceptance_after_creation CHECK (accepted_at IS NULL OR accepted_at >= created_at),
    CONSTRAINT notification_outbox_event_source_valid CHECK (
        (event_type = 'TEST' AND alarm_history_id IS NULL AND request_id IS NOT NULL)
        OR (event_type IN ('START', 'CANCEL') AND alarm_history_id IS NOT NULL AND request_id IS NULL)
    ),
    CONSTRAINT notification_outbox_logical_event_valid CHECK (
        (event_type = 'TEST' AND event_id IS NULL AND alarm_revision IS NULL)
        OR (event_type = 'START' AND event_id IS NOT NULL AND alarm_revision = 1)
        OR (event_type = 'CANCEL' AND event_id IS NOT NULL AND alarm_revision = 2)
    )
);

CREATE INDEX notification_outbox_pending_idx ON notification_outbox (next_attempt_at, created_at)
    WHERE status = 'PENDING';
CREATE INDEX notification_outbox_processing_idx ON notification_outbox (locked_until)
    WHERE status = 'PROCESSING';
CREATE INDEX notification_outbox_endpoint_id_idx ON notification_outbox (push_endpoint_id);
CREATE UNIQUE INDEX notification_outbox_test_request_unique
    ON notification_outbox (push_endpoint_id, request_id) WHERE event_type = 'TEST';
CREATE INDEX notification_outbox_event_id_idx ON notification_outbox (event_id);

CREATE TABLE system_admin_mfa (
    username VARCHAR(255) PRIMARY KEY,
    encrypted_secret TEXT NOT NULL,
    enabled_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_step BIGINT NOT NULL,

    CONSTRAINT system_admin_mfa_username_not_blank CHECK (btrim(username) <> ''),
    CONSTRAINT system_admin_mfa_secret_not_blank CHECK (btrim(encrypted_secret) <> ''),
    CONSTRAINT system_admin_mfa_step_valid CHECK (last_used_step >= 0)
);

CREATE TABLE membership_join_attempts (
    request_id UUID PRIMARY KEY,
    recovery_token_hash VARCHAR(64) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    device_id UUID NOT NULL UNIQUE REFERENCES devices (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT membership_recovery_hash_valid CHECK (recovery_token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT membership_request_hash_valid CHECK (request_hash ~ '^[0-9a-f]{64}$')
);

-- Retained audit records for historical route releases.
CREATE TABLE membership_push_route_releases (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL REFERENCES devices (id),
    administrator_username VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT membership_route_release_actor_valid CHECK (btrim(administrator_username) <> '')
);

CREATE INDEX membership_push_route_releases_device_idx
    ON membership_push_route_releases (device_id, created_at);

CREATE TABLE school_alarm_commands (
    device_id UUID NOT NULL REFERENCES devices (id),
    request_id UUID NOT NULL,
    action VARCHAR(8) NOT NULL CHECK (action IN ('START', 'CANCEL')),
    alarm_id UUID NOT NULL REFERENCES alarm_history (id),
    event_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'CANCELLED')),
    revision INTEGER NOT NULL CHECK (revision IN (1, 2)),
    queued_recipients INTEGER NOT NULL CHECK (queued_recipients >= 0),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (device_id, request_id)
);

CREATE TABLE school_alarm_rate_limits (
    device_id UUID NOT NULL REFERENCES devices (id),
    action VARCHAR(8) NOT NULL CHECK (action IN ('START', 'CANCEL')),
    tokens DOUBLE PRECISION NOT NULL CHECK (tokens >= 0),
    refilled_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (device_id, action)
);

CREATE TABLE notification_receipts (
    device_id UUID NOT NULL REFERENCES devices (id),
    event_id UUID NOT NULL,
    source VARCHAR(8) NOT NULL CHECK (source IN ('PUSH', 'SYNC')),
    stage VARCHAR(16) NOT NULL CHECK (stage IN ('RECEIVED', 'POSTED')),
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (device_id, event_id, source, stage)
);

CREATE INDEX notification_receipts_event_id_idx ON notification_receipts (event_id);

CREATE TABLE push_binding_challenges (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id UUID NOT NULL REFERENCES devices (id) ON DELETE CASCADE,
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
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'CONFIRMED', 'EXPIRED', 'REJECTED')),
    confirmed_endpoint_id UUID,
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    locked_until TIMESTAMPTZ,
    lock_token UUID,
    last_error VARCHAR(64),
    delivery_finished BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (device_id, request_id),
    CHECK (expires_at > created_at),
    CHECK ((expected_endpoint_id IS NULL) = (expected_endpoint_version IS NULL)),
    CHECK ((expected_endpoint_id IS NULL) = (expected_owner_id IS NULL)),
    CHECK (status <> 'PENDING' OR encrypted_nonce IS NOT NULL),
    CHECK (status <> 'CONFIRMED' OR confirmed_endpoint_id IS NOT NULL),
    CHECK ((locked_until IS NULL) = (lock_token IS NULL)),
    CHECK (lock_token IS NULL OR status = 'PENDING')
);

CREATE INDEX ix_push_binding_pending ON push_binding_challenges (next_attempt_at, expires_at)
    WHERE status = 'PENDING';
CREATE INDEX ix_push_binding_token ON push_binding_challenges (token_hash) WHERE status = 'PENDING';

CREATE TABLE push_binding_rate_limits (
    token_hash CHAR(64) PRIMARY KEY,
    available_tokens INTEGER NOT NULL CHECK (available_tokens >= 0),
    refilled_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
