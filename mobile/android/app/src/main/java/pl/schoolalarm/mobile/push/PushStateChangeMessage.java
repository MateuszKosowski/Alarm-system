package pl.schoolalarm.mobile.push;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** An invalidation hint, never evidence of an alarm or revoked authorization. */
final class PushStateChangeMessage {
    static final String TYPE = "state_changed";
    static final Set<String> FIELDS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "type", "event_id", "device_id", "school_id", "issued_at", "expires_at")));

    final String eventId;
    final String deviceId;
    final String schoolId;
    final long expiresAt;

    private PushStateChangeMessage(String eventId, String deviceId, String schoolId, long expiresAt) {
        this.eventId = eventId;
        this.deviceId = deviceId;
        this.schoolId = schoolId;
        this.expiresAt = expiresAt;
    }

    static PushStateChangeMessage parse(Map<String, ?> payload, long now, long maxTtl, long skew) {
        if (payload == null || !TYPE.equals(payload.get("type")) || !payload.keySet().equals(FIELDS)
                || now < 0 || maxTtl <= 0 || skew < 0) {
            throw new IllegalArgumentException("Invalid state change hint");
        }
        String event = PushBindingChallenge.uuid(payload.get("event_id"));
        String device = PushBindingChallenge.uuid(payload.get("device_id"));
        String school = PushBindingChallenge.uuid(payload.get("school_id"));
        long issued = SchoolAlarmMessage.integer(payload.get("issued_at"));
        long expires = SchoolAlarmMessage.integer(payload.get("expires_at"));
        if (issued < 0 || expires <= issued || expires - issued > maxTtl || expires <= now
                || issued > now && issued - now > skew) {
            throw new IllegalArgumentException("Invalid state change timestamps");
        }
        return new PushStateChangeMessage(event, device, school, expires);
    }

    boolean targets(String currentDeviceId, String currentSchoolId) {
        return deviceId.equals(currentDeviceId) && schoolId.equals(currentSchoolId);
    }
}
