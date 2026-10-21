package pl.schoolalarm.backend.dto;

import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PushBindingConfirmation(
        @NotNull @Pattern(regexp="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String requestId,
        @NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String nonce) {
    public UUID requestUuid() { return UUID.fromString(requestId); }
    @Override public String toString() { return "PushBindingConfirmation[requestId="+requestId+", nonce=REDACTED]"; }
}
