package pl.schoolalarm.backend.dto;

import java.util.UUID;

public record SchoolJoinCodeView(UUID id, UUID schoolId, String schoolName, short roleId,
                                 String roleName, String code, String createdAt, String expiresAt,
                                 boolean expired) {
}
