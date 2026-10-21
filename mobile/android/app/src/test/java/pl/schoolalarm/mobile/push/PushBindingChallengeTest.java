package pl.schoolalarm.mobile.push;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertFalse;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public final class PushBindingChallengeTest {
    static final String REQUEST = "3370bd26-c023-4fce-a2b6-cbd5623fa8f3";
    static final String DEVICE = "364ebbe3-c88a-4e9b-bd79-2c4b96e9bf44";
    static final String NONCE = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
    static final long NOW = 1_800_000_000;

    @Test
    public void acceptsCanonicalShortLivedControlMessageWithoutAlarmFields() {
        Map<String, Object> input = payload();
        PushBindingChallenge result = parse(input);
        input.put("nonce", "changed");
        assertEquals(REQUEST, result.requestId);
        assertEquals(DEVICE, result.deviceId);
        assertEquals(NONCE, result.nonce);
        assertEquals(NOW + 120, result.expiresAt);
        assertFalse(result.toString().contains(NONCE));
        assertThrows(IllegalArgumentException.class,
                () -> PushTestMessage.parse(payload(), NOW, 600, 30, 240));
    }

    @Test
    public void refusesUnknownTypesMissingKeysAndAlarmContamination() {
        for (String type : new String[] {"alarm_test", "alarm_start", "alarm_cancel", "unknown"}) {
            Map<String, Object> input = payload();
            input.put("type", type);
            assertThrows(IllegalArgumentException.class, () -> parse(input));
        }
        for (String field : PushBindingChallenge.FIELDS) {
            Map<String, Object> input = payload();
            input.remove(field);
            assertThrows(IllegalArgumentException.class, () -> parse(input));
        }
        Map<String, Object> extra = payload();
        extra.put("message", "A control message cannot request user-visible signaling");
        assertThrows(IllegalArgumentException.class, () -> parse(extra));
        assertThrows(IllegalArgumentException.class, () -> parse(null));
    }

    @Test
    public void identifiersMustBeCanonicalAndErrorsDoNotRevealInput() {
        for (String field : new String[] {"request_id", "device_id"}) {
            for (Object invalid : new Object[] {DEVICE.toUpperCase(), "1-1-1-1-1", "sensitive-invalid-identifier", 123L}) {
                Map<String, Object> input = payload();
                input.put(field, invalid);
                IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> parse(input));
                assertFalse(failure.getMessage().contains(invalid.toString()));
            }
        }
    }

    @Test
    public void proofMustBeCanonicalBase64UrlEncodingOfExactly32Bytes() {
        for (Object invalid : new Object[] {NONCE + "=", NONCE.substring(1), NONCE.substring(0, 42) + "B",
                NONCE.substring(0, 42) + "+", "not-a-valid-secret-proof", 123L}) {
            Map<String, Object> input = payload();
            input.put("nonce", invalid);
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> parse(input));
            assertFalse(failure.getMessage().contains(invalid.toString()));
        }
    }

    @Test
    public void expirationIsExclusiveAndDoesNotGetAnExtraSkewWindow() {
        Map<String, Object> input = payload();
        input.put("issued_at", NOW - 120);
        input.put("expires_at", NOW);
        assertThrows(IllegalArgumentException.class, () -> parse(input));
        input.put("expires_at", NOW + 1);
        parse(input);
    }

    @Test
    public void validatesTtlSkewAndOrderedNonnegativeTimestampsWithoutOverflow() {
        Map<String, Object> input = payload();
        input.put("expires_at", NOW + 600);
        parse(input);
        input.put("expires_at", NOW + 601);
        assertThrows(IllegalArgumentException.class, () -> parse(input));
        input.put("issued_at", NOW + 30);
        input.put("expires_at", NOW + 60);
        parse(input);
        input.put("issued_at", NOW + 31);
        assertThrows(IllegalArgumentException.class, () -> parse(input));
        input.put("issued_at", -1L);
        input.put("expires_at", Long.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> parse(input));
        input.put("issued_at", Long.MAX_VALUE - 1);
        assertThrows(IllegalArgumentException.class, () -> parse(input));
        input.put("issued_at", NOW);
        input.put("expires_at", NOW);
        assertThrows(IllegalArgumentException.class, () -> parse(input));
    }

    @Test
    public void timestampsMustBeActualIntegerValues() {
        for (String field : new String[] {"issued_at", "expires_at"}) {
            for (Object value : new Object[] {Double.valueOf(NOW), Float.valueOf(NOW), "1800000000", true,
                    BigInteger.valueOf(NOW)}) {
                Map<String, Object> input = payload();
                input.put(field, value);
                assertThrows(IllegalArgumentException.class, () -> parse(input));
            }
        }
    }

    static Map<String, Object> payload() {
        Map<String, Object> input = new HashMap<>();
        input.put("type", PushBindingChallenge.TYPE);
        input.put("request_id", REQUEST);
        input.put("device_id", DEVICE);
        input.put("nonce", NONCE);
        input.put("issued_at", NOW);
        input.put("expires_at", NOW + 120);
        return input;
    }

    private static PushBindingChallenge parse(Map<String, ?> payload) {
        return PushBindingChallenge.parse(payload, NOW, 600, 30);
    }
}
