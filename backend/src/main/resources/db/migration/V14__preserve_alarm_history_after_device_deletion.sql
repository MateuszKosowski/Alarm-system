-- An administrator can permanently remove an installation without deleting the school's alarm history.
-- Historical trigger names are already snapshotted by V13. An absent actor denotes a deleted device.
ALTER TABLE alarm_history
    ALTER COLUMN triggered_by_device_id DROP NOT NULL,
    DROP CONSTRAINT alarm_history_triggered_by_device_fk,
    DROP CONSTRAINT alarm_history_cancelled_by_device_fk,
    DROP CONSTRAINT alarm_history_cancellation_consistent,
    ADD CONSTRAINT alarm_history_triggered_by_device_fk FOREIGN KEY (triggered_by_device_id)
        REFERENCES devices (id) ON DELETE SET NULL,
    ADD CONSTRAINT alarm_history_cancelled_by_device_fk FOREIGN KEY (cancelled_by_device_id)
        REFERENCES devices (id) ON DELETE SET NULL,
    ADD CONSTRAINT alarm_history_cancellation_consistent
        CHECK (cancelled_at IS NOT NULL OR cancelled_by_device_id IS NULL);

CREATE INDEX alarm_history_triggered_by_device_idx ON alarm_history (triggered_by_device_id)
    WHERE triggered_by_device_id IS NOT NULL;
CREATE INDEX alarm_history_cancelled_by_device_idx ON alarm_history (cancelled_by_device_id)
    WHERE cancelled_by_device_id IS NOT NULL;
