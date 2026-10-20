package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record SchoolAlarmRecord(UUID alarmId, UUID eventId, UUID schoolId, String status, int revision,
        String message, Instant startedAt, Instant expiresAt, Instant cancelledAt, String triggeredByName) {
}
