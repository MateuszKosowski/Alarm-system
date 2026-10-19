package pl.schoolalarm.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PushEndpointRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{16,512}") String token) {
    @Override
    public String toString() {
        return "PushEndpointRequest[token=REDACTED]";
    }
}
