package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class MfaSecretCipherTest {
    private final String key = Base64.getEncoder().encodeToString(new byte[32]);
    private final MfaSecretCipher cipher = new MfaSecretCipher(key);
    private final byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void encryptsWithIndependentNonceAndRecoversOnlyForCorrectUsername() {
        String first = cipher.encrypt("owner", secret);
        String second = cipher.encrypt("owner", secret);
        assertThat(first).startsWith("v1:").isNotEqualTo(second);
        assertThat(first).doesNotContain("12345678901234567890");
        assertThat(cipher.decrypt("owner", first)).isEqualTo(secret);
        assertThatThrownBy(() -> cipher.decrypt("another-owner", first))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTamperingAndWrongKey() {
        String encrypted = cipher.encrypt("owner", secret);
        byte[] packed = Base64.getDecoder().decode(encrypted.substring(3));
        packed[packed.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(packed);
        assertThatThrownBy(() -> cipher.decrypt("owner", tampered))
                .isInstanceOf(IllegalStateException.class);
        byte[] otherKey = new byte[32];
        otherKey[0] = 1;
        MfaSecretCipher otherCipher = new MfaSecretCipher(Base64.getEncoder().encodeToString(otherKey));
        assertThatThrownBy(() -> otherCipher.decrypt("owner", encrypted))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void failsClosedForMissingMalformedAndIncorrectLengthKeys() {
        for (String badKey : new String[] {"", "%%%", Base64.getEncoder().encodeToString(new byte[16])}) {
            assertThatThrownBy(() -> new MfaSecretCipher(badKey)).isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> cipher.decrypt("owner", "v2:invalid"))
                .isInstanceOf(IllegalStateException.class);
    }
}
