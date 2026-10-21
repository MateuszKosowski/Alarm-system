package pl.schoolalarm.mobile.push;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public final class PushStateChangeMessageTest {
    private static final String DEVICE = "22222222-2222-4222-8222-222222222222";
    private static final String SCHOOL = "33333333-3333-4333-8333-333333333333";
    private static final long NOW = 1_800_000_000;

    @Test public void freshHintIsScopedToBothMembershipIdentifiers() {
        PushStateChangeMessage message = parse(payload());
        assertEquals("11111111-1111-4111-8111-111111111111", message.eventId);
        assertTrue(message.targets(DEVICE, SCHOOL));
        assertFalse(message.targets("44444444-4444-4444-8444-444444444444", SCHOOL));
        assertFalse(message.targets(DEVICE, "44444444-4444-4444-8444-444444444444"));
    }

    @Test public void expiredFutureAndOversizedLifetimesAreRejected() {
        Map<String, Object> expired = payload();
        expired.put("issued_at", NOW - 300);
        expired.put("expires_at", NOW);
        assertThrows(IllegalArgumentException.class, () -> parse(expired));
        Map<String, Object> future = payload();
        future.put("issued_at", NOW + 31);
        assertThrows(IllegalArgumentException.class, () -> parse(future));
        Map<String, Object> oversized = payload();
        oversized.put("expires_at", NOW + 301);
        assertThrows(IllegalArgumentException.class, () -> parse(oversized));
    }

    @Test public void stringsFloatsMalformedIdentifiersAndAdditionalFieldsCannotBecomeHints() {
        for (Object value : new Object[] {Long.toString(NOW), (double) NOW, null, true}) {
            Map<String, Object> invalid = payload();
            invalid.put("issued_at", value);
            assertThrows(IllegalArgumentException.class, () -> parse(invalid));
        }
        for (String field : new String[] {"event_id", "device_id", "school_id"}) {
            Map<String, Object> invalid = payload();
            invalid.put(field, "1-1-1-1-1");
            assertThrows(IllegalArgumentException.class, () -> parse(invalid));
        }
        Map<String, Object> unexpected = payload();
        unexpected.put("revoke", true);
        assertThrows(IllegalArgumentException.class, () -> parse(unexpected));
    }

    @Test public void alarmAndBindingMessagesCannotEnterTheStateHintPath() {
        for (String type : new String[] {"alarm_start", "alarm_cancel", "alarm_test", "push_binding_challenge", "unknown"}) {
            Map<String, Object> invalid = payload();
            invalid.put("type", type);
            assertThrows(IllegalArgumentException.class, () -> parse(invalid));
        }
    }

    private static PushStateChangeMessage parse(Map<String, ?> values) {
        return PushStateChangeMessage.parse(values, NOW, 300, 30);
    }

    private static Map<String, Object> payload() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", "state_changed");
        values.put("event_id", "11111111-1111-4111-8111-111111111111");
        values.put("device_id", DEVICE);
        values.put("school_id", SCHOOL);
        values.put("issued_at", NOW);
        values.put("expires_at", NOW + 300);
        return values;
    }
}
