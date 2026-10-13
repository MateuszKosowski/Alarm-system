CREATE TABLE notification_outbox (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alarm_history_id UUID NOT NULL,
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

    CONSTRAINT notification_outbox_alarm_fk FOREIGN KEY (alarm_history_id) REFERENCES alarm_history (id),
    CONSTRAINT notification_outbox_endpoint_fk FOREIGN KEY (push_endpoint_id) REFERENCES push_endpoints (id),
    CONSTRAINT notification_outbox_event_unique UNIQUE (alarm_history_id, push_endpoint_id, event_type),
    CONSTRAINT notification_outbox_event_type_valid CHECK (event_type IN ('START', 'CANCEL')),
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
    CONSTRAINT notification_outbox_acceptance_after_creation CHECK (accepted_at IS NULL OR accepted_at >= created_at)
);

CREATE INDEX notification_outbox_pending_idx ON notification_outbox (next_attempt_at, created_at)
    WHERE status = 'PENDING';

CREATE INDEX notification_outbox_processing_idx ON notification_outbox (locked_until)
    WHERE status = 'PROCESSING';

CREATE INDEX notification_outbox_endpoint_id_idx ON notification_outbox (push_endpoint_id);
