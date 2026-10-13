package pl.schoolalarm.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import pl.schoolalarm.backend.model.MfaRecord;
import pl.schoolalarm.backend.repository.MfaRepository;
import pl.schoolalarm.backend.security.MfaSecretCipher;

class MfaServiceTest {
    private final MfaRepository repository = mock(MfaRepository.class);
    private final TotpService totp = new TotpService();
    private final MfaSecretCipher cipher = new MfaSecretCipher(Base64.getEncoder().encodeToString(new byte[32]));
    private final MfaService service = new MfaService(repository, cipher, totp);
    private final byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
    private final Instant now = Instant.ofEpochSecond(3000);

    @Test
    void doesNotConsumeAlreadyUsedCode() {
        when(repository.find("owner")).thenReturn(Optional.of(
                new MfaRecord(cipher.encrypt("owner", secret), 100)));
        assertThat(service.verify("owner", totp.codeAt(secret, 100), now)).isFalse();
        verify(repository, never()).consumeStep(eq("owner"), anyString(), anyLong());
    }

    @Test
    void acceptsCodeOnlyIfAtomicRepositoryConsumptionSucceeds() {
        String encryptedSecret = cipher.encrypt("owner", secret);
        when(repository.find("owner")).thenReturn(Optional.of(
                new MfaRecord(encryptedSecret, 99)));
        AtomicBoolean consumed = new AtomicBoolean();
        when(repository.consumeStep("owner", encryptedSecret, 100))
                .thenAnswer(ignored -> consumed.compareAndSet(false, true));
        String code = totp.codeAt(secret, 100);
        assertThat(service.verify("owner", code, now)).isTrue();
        assertThat(service.verify("owner", code, now)).isFalse();
    }

    @Test
    void cannotEnrollWhenAnotherRequestAlreadyCreatedTheAccountRecord() {
        assertThat(service.enroll("owner", secret, totp.codeAt(secret, 100), now)).isFalse();
        verify(repository, never()).consumeStep(eq("owner"), anyString(), anyLong());
    }
}
