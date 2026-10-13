package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalLong;

import org.springframework.stereotype.Service;

import pl.schoolalarm.backend.model.MfaRecord;
import pl.schoolalarm.backend.repository.MfaRepository;
import pl.schoolalarm.backend.security.MfaSecretCipher;

@Service
public class MfaService {
    private final MfaRepository repository;
    private final MfaSecretCipher cipher;
    private final TotpService totp;

    public MfaService(MfaRepository repository, MfaSecretCipher cipher, TotpService totp) {
        this.repository = repository;
        this.cipher = cipher;
        this.totp = totp;
    }

    public boolean isEnrolled(String username) {
        return repository.find(username).isPresent();
    }

    public boolean enroll(String username, byte[] secret, String code, Instant now) {
        OptionalLong step = totp.matchingStep(secret, code, now, -1);
        return step.isPresent() && repository.enroll(username, cipher.encrypt(username, secret),
                step.getAsLong());
    }

    public boolean verify(String username, String code, Instant now) {
        Optional<MfaRecord> record = repository.find(username);
        if (record.isEmpty()) {
            return false;
        }
        byte[] secret = cipher.decrypt(username, record.get().encryptedSecret());
        try {
            OptionalLong step = totp.matchingStep(secret, code, now, record.get().lastUsedStep());
            return step.isPresent() && repository.consumeStep(username, record.get().encryptedSecret(), step.getAsLong());
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }
}
