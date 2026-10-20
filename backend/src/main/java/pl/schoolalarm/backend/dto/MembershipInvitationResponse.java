package pl.schoolalarm.backend.dto;

import java.time.Instant;
import java.util.UUID;

public record MembershipInvitationResponse(UUID schoolId, String schoolName, String role, Instant expiresAt) { }
