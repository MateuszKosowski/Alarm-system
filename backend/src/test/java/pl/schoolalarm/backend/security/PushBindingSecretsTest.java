package pl.schoolalarm.backend.security;

import java.util.Base64;
import java.util.HashSet;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushBindingSecretsTest {
    private static final String TEST_KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
    private final PushBindingSecrets secrets = new PushBindingSecrets(TEST_KEY);

    @Test
    void issuesUnpredictableCanonicalThirtyTwoByteProofs() {
        var issued = new HashSet<String>();
        for (int index = 0; index < 100; index++) {
            String nonce = secrets.nonce();
            assertThat(nonce).matches("[A-Za-z0-9_-]{43}");
            assertThat(Base64.getUrlDecoder().decode(nonce)).hasSize(32);
            assertThat(issued.add(nonce)).isTrue();
        }
    }

    @Test
    void encryptedProofIsRandomizedAndCannotMoveBetweenDevicesRequestsOrRoutes() {
        UUID device = UUID.randomUUID();
        UUID request = UUID.randomUUID();
        String route = PushBindingSecrets.hash("test-only-pushy-address");
        String nonce = secrets.nonce();
        String ciphertext = secrets.encrypt(device, request, route, nonce);
        assertThat(ciphertext).doesNotContain(nonce);
        assertThat(secrets.encrypt(device, request, route, nonce)).isNotEqualTo(ciphertext);
        assertThat(secrets.decrypt(device, request, route, ciphertext)).isEqualTo(nonce);
        assertThatThrownBy(() -> secrets.decrypt(UUID.randomUUID(), request, route, ciphertext))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> secrets.decrypt(device, UUID.randomUUID(), route, ciphertext))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> secrets.decrypt(device, request, PushBindingSecrets.hash("other-route"), ciphertext))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new MfaSecretCipher(TEST_KEY).decrypt(device.toString(), ciphertext))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tamperedAndWrongKeyCiphertextsFailWithoutExposingTheirContents() {
        UUID device = UUID.randomUUID();
        UUID request = UUID.randomUUID();
        String route = PushBindingSecrets.hash("test-only-route");
        String nonce = secrets.nonce();
        String encrypted = secrets.encrypt(device, request, route, nonce);
        byte[] packed = Base64.getDecoder().decode(encrypted.substring(3));
        packed[packed.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(packed);
        for (String invalid : new String[]{null, "", "v2:unsupported", "v1:short", tampered}) {
            assertThatThrownBy(() -> secrets.decrypt(device, request, route, invalid))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Push binding decryption failed");
        }
        var wrongKey = new PushBindingSecrets(Base64.getEncoder().encodeToString(new byte[32]));
        assertThatThrownBy(() -> wrongKey.decrypt(device, request, route, encrypted))
                .isInstanceOf(IllegalStateException.class).hasMessage("Push binding decryption failed");
    }

    @Test
    void proofComparisonUsesDigestAndRejectsAnotherProof() {
        String proof = secrets.nonce();
        String digest = PushBindingSecrets.hash(proof);
        assertThat(digest).matches("[0-9a-f]{64}").doesNotContain(proof);
        assertThat(PushBindingSecrets.matches(proof, digest)).isTrue();
        assertThat(PushBindingSecrets.matches(secrets.nonce(), digest)).isFalse();
    }

    @Test
    void startupRejectsMissingMalformedAndWrongLengthKeys() {
        for (String invalid : new String[]{"", "bad!base64", "AAAA", Base64.getEncoder().encodeToString(new byte[31])}) {
            assertThatThrownBy(() -> new PushBindingSecrets(invalid))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("ADMIN_MFA_ENCRYPTION_KEY");
        }
    }
}
