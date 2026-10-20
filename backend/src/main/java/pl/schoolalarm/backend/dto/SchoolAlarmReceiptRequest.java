package pl.schoolalarm.backend.dto;

import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record SchoolAlarmReceiptRequest(
        @NotNull @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String eventId,
        @NotNull @Pattern(regexp = "PUSH|SYNC") String source,
        @NotNull @Pattern(regexp = "RECEIVED|POSTED") String stage) {
    public UUID eventUuid() { return UUID.fromString(eventId); }
}
