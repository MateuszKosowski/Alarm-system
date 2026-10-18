package pl.schoolalarm.mobile.push;

import java.util.Map;
import java.util.UUID;

/** Validated, short-lived remote test. Other message types cannot trigger this receiver. */
public final class PushTestMessage {
    private final String eventId;
    private final String message;
    private final long issuedAtSeconds;
    private final long expiresAtSeconds;

    private PushTestMessage(String eventId, String message, long issuedAtSeconds,
            long expiresAtSeconds) {
        this.eventId = eventId;
        this.message = message;
        this.issuedAtSeconds = issuedAtSeconds;
        this.expiresAtSeconds = expiresAtSeconds;
    }

    public static PushTestMessage parse(Map<String, ?> data, long nowSeconds,
            long maxLifetimeSeconds, long clockSkewSeconds, int maxMessageChars) {
        if (nowSeconds < 0 || maxLifetimeSeconds <= 0 || clockSkewSeconds < 0
                || maxMessageChars < 1 || maxMessageChars > 1_000) {
            throw new IllegalArgumentException("Invalid push test configuration.");
        }
        if (data == null || !"alarm_test".equals(data.get("type"))) {
            throw new IllegalArgumentException("Unsupported push test type.");
        }

        String eventId = canonicalEventId(data.get("event_id"));
        long issuedAt = integerSeconds(data.get("issued_at"));
        long expiresAt = integerSeconds(data.get("expires_at"));
        if (issuedAt < 0 || expiresAt <= issuedAt) {
            throw new IllegalArgumentException("Invalid push test timestamps.");
        }
        // Nonnegative, ordered timestamps make these subtractions safe even near Long.MAX_VALUE.
        if (expiresAt - issuedAt > maxLifetimeSeconds) {
            throw new IllegalArgumentException("Push test lifetime exceeds the limit.");
        }
        if (issuedAt > nowSeconds && issuedAt - nowSeconds > clockSkewSeconds) {
            throw new IllegalArgumentException("Push test timestamp is in the future.");
        }
        if (expiresAt <= nowSeconds) {
            throw new IllegalArgumentException("Push test has expired.");
        }

        String message = normalizedMessage(data.get("message"), maxMessageChars);
        return new PushTestMessage(eventId, message, issuedAt, expiresAt);
    }

    public String eventId() {
        return eventId;
    }

    public String message() {
        return message;
    }

    public long issuedAtSeconds() {
        return issuedAtSeconds;
    }

    public long expiresAtSeconds() {
        return expiresAtSeconds;
    }

    private static String canonicalEventId(Object value) {
        if (!(value instanceof String)) {
            throw new IllegalArgumentException("Invalid push test event ID.");
        }
        String eventId = (String) value;
        if (eventId.length() != 36) {
            throw new IllegalArgumentException("Invalid push test event ID.");
        }
        try {
            if (!UUID.fromString(eventId).toString().equals(eventId)) {
                throw new IllegalArgumentException("Invalid push test event ID.");
            }
        } catch (IllegalArgumentException exception) {
            // Do not expose the UUID parser's exception, which can include received payload data.
            throw new IllegalArgumentException("Invalid push test event ID.");
        }
        return eventId;
    }

    private static long integerSeconds(Object value) {
        if (!(value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long)) {
            throw new IllegalArgumentException("Push test timestamps must be integer seconds.");
        }
        return ((Number) value).longValue();
    }

    private static String normalizedMessage(Object value, int maxMessageChars) {
        if (!(value instanceof String)) {
            throw new IllegalArgumentException("Invalid push test message.");
        }
        String text = (String) value;
        int start = -1;
        int end = 0;
        for (int offset = 0; offset < text.length();) {
            int point = text.codePointAt(offset);
            if (Character.isISOControl(point)
                    || (point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE)) {
                throw new IllegalArgumentException("Invalid push test message.");
            }
            int next = offset + Character.charCount(point);
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) {
                if (start < 0) {
                    start = offset;
                }
                end = next;
            }
            offset = next;
        }
        if (start < 0 || text.codePointCount(start, end) > maxMessageChars) {
            throw new IllegalArgumentException("Push test message is empty or too long.");
        }
        return text.substring(start, end);
    }
}
