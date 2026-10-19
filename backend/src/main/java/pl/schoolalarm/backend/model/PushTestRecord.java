package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record PushTestRecord(UUID eventId, String status, Instant createdAt, Instant expiresAt,
                             int attemptCount, String errorCode) {
}
