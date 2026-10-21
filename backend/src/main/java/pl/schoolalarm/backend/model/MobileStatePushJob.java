package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record MobileStatePushJob(UUID id, UUID deviceId, UUID schoolId, String encryptedToken,
        Instant createdAt, Instant expiresAt, UUID lockToken, int attemptCount) {
    @Override
    public String toString() {
        return "MobileStatePushJob[id=" + id + ", deviceId=" + deviceId + ", schoolId=" + schoolId
                + ", encryptedToken=REDACTED, attemptCount=" + attemptCount + "]";
    }
}
