package pl.schoolalarm.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

public record DeviceResponse(UUID deviceId, UUID schoolId, String schoolName, String role,
                             String platform, Instant createdAt,
                             @JsonInclude(JsonInclude.Include.NON_NULL) PersonResponse person) {
}
