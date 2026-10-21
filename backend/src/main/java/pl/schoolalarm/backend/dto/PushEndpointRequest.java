package pl.schoolalarm.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PushEndpointRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{16,512}") String token,
        @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String requestId) {
    public java.util.UUID requestUuid() { return requestId == null ? null : java.util.UUID.fromString(requestId); }
    @Override
    public String toString() {
        return "PushEndpointRequest[token=REDACTED, requestId=" + requestId + "]";
    }
}
