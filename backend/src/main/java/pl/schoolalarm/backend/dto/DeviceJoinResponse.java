package pl.schoolalarm.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

public record DeviceJoinResponse(UUID deviceId, UUID schoolId, String schoolName, String role,
                                 String platform, Instant createdAt, String apiToken,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) PersonResponse person) {

    @Override
    public String toString() {
        return "DeviceJoinResponse[deviceId=" + deviceId + ", schoolId=" + schoolId
                + ", schoolName=" + schoolName + ", role=" + role + ", platform=" + platform
                + ", createdAt=" + createdAt + ", apiToken=REDACTED, person=" + person + "]";
    }
}
