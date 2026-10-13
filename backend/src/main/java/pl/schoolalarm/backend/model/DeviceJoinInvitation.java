package pl.schoolalarm.backend.model;

import java.time.Instant;
import java.util.UUID;

public record DeviceJoinInvitation(UUID schoolId, short roleId, String roleCode, Instant expiresAt) {
}
