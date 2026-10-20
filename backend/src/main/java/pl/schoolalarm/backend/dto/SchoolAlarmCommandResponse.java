package pl.schoolalarm.backend.dto;

import java.time.Instant;
import java.util.UUID;

public record SchoolAlarmCommandResponse(UUID alarmId, UUID eventId, String status, int revision,
        int queuedRecipients, Instant expiresAt) {
}
