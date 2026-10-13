package pl.schoolalarm.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class TotpServiceTest {
    private final TotpService totp = new TotpService();
    private final byte[] rfcSecret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void matchesRfc6238Sha1TestVectorsWithSixDigits() {
        long[] timestamps = {59, 1111111109, 1111111111, 1234567890, 2000000000, 20000000000L};
        String[] expected = {"287082", "081804", "050471", "005924", "279037", "353130"};
        for (int i = 0; i < timestamps.length; i++) {
            assertThat(totp.codeAt(rfcSecret, timestamps[i] / 30)).isEqualTo(expected[i]);
        }
    }

    @Test
    void acceptsOnlyCurrentStepAndOneAdjacentStepAndRejectsReplays() {
        Instant now = Instant.ofEpochSecond(3000);
        assertThat(totp.matchingStep(rfcSecret, totp.codeAt(rfcSecret, 99), now, -1)).hasValue(99);
        assertThat(totp.matchingStep(rfcSecret, totp.codeAt(rfcSecret, 100), now, -1)).hasValue(100);
        assertThat(totp.matchingStep(rfcSecret, totp.codeAt(rfcSecret, 101), now, -1)).hasValue(101);
        assertThat(totp.matchingStep(rfcSecret, totp.codeAt(rfcSecret, 98), now, -1)).isEmpty();
        assertThat(totp.matchingStep(rfcSecret, totp.codeAt(rfcSecret, 102), now, -1)).isEmpty();
        assertThat(totp.matchingStep(rfcSecret, totp.codeAt(rfcSecret, 100), now, 100)).isEmpty();
        assertThat(totp.matchingStep(rfcSecret, "12345", now, -1)).isEmpty();
        assertThat(totp.matchingStep(rfcSecret, "１２３４５６", now, -1)).isEmpty();
        assertThat(totp.matchingStep(rfcSecret, null, now, -1)).isEmpty();
    }

    @Test
    void base32HasNoPaddingAndMatchesKnownVector() {
        assertThat(totp.base32("12345678901234567890".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(totp.base32("foo".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6");
        assertThat(totp.newSecret()).hasSize(20);
        assertThat(totp.newSecret()).isNotEqualTo(totp.newSecret());
    }
}
