package pl.schoolalarm.mobile.push;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** A bounded replay cache; it stores event identifiers and expiry, never notification contents. */
final class PushDeliveryHistory {
    private final LinkedHashMap<String, Long> events = new LinkedHashMap<>();

    PushDeliveryHistory(String persisted, long nowSeconds, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("History capacity must be positive.");
        }
        if (persisted != null) {
            // Preserve live IDs if an operator lowers the configured capacity between builds.
            // Persisted state comes from this class's previously bounded writes.
            for (String line : persisted.split("\n")) {
                int separator = line.indexOf(':');
                if (separator != 36) {
                    continue;
                }
                try {
                    String id = line.substring(0, separator);
                    if (!UUID.fromString(id).toString().equals(id)) {
                        continue;
                    }
                    long expiry = Long.parseLong(line.substring(separator + 1));
                    if (expiry > nowSeconds) {
                        events.put(id, expiry);
                    }
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed local cache entries; payloads are independently validated.
                }
            }
        }
    }

    boolean claim(String eventId, long expiresAtSeconds, long nowSeconds, int limit) {
        events.entrySet().removeIf(entry -> entry.getValue() <= nowSeconds);
        if (expiresAtSeconds <= nowSeconds || events.containsKey(eventId) || events.size() >= limit) {
            return false;
        }
        events.put(eventId, expiresAtSeconds);
        return true;
    }

    String serialize() {
        StringBuilder serialized = new StringBuilder();
        for (Map.Entry<String, Long> entry : events.entrySet()) {
            if (serialized.length() > 0) {
                serialized.append('\n');
            }
            serialized.append(entry.getKey()).append(':').append(entry.getValue());
        }
        return serialized.toString();
    }
}
