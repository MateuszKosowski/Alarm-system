package pl.schoolalarm.mobile.push;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.Test;

public final class PushTestMessageTest {
    private static final String EVENT_ID = "c8ce5eb6-2670-44ce-a775-4577148d063f";
    private static final long NOW = 1_800_000_000L;

    @Test
    public void acceptsRemoteTestAndStoresAnImmutableSnapshot() {
        Map<String, Object> payload = payload(NOW, NOW + 60);
        payload.put("message", "  Alarm testowy — to tylko próba.  ");
        payload.put("future_extension", Map.of("value", true));

        PushTestMessage parsed = parse(payload);
        payload.put("message", "Changed after parsing");
        payload.put("event_id", UUID.randomUUID().toString());

        assertEquals(EVENT_ID, parsed.eventId());
        assertEquals("Alarm testowy — to tylko próba.", parsed.message());
        assertEquals(NOW, parsed.issuedAtSeconds());
        assertEquals(NOW + 60, parsed.expiresAtSeconds());
    }

    @Test
    public void expirationIsExclusiveAndClockSkewNeverExtendsIt() {
        parse(payload(NOW - 59, NOW + 1));

        assertThrows(IllegalArgumentException.class, () -> parse(payload(NOW - 60, NOW)));
        assertThrows(IllegalArgumentException.class, () -> parse(payload(NOW - 61, NOW - 1)));
    }

    @Test
    public void allowsIssueTimeAtSkewBoundaryButNotBeyond() {
        parse(payload(NOW + 30, NOW + 60));

        assertThrows(IllegalArgumentException.class, () -> parse(payload(NOW + 31, NOW + 60)));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload(NOW + 1, NOW + 60), NOW, 120, 0, 120));
    }

    @Test
    public void permitsFullLifetimeButRejectsOneSecondMore() {
        parse(payload(NOW, NOW + 120));

        assertThrows(IllegalArgumentException.class, () -> parse(payload(NOW, NOW + 121)));
    }

    @Test
    public void rejectsNegativeAndUnorderedTimestamps() {
        assertThrows(IllegalArgumentException.class, () -> parse(payload(-1, NOW + 1)));
        assertThrows(IllegalArgumentException.class, () -> parse(payload(NOW, NOW)));
        assertThrows(IllegalArgumentException.class, () -> parse(payload(NOW + 1, NOW)));
        assertThrows(IllegalArgumentException.class, () -> parse(payload(Long.MIN_VALUE, NOW)));
    }

    @Test
    public void handlesEpochZeroAndLargestPositiveTimestampsWithoutOverflow() {
        PushTestMessage.parse(payload(0, 1), 0, 1, 0, 120);
        PushTestMessage.parse(payload(Long.MAX_VALUE - 1, Long.MAX_VALUE),
                Long.MAX_VALUE - 2, 1, 1, 120);
        PushTestMessage.parse(payload(Long.MAX_VALUE - 1, Long.MAX_VALUE),
                Long.MAX_VALUE - 2, 1, Long.MAX_VALUE, 120);

        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload(Long.MAX_VALUE - 1, Long.MAX_VALUE),
                        Long.MAX_VALUE - 3, 1, 1, 120));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload(0, Long.MAX_VALUE), 0, 120, 0, 120));
    }

    @Test
    public void acceptsOnlyIntegerWrapperTypesForTimestampFields() {
        for (Object integer : new Object[] {(byte) 0, (short) 0, 0, 0L}) {
            Map<String, Object> payload = payload(0, 60);
            payload.put("issued_at", integer);
            PushTestMessage.parse(payload, 0, 120, 0, 120);
        }
        for (Object integer : new Object[] {(byte) 60, (short) 60, 60, 60L}) {
            Map<String, Object> payload = payload(0, 60);
            payload.put("expires_at", integer);
            PushTestMessage.parse(payload, 0, 120, 0, 120);
        }
        for (String key : new String[] {"issued_at", "expires_at"}) {
            for (Object invalid : new Object[] {null, "1800000000", 1_800_000_000.0,
                    1_800_000_000.0f, true, BigInteger.valueOf(NOW)}) {
                Map<String, Object> payload = payload(NOW, NOW + 60);
                payload.put(key, invalid);
                assertThrows(IllegalArgumentException.class, () -> parse(payload));
            }
        }
    }

    @Test
    public void requiresExactlyAlarmTestType() {
        for (Object invalid : new Object[] {null, true, 1, "alarm", "ALARM_TEST",
                " alarm_test", "alarm_test "}) {
            Map<String, Object> payload = payload(NOW, NOW + 60);
            payload.put("type", invalid);
            assertThrows(IllegalArgumentException.class, () -> parse(payload));
        }
    }

    @Test
    public void requiresCanonicalLowercaseUuid() {
        for (Object invalid : new Object[] {null, UUID.fromString(EVENT_ID), EVENT_ID.toUpperCase(),
                "1-1-1-1-1", " " + EVENT_ID, EVENT_ID + " ",
                "c8ce5eb6-2670-44ce-a775-4577148d063g", "c8ce5eb6267044cea7754577148d063f"}) {
            Map<String, Object> payload = payload(NOW, NOW + 60);
            payload.put("event_id", invalid);
            assertThrows(IllegalArgumentException.class, () -> parse(payload));
        }
    }

    @Test
    public void requiresEveryFieldAndPayload() {
        assertThrows(IllegalArgumentException.class, () -> parse(null));
        for (String field : new String[] {"type", "event_id", "issued_at", "expires_at", "message"}) {
            Map<String, Object> payload = payload(NOW, NOW + 60);
            payload.remove(field);
            assertThrows(IllegalArgumentException.class, () -> parse(payload));
        }
    }

    @Test
    public void boundsMessageByUnicodeCodePointsAfterTrimming() {
        Map<String, Object> payload = payload(NOW, NOW + 60);
        payload.put("message", "\u2003  \uD83D\uDD14ą\u00A0");

        PushTestMessage parsed = PushTestMessage.parse(payload, NOW, 120, 30, 2);

        assertEquals("\uD83D\uDD14ą", parsed.message());
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, 120, 30, 1));
        payload.put("message", "ą".repeat(1_000));
        PushTestMessage.parse(payload, NOW, 120, 30, 1_000);
        payload.put("message", "ą".repeat(1_001));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, 120, 30, 1_000));
    }

    @Test
    public void rejectsBlankWrongTypeControlAndMalformedUnicodeMessages() {
        for (Object invalid : new Object[] {null, true, 1, "", "   ", "\u2003\u00A0",
                "Alarm\nTest", "\tAlarm", "Alarm\r", "Alarm\u0000", "Alarm\u007F",
                "Alarm\u0085", "Alarm\uD800", "\uDC00Alarm"}) {
            Map<String, Object> payload = payload(NOW, NOW + 60);
            payload.put("message", invalid);
            assertThrows(IllegalArgumentException.class, () -> parse(payload));
        }
    }

    @Test
    public void rejectsInvalidConfiguration() {
        Map<String, Object> payload = payload(NOW, NOW + 60);
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, -1, 120, 30, 120));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, 0, 30, 120));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, -1, 30, 120));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, 120, -1, 120));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, 120, 30, 0));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload, NOW, 120, 30, 1_001));
    }

    @Test
    public void validationErrorsNeverExposePayloadOrNestedParserException() {
        Map<String, Object> payload = payload(NOW, NOW + 60);
        payload.put("event_id", "private-token-value-do-not-log-12345");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> parse(payload));

        assertEquals("Invalid push test event ID.", exception.getMessage());
        assertNull(exception.getCause());
    }

    private static PushTestMessage parse(Map<String, ?> data) {
        return PushTestMessage.parse(data, NOW, 120, 30, 120);
    }

    private static Map<String, Object> payload(long issuedAt, long expiresAt) {
        Map<String, Object> data = new HashMap<>();
        data.put("type", "alarm_test");
        data.put("event_id", EVENT_ID);
        data.put("issued_at", issuedAt);
        data.put("expires_at", expiresAt);
        data.put("message", "Alarm testowy");
        return data;
    }
}
