package pl.schoolalarm.backend.dto;

public record PushEndpointResponse(String provider, boolean active, String status, java.util.UUID requestId,
        java.time.Instant expiresAt, long retryAfterSeconds) {
    public static PushEndpointResponse active(java.util.UUID requestId) {
        return new PushEndpointResponse("PUSHY", true, "ACTIVE", requestId, null, 0);
    }
    public static PushEndpointResponse pending(java.util.UUID requestId, java.time.Instant expiresAt, long retryAfterSeconds) {
        return new PushEndpointResponse("PUSHY", false, "PENDING", requestId, expiresAt, retryAfterSeconds);
    }
}
