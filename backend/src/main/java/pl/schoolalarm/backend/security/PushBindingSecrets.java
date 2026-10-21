package pl.schoolalarm.backend.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Challenge ciphertext uses the existing required key and a separate authenticated domain. */
@Component
public class PushBindingSecrets {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public PushBindingSecrets(@Value("${alarm.admin.mfa.encryption-key:}") String configuredKey) {
        byte[] decoded;
        try { decoded = Base64.getDecoder().decode(configuredKey); }
        catch (IllegalArgumentException ignored) { throw new IllegalStateException("ADMIN_MFA_ENCRYPTION_KEY must be a Base64-encoded 32-byte key"); }
        if (decoded.length != 32) throw new IllegalStateException("ADMIN_MFA_ENCRYPTION_KEY must be a Base64-encoded 32-byte key");
        key = new SecretKeySpec(decoded, "AES");
        Arrays.fill(decoded, (byte) 0);
    }

    public String nonce() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String encrypt(UUID device, UUID request, String tokenHash, String value) {
        try {
            byte[] iv = new byte[12]; random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(aad(device, request, tokenHash));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.US_ASCII));
            return "v1:" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(12 + encrypted.length).put(iv).put(encrypted).array());
        } catch (GeneralSecurityException ignored) { throw new IllegalStateException("Push binding encryption unavailable"); }
    }

    public String decrypt(UUID device, UUID request, String tokenHash, String value) {
        try {
            if (value == null || !value.startsWith("v1:")) throw new IllegalArgumentException();
            byte[] packed = Base64.getDecoder().decode(value.substring(3));
            if (packed.length < 29) throw new IllegalArgumentException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, packed, 0, 12));
            cipher.updateAAD(aad(device, request, tokenHash));
            return new String(cipher.doFinal(packed, 12, packed.length - 12), StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException | IllegalArgumentException ignored) { throw new IllegalStateException("Push binding decryption failed"); }
    }

    public static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (GeneralSecurityException ignored) { throw new IllegalStateException("SHA-256 unavailable"); }
    }

    public static boolean matches(String value, String digest) {
        return MessageDigest.isEqual(hash(value).getBytes(StandardCharsets.US_ASCII), digest.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] aad(UUID device, UUID request, String tokenHash) {
        return ("school-alarm/push-binding:v1:" + device + ":" + request + ":" + tokenHash).getBytes(StandardCharsets.US_ASCII);
    }
}
