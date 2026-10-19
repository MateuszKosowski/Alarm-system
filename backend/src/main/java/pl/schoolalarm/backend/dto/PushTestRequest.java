package pl.schoolalarm.backend.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PushTestRequest(@NotNull @Pattern(regexp =
        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String requestId) {
    public UUID requestUuid() {
        return UUID.fromString(requestId);
    }
}
