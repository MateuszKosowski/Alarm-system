package pl.schoolalarm.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import pl.schoolalarm.backend.model.PlatformCode;

public record DeviceJoinRequest(@NotBlank @Size(max = 64) String code, @NotNull PlatformCode platform,
                                String firstName, String lastName) {

    @Override
    public String toString() {
        return "DeviceJoinRequest[code=REDACTED, platform=" + platform
                + ", firstName=REDACTED, lastName=REDACTED]";
    }
}
