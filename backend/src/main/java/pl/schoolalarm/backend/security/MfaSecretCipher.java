package pl.schoolalarm.backend.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MfaSecretCipher {
    private static final String VERSION = "v1:";
    private static final int NONCE_BYTES = 12;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public MfaSecretCipher(@Value("${alarm.admin.mfa.encryption-key:}") String configuredKey) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(configuredKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("ADMIN_MFA_ENCRYPTION_KEY must be a Base64-encoded 32-byte key");
        }
        if (decoded.length != 32) {
            throw new IllegalStateException("ADMIN_MFA_ENCRYPTION_KEY must be a Base64-encoded 32-byte key");
        }
        key = new SecretKeySpec(decoded, "AES");
        Arrays.fill(decoded, (byte) 0);
    }

    public String encrypt(String username, byte[] secret) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(aad(username));
            byte[] ciphertext = cipher.doFinal(secret);
            byte[] packed = ByteBuffer.allocate(nonce.length + ciphertext.length)
                    .put(nonce).put(ciphertext).array();
            return VERSION + Base64.getEncoder().encodeToString(packed);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("MFA secret encryption unavailable", exception);
        }
    }

    public byte[] decrypt(String username, String encryptedSecret) {
        try {
            if (encryptedSecret == null || !encryptedSecret.startsWith(VERSION)) {
                throw new IllegalArgumentException("Unsupported format");
            }
            byte[] packed = Base64.getDecoder().decode(encryptedSecret.substring(VERSION.length()));
            if (packed.length < NONCE_BYTES + 16 + 1) {
                throw new IllegalArgumentException("Invalid encrypted secret");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(128, packed, 0, NONCE_BYTES));
            cipher.updateAAD(aad(username));
            return cipher.doFinal(packed, NONCE_BYTES, packed.length - NONCE_BYTES);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new IllegalStateException("MFA secret decryption failed", exception);
        }
    }

    private byte[] aad(String username) {
        return ("school-alarm/admin-mfa:v1:" + username).getBytes(StandardCharsets.UTF_8);
    }
}
