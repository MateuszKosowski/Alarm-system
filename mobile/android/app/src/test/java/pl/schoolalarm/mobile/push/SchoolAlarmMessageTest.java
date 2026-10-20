package pl.schoolalarm.mobile.push;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class SchoolAlarmMessageTest {
    private static final String SCHOOL = "44444444-4444-4444-8444-444444444444";
    private static final long NOW = 1_800_000_000;

    private Map<String, Object> start() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", "alarm_start");
        values.put("school_id", SCHOOL);
        values.put("alarm_id", "33333333-3333-4333-8333-333333333333");
        values.put("event_id", "22222222-2222-4222-8222-222222222222");
        values.put("revision", 1);
        values.put("issued_at", NOW);
        values.put("expires_at", NOW + 120);
        values.put("alarm_expires_at", NOW + 600);
        values.put("message", "Alarm testowy — to tylko próba.");
        return values;
    }

    private SchoolAlarmMessage parse(Map<String, ?> values) {
        return SchoolAlarmMessage.parse(values, SCHOOL, NOW, 300, 86400, 30, 240);
    }

    @Test public void freshSchoolAlarmSeparatesDeliveryAndLogicalExpiry() {
        SchoolAlarmMessage message = parse(start());
        assertFalse(message.cancelled);
        assertEquals(NOW + 120, message.deliveryExpiresAt);
        assertEquals(NOW + 600, message.alarmExpiresAt);
    }

    @Test public void foreignSchoolCannotSignalEvenWithValidIdentifiers() {
        Map<String, Object> values = start();
        values.put("school_id", "55555555-5555-4555-8555-555555555555");
        assertThrows(IllegalArgumentException.class, () -> parse(values));
    }

    @Test public void expiredPushCannotBecomeAFreshAlarm() {
        Map<String, Object> values = start();
        values.put("issued_at", NOW - 120);
        values.put("expires_at", NOW);
        assertThrows(IllegalArgumentException.class, () -> parse(values));
    }

    @Test public void cancellationCanCloseAnAlreadyExpiredLogicalAlarm() {
        Map<String, Object> values = start();
        values.put("type", "alarm_cancel");
        values.put("revision", 2);
        values.put("alarm_expires_at", NOW - 60);
        assertTrue(parse(values).cancelled);
    }

    @Test public void staleStartCannotOverrideCancellationAfterRestart() {
        assertFalse(SchoolAlarmMessage.advances(2, "CANCELLED", 1, "ACTIVE"));
        assertFalse(SchoolAlarmMessage.advances(2, "CANCELLED", 2, "CANCELLED"));
        assertTrue(SchoolAlarmMessage.advances(0, "", 2, "CANCELLED"));
    }

    @Test public void duplicateStartDoesNotReplayButExpiryAdvancesSameRevision() {
        assertFalse(SchoolAlarmMessage.advances(1, "ACTIVE", 1, "ACTIVE"));
        assertTrue(SchoolAlarmMessage.advances(1, "ACTIVE", 1, "EXPIRED"));
        assertFalse(SchoolAlarmMessage.advances(1, "EXPIRED", 1, "ACTIVE"));
    }

    @Test public void stringsAndFractionalTimesAreNotSilentlyCoerced() {
        Map<String, Object> values = start();
        values.put("issued_at", Long.toString(NOW));
        assertThrows(IllegalArgumentException.class, () -> parse(values));
        values.put("issued_at", (double) NOW);
        assertThrows(IllegalArgumentException.class, () -> parse(values));
    }

    @Test public void maliciousRevisionAndOversizedLifetimeAreRejected() {
        Map<String, Object> values = start();
        values.put("revision", 2);
        assertThrows(IllegalArgumentException.class, () -> parse(values));
        values.put("revision", 1);
        values.put("expires_at", NOW + 301);
        assertThrows(IllegalArgumentException.class, () -> parse(values));
    }

    @Test public void malformedUuidAndControlCharactersAreRejected() {
        Map<String, Object> invalidId = start();
        invalidId.put("alarm_id", "1-1-1-1-1");
        assertThrows(IllegalArgumentException.class, () -> parse(invalidId));
        Map<String, Object> values = start();
        values.put("message", "Alarm\nforged");
        Map<String, Object> invalidMessage = values;
        assertThrows(IllegalArgumentException.class, () -> parse(invalidMessage));
    }
}
