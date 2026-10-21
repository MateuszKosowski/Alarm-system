package pl.schoolalarm.mobile.push;

import java.util.Base64;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Silent proof of receiving one short-lived push; never an alarm event. */
final class PushBindingChallenge {
    static final String TYPE = "push_binding_challenge";
    static final Set<String> FIELDS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "type", "request_id", "device_id", "nonce", "issued_at", "expires_at")));

    final String requestId;
    final String deviceId;
    final String nonce;
    final long issuedAt;
    final long expiresAt;

    private PushBindingChallenge(String requestId, String deviceId, String nonce, long issuedAt, long expiresAt) {
        this.requestId = requestId;
        this.deviceId = deviceId;
        this.nonce = nonce;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    static PushBindingChallenge parse(Map<String, ?> payload, long now, long maxTtl, long skew) {
        if (payload == null || !TYPE.equals(payload.get("type")) || !payload.keySet().equals(FIELDS)
                || now < 0 || maxTtl <= 0 || skew < 0) {
            throw new IllegalArgumentException("Invalid push binding challenge");
        }
        String request = uuid(payload.get("request_id"));
        String device = uuid(payload.get("device_id"));
        String nonce = nonce(payload.get("nonce"));
        long issued = integer(payload.get("issued_at"));
        long expires = integer(payload.get("expires_at"));
        if (issued < 0 || expires <= issued || expires - issued > maxTtl || expires <= now
                || issued > now && issued - now > skew) {
            throw new IllegalArgumentException("Invalid push binding timestamps");
        }
        return new PushBindingChallenge(request, device, nonce, issued, expires);
    }

    static String uuid(Object value) {
        if (!(value instanceof String) || ((String) value).length() != 36) {
            throw new IllegalArgumentException("Invalid push binding identifier");
        }
        try {
            if (!UUID.fromString((String) value).toString().equals(value)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            // Platform parser messages can contain untrusted input. Never propagate those.
            throw new IllegalArgumentException("Invalid push binding identifier");
        }
        return (String) value;
    }

    static String nonce(Object value) {
        if (!(value instanceof String) || !((String) value).matches("[A-Za-z0-9_-]{43}")) {
            throw new IllegalArgumentException("Invalid push binding proof");
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode((String) value);
            if (decoded.length != 32 || !Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(value)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Invalid push binding proof");
        }
        return (String) value;
    }

    private static long integer(Object value) {
        if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)) {
            throw new IllegalArgumentException("Invalid push binding timestamps");
        }
        return ((Number) value).longValue();
    }
}
