package pl.schoolalarm.backend.dto;

import java.time.Instant;
import java.util.UUID;

import pl.schoolalarm.backend.model.PushTestRecord;

public record PushTestResponse(UUID eventId, String status, Instant createdAt, Instant expiresAt,
                               int attemptCount, String errorCode) {
    public static PushTestResponse from(PushTestRecord test) {
        return new PushTestResponse(test.eventId(), test.status(), test.createdAt(), test.expiresAt(),
                test.attemptCount(), test.errorCode());
    }
}
