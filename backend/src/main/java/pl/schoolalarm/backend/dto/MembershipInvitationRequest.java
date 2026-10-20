package pl.schoolalarm.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MembershipInvitationRequest(@NotBlank @Size(max = 64) String code) {
    @Override
    public String toString() {
        return "MembershipInvitationRequest[code=REDACTED]";
    }
}
