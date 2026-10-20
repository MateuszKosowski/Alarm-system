package pl.schoolalarm.backend.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import pl.schoolalarm.backend.model.PlatformCode;

public record DeviceJoinRequest(@NotBlank @Size(max = 64) String code, @NotNull PlatformCode platform,
                                String firstName, String lastName, UUID requestId,
                                @Pattern(regexp = "[A-Za-z0-9_-]{43}") String recoveryToken) {

    public DeviceJoinRequest(String code, PlatformCode platform, String firstName, String lastName) {
        this(code, platform, firstName, lastName, null, null);
    }

    @Override
    public String toString() {
        return "DeviceJoinRequest[code=REDACTED, platform=" + platform
                + ", firstName=REDACTED, lastName=REDACTED, requestId=" + requestId
                + ", recoveryToken=REDACTED]";
    }
}
