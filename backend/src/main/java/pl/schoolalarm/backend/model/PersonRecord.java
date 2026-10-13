package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record PersonRecord(UUID id, UUID schoolId, String firstName, String lastName,
                           Instant createdAt) {

    @Override
    public String toString() {
        return "PersonRecord[id=" + id + ", schoolId=" + schoolId
                + ", firstName=REDACTED, lastName=REDACTED, createdAt=" + createdAt + "]";
    }
}
