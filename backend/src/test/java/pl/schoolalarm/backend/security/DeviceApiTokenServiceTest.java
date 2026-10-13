package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class DeviceApiTokenServiceTest {
    private final DeviceApiTokenService tokens = new DeviceApiTokenService();

    @Test
    void generatesDistinctUrlSafeTokensWithThirtyTwoBytes() {
        Set<String> issued = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String token = tokens.generate();
            assertThat(tokens.isValid(token)).isTrue();
            assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
            assertThat(issued.add(token)).isTrue();
        }
    }

    @Test
    void storesStandardSha256RatherThanRawToken() {
        assertThat(tokens.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        String token = tokens.generate();
        assertThat(tokens.hash(token)).matches("[0-9a-f]{64}").doesNotContain(token);
    }

    @Test
    void rejectsMissingShortLongPaddedAndInvalidTokens() {
        for (String token : new String[] { null, "", "a".repeat(42), "a".repeat(44),
                "a".repeat(42) + "=", "a".repeat(42) + "+", "a".repeat(42) + "/",
                "a".repeat(42) + " ", "a".repeat(42) + "\n" }) {
            assertThat(tokens.isValid(token)).isFalse();
        }
    }
}
