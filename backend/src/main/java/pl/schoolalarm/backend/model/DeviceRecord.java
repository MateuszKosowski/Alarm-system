package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record DeviceRecord(UUID id, UUID schoolId, String schoolName, short platformId,
                           String platformCode, short roleId, String roleCode, Instant createdAt,
                           PersonRecord person) {
}
