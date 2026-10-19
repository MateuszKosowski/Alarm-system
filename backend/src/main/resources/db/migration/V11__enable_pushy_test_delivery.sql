-- Preserve existing schools, installations and administrator MFA configuration.
INSERT INTO push_providers (id, name)
SELECT candidate::smallint, 'PUSHY'
FROM generate_series(1, 32767) AS candidate
WHERE NOT EXISTS (SELECT 1 FROM push_providers WHERE name = 'PUSHY')
  AND NOT EXISTS (SELECT 1 FROM push_providers WHERE id = candidate)
ORDER BY candidate
LIMIT 1;

ALTER TABLE push_endpoints ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE;

-- Retain historical routes, but use only the latest route per installation/provider.
WITH ranked AS (
    SELECT id, row_number() OVER (
        PARTITION BY device_id, provider_id ORDER BY created_at DESC, id DESC
    ) AS position
    FROM push_endpoints
)
UPDATE push_endpoints SET active = FALSE
WHERE id IN (SELECT id FROM ranked WHERE position > 1);

CREATE UNIQUE INDEX push_endpoints_active_device_provider_unique
    ON push_endpoints (device_id, provider_id) WHERE active;

ALTER TABLE notification_outbox
    ALTER COLUMN alarm_history_id DROP NOT NULL,
    DROP CONSTRAINT notification_outbox_event_type_valid,
    ADD COLUMN request_id UUID,
    ADD COLUMN provider_message_id VARCHAR(128),
    ADD CONSTRAINT notification_outbox_event_type_valid
        CHECK (event_type IN ('START', 'CANCEL', 'TEST')),
    ADD CONSTRAINT notification_outbox_event_source_valid CHECK (
        (event_type = 'TEST' AND alarm_history_id IS NULL AND request_id IS NOT NULL)
        OR (event_type IN ('START', 'CANCEL') AND alarm_history_id IS NOT NULL AND request_id IS NULL)
    );

CREATE UNIQUE INDEX notification_outbox_test_request_unique
    ON notification_outbox (push_endpoint_id, request_id) WHERE event_type = 'TEST';
