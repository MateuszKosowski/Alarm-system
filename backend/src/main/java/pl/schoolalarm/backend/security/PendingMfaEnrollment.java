package pl.schoolalarm.backend.security;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

public final class PendingMfaEnrollment implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    private final String username;
    private final byte[] secret;
    private final Instant expiresAt;

    public PendingMfaEnrollment(String username, byte[] secret, Instant expiresAt) {
        this.username = username;
        this.secret = secret.clone();
        this.expiresAt = expiresAt;
    }

    public String username() {
        return username;
    }

    public byte[] secret() {
        return secret.clone();
    }

    public Instant expiresAt() {
        return expiresAt;
    }
}
