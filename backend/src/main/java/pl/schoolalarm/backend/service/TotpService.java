package pl.schoolalarm.backend.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

@Component
public class TotpService {
    public static final String ALGORITHM = "SHA1";
    public static final int DIGITS = 6;
    public static final int PERIOD_SECONDS = 30;
    private static final int SECRET_BYTES = 20;
    private static final String HMAC_ALGORITHM = "Hmac" + ALGORITHM;
    private static final Pattern CODE_FORMAT = Pattern.compile("[0-9]{" + DIGITS + "}");
    private static final char[] BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private final SecureRandom random = new SecureRandom();

    public byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        random.nextBytes(secret);
        return secret;
    }

    public String base32(byte[] value) {
        StringBuilder result = new StringBuilder((value.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte item : value) {
            buffer = (buffer << 8) | (item & 0xff);
            bits += 8;
            while (bits >= 5) {
                result.append(BASE32[(buffer >>> (bits - 5)) & 31]);
                bits -= 5;
            }
        }
        if (bits > 0) {
            result.append(BASE32[(buffer << (5 - bits)) & 31]);
        }
        return result.toString();
    }

    public OptionalLong matchingStep(byte[] secret, String code, Instant time, long lastUsedStep) {
        if (code == null || !CODE_FORMAT.matcher(code).matches()) {
            return OptionalLong.empty();
        }
        long currentStep = time.getEpochSecond() / PERIOD_SECONDS;
        byte[] supplied = code.getBytes(StandardCharsets.US_ASCII);
        long matched = -1;
        for (long step = currentStep - 1; step <= currentStep + 1; step++) {
            if (step < 0) {
                continue;
            }
            boolean equal = MessageDigest.isEqual(supplied,
                    codeAt(secret, step).getBytes(StandardCharsets.US_ASCII));
            if (equal && step > lastUsedStep) {
                matched = step;
            }
        }
        return matched >= 0 ? OptionalLong.of(matched) : OptionalLong.empty();
    }

    public String codeAt(byte[] secret, long step) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
            int offset = digest[digest.length - 1] & 0x0f;
            int number = ((digest[offset] & 0x7f) << 24)
                    | ((digest[offset + 1] & 0xff) << 16)
                    | ((digest[offset + 2] & 0xff) << 8)
                    | (digest[offset + 3] & 0xff);
            return String.format(Locale.ROOT, "%0" + DIGITS + "d", number % 1_000_000);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("TOTP calculation unavailable", exception);
        }
    }
}
