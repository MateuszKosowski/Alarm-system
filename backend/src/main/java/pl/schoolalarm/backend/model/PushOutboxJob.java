package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record PushOutboxJob(UUID id, UUID endpointId, String token, String message, Instant createdAt,
                            Instant expiresAt, UUID lockToken, int attemptCount) {
    @Override
    public String toString() {
        return "PushOutboxJob[id=" + id + ", attemptCount=" + attemptCount + ", token=[redacted]]";
    }
}
