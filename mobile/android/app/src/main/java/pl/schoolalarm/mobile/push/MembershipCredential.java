package pl.schoolalarm.mobile.push;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/** Identifies one authenticated installation without persisting a second bearer token. */
final class MembershipCredential {
    final String deviceId;
    final String origin;
    final String tokenDigest;
    final String generation;

    MembershipCredential(String deviceId, String origin, String tokenDigest, String generation) {
        this.deviceId = Objects.requireNonNull(deviceId);
        this.origin = Objects.requireNonNull(origin);
        this.tokenDigest = Objects.requireNonNull(tokenDigest);
        this.generation = Objects.requireNonNull(generation);
    }

    static MembershipCredential authenticated(String deviceId, String origin, String token, String generation) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder encoded = new StringBuilder(digest.length * 2);
            for (byte part : digest) {
                encoded.append(Character.forDigit((part >>> 4) & 15, 16))
                        .append(Character.forDigit(part & 15, 16));
            }
            return new MembershipCredential(deviceId, origin, encoded.toString(), generation);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Credential comparison is unavailable");
        }
    }

    boolean sameCredential(MembershipCredential other) {
        return other != null && deviceId.equals(other.deviceId) && origin.equals(other.origin)
                && tokenDigest.equals(other.tokenDigest);
    }

    boolean sameGeneration(MembershipCredential other) {
        return !generation.isEmpty() && sameCredential(other) && generation.equals(other.generation);
    }
}
