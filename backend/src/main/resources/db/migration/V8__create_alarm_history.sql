CREATE TABLE alarm_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    alarm_category_id SMALLINT NOT NULL,
    message TEXT NOT NULL,
    triggered_by_device_id UUID NOT NULL,
    started_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    cancelled_at TIMESTAMPTZ,
    cancelled_by_device_id UUID,

    CONSTRAINT alarm_history_school_fk FOREIGN KEY (school_id) REFERENCES schools (id),
    CONSTRAINT alarm_history_category_fk FOREIGN KEY (alarm_category_id) REFERENCES alarm_categories (id),
    CONSTRAINT alarm_history_triggered_by_device_fk FOREIGN KEY (triggered_by_device_id) REFERENCES devices (id),
    CONSTRAINT alarm_history_cancelled_by_device_fk FOREIGN KEY (cancelled_by_device_id) REFERENCES devices (id),
    CONSTRAINT alarm_history_message_not_blank CHECK (btrim(message) <> ''),
    CONSTRAINT alarm_history_expiry_after_start CHECK (expires_at > started_at),
    CONSTRAINT alarm_history_cancellation_consistent CHECK (
        (cancelled_at IS NULL AND cancelled_by_device_id IS NULL)
        OR (cancelled_at IS NOT NULL AND cancelled_by_device_id IS NOT NULL)
    ),
    CONSTRAINT alarm_history_cancellation_after_start CHECK (cancelled_at IS NULL OR cancelled_at >= started_at)
);

CREATE INDEX alarm_history_school_started_at_idx ON alarm_history (school_id, started_at DESC);
