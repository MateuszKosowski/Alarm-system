package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record PushOutboxJob(UUID id, UUID endpointId, String token, String message, Instant createdAt,
                            Instant expiresAt, UUID lockToken, int attemptCount, String eventType,
                            UUID eventId, UUID alarmId, UUID schoolId, int revision, Instant alarmExpiresAt) {
    public PushOutboxJob(UUID id, UUID endpointId, String token, String message, Instant createdAt,
            Instant expiresAt, UUID lockToken, int attemptCount) {
        this(id, endpointId, token, message, createdAt, expiresAt, lockToken, attemptCount,
                "TEST", id, null, null, 0, null);
    }
    @Override
    public String toString() {
        return "PushOutboxJob[id=" + id + ", attemptCount=" + attemptCount + ", token=[redacted]]";
    }
}
