-- Add durable school-wide test alarms without replacing deployed data.
ALTER TABLE alarm_categories ADD COLUMN system_code VARCHAR(32) UNIQUE;
INSERT INTO alarm_categories (id, name, message, threat_level, system_code)
SELECT candidate::smallint, 'Alarm testowy (system ' || candidate || ')',
       'Alarm testowy — to tylko próba.', 0, 'SCHOOL_TEST'
FROM generate_series(1, 32767) AS candidate
WHERE NOT EXISTS (SELECT 1 FROM alarm_categories WHERE id = candidate)
  AND NOT EXISTS (SELECT 1 FROM alarm_categories WHERE name = 'Alarm testowy (system ' || candidate || ')')
ORDER BY candidate LIMIT 1;

ALTER TABLE alarm_history
    ADD COLUMN start_event_id UUID NOT NULL DEFAULT gen_random_uuid() UNIQUE,
    ADD COLUMN cancel_event_id UUID UNIQUE,
    ADD COLUMN revision INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN triggered_by_name VARCHAR(201);
UPDATE alarm_history SET cancel_event_id = gen_random_uuid(), revision = 2 WHERE cancelled_at IS NOT NULL;
UPDATE alarm_history h SET triggered_by_name = p.first_name || ' ' || p.last_name
FROM devices d JOIN persons p ON p.id = d.person_id WHERE d.id = h.triggered_by_device_id;
ALTER TABLE alarm_history ADD CONSTRAINT alarm_history_revision_consistent CHECK (
    (revision = 1 AND cancelled_at IS NULL AND cancel_event_id IS NULL)
    OR (revision = 2 AND cancelled_at IS NOT NULL AND cancel_event_id IS NOT NULL)
);

ALTER TABLE notification_outbox ADD COLUMN event_id UUID, ADD COLUMN alarm_revision INTEGER;
UPDATE notification_outbox o SET
    event_id = CASE WHEN o.event_type = 'START' THEN h.start_event_id ELSE h.cancel_event_id END,
    alarm_revision = CASE WHEN o.event_type = 'START' THEN 1 ELSE 2 END
FROM alarm_history h WHERE h.id = o.alarm_history_id AND o.event_type IN ('START', 'CANCEL');
-- Historical CANCEL rows may predate recording the cancellation itself; retain their identity.
UPDATE notification_outbox SET event_id = gen_random_uuid()
WHERE event_type IN ('START', 'CANCEL') AND event_id IS NULL;
ALTER TABLE notification_outbox ADD CONSTRAINT notification_outbox_logical_event_valid CHECK (
    (event_type = 'TEST' AND event_id IS NULL AND alarm_revision IS NULL)
    OR (event_type = 'START' AND event_id IS NOT NULL AND alarm_revision = 1)
    OR (event_type = 'CANCEL' AND event_id IS NOT NULL AND alarm_revision = 2)
);
CREATE INDEX notification_outbox_event_id_idx ON notification_outbox (event_id);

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
