package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record SchoolJoinCodeRecord(UUID id, UUID schoolId, String schoolName, short roleId,
                                   String roleCode, String code, Instant createdAt, Instant expiresAt) {
}
