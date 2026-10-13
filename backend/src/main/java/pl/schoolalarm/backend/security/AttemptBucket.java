package pl.schoolalarm.backend.security;

import java.time.Instant;

final class AttemptBucket {
    private final Instant expiresAt;
    private int attempts;

    AttemptBucket(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    Instant expiresAt() {
        return expiresAt;
    }

    int attempts() {
        return attempts;
    }

    void reserve() {
        attempts++;
    }
}
