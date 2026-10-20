package pl.schoolalarm.backend.service;

import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import pl.schoolalarm.backend.dto.DeviceJoinRequest;
import pl.schoolalarm.backend.model.PlatformCode;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MembershipJoinRecoveryTest {
    private final MembershipJoinRecovery recovery = new MembershipJoinRecovery();
    private final DeviceApiTokenService random = new DeviceApiTokenService();

    @Test
    void credentialsAreDeterministicOnlyForTheSameRandomSecretAndAttempt() {
        UUID attempt = UUID.randomUUID();
        String secret = random.generate();
        String token = recovery.apiToken(attempt, secret);
        assertThat(token).isEqualTo(recovery.apiToken(attempt, secret)).isNotEqualTo(secret);
        assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
        assertThat(recovery.apiToken(UUID.randomUUID(), secret)).isNotEqualTo(token);
        assertThat(recovery.apiToken(attempt, random.generate())).isNotEqualTo(token);
        assertThat(recovery.recoveryHash(secret)).hasSize(64).isNotEqualTo(random.hash(token));
    }

    @Test
    void rejectsPartialOrNonCanonicalRecoveryButAllowsLegacyRequests() {
        String valid = random.generate();
        recovery.validate(request(null, null));
        recovery.validate(request(UUID.randomUUID(), valid));
        assertThatThrownBy(() -> recovery.validate(request(UUID.randomUUID(), null)))
                .isInstanceOf(MembershipApiException.class);
        assertThatThrownBy(() -> recovery.validate(request(null, valid)))
                .isInstanceOf(MembershipApiException.class);
        for (String invalid : new String[]{"", "a".repeat(42), "a".repeat(44), "a".repeat(43), "?".repeat(43)}) {
            assertThatThrownBy(() -> recovery.validate(request(UUID.randomUUID(), invalid)))
                    .isInstanceOf(MembershipApiException.class);
        }
    }

    @Test
    void requestHashDistinguishesFieldBoundariesNullsAndTeacherIdentity() {
        UUID id = UUID.randomUUID();
        String secret = random.generate();
        DeviceJoinRequest first = new DeviceJoinRequest("code", PlatformCode.ANDROID, "Anna", "Nowak", id, secret);
        DeviceJoinRequest second = new DeviceJoinRequest("code", PlatformCode.ANDROID, "Ann", "aNowak", id, secret);
        assertThat(recovery.requestHash(first)).isNotEqualTo(recovery.requestHash(second));
        assertThat(recovery.requestHash(new DeviceJoinRequest("code", PlatformCode.ANDROID, null, null)))
                .isNotEqualTo(recovery.requestHash(new DeviceJoinRequest("code", PlatformCode.ANDROID, "", "")));
        assertThat(first.toString()).doesNotContain("code=code", secret, "Anna", "Nowak");
    }

    private DeviceJoinRequest request(UUID requestId, String secret) {
        return new DeviceJoinRequest("code", PlatformCode.ANDROID, null, null, requestId, secret);
    }
}
