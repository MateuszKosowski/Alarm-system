package pl.schoolalarm.backend.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.stereotype.Service;

import pl.schoolalarm.backend.dto.DeviceJoinRequest;

/** The installation supplies and durably retains a random 256-bit secret before its first join. */
@Service
public final class MembershipJoinRecovery {

    public void validate(DeviceJoinRequest request) {
        if ((request.requestId() == null) != (request.recoveryToken() == null)) {
            throw new MembershipApiException(400, "INVALID_JOIN_RECOVERY",
                    "Identyfikator próby i token odzyskania muszą występować razem.");
        }
        if (request.recoveryToken() != null) {
            try {
                byte[] decoded = Base64.getUrlDecoder().decode(request.recoveryToken());
                if (decoded.length != 32 || !Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(decoded).equals(request.recoveryToken())) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException exception) {
                throw new MembershipApiException(400, "INVALID_JOIN_RECOVERY",
                        "Token odzyskania ma nieprawidłowy format.");
            }
        }
    }

    public String apiToken(UUID requestId, String recoveryToken) {
        MessageDigest digest = digest("schoolalarm-membership-api-token-v1");
        field(digest, requestId.toString());
        field(digest, recoveryToken);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest());
    }

    public String recoveryHash(String recoveryToken) {
        MessageDigest digest = digest("schoolalarm-membership-recovery-v1");
        field(digest, recoveryToken);
        return HexFormat.of().formatHex(digest.digest());
    }

    public String requestHash(DeviceJoinRequest request) {
        MessageDigest digest = digest("schoolalarm-membership-request-v1");
        field(digest, request.code());
        field(digest, request.platform().name());
        field(digest, request.firstName());
        field(digest, request.lastName());
        return HexFormat.of().formatHex(digest.digest());
    }

    public boolean matches(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                actual.getBytes(StandardCharsets.US_ASCII));
    }

    private static MessageDigest digest(String domain) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            field(digest, domain);
            return digest;
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void field(MessageDigest digest, String value) {
        if (value == null) {
            digest.update(ByteBuffer.allocate(4).putInt(-1).array());
        } else {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
            digest.update(bytes);
        }
    }
}
