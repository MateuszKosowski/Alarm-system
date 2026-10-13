package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import pl.schoolalarm.backend.config.AdminAttemptProperties;

class AdminAttemptLimiterTest {
    @Test
    void limitsMfaAcrossSessionsAndCaseVariationsAndResetsAfterWindow() {
        MutableClock clock = new MutableClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        }
        assertThat(limiter.allowMfaAttempt("OWNER")).isFalse();
        assertThat(limiter.allowMfaAttempt("another-owner")).isTrue();
        clock.advanceSeconds(300);
        assertThat(limiter.allowMfaAttempt("owner")).isTrue();
    }

    @Test
    void limitsPasswordAcrossSourceChangesAndAcrossUsernames() {
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(new MutableClock());
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allowPasswordAttempt("127.0.0.1", "owner")).isTrue();
        }
        assertThat(limiter.allowPasswordAttempt("127.0.0.1", "owner")).isFalse();
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allowPasswordAttempt("127.0.0.2", "owner")).isTrue();
            assertThat(limiter.allowPasswordAttempt("127.0.0.3", "owner")).isTrue();
        }
        assertThat(limiter.allowPasswordAttempt("127.0.0.4", "owner")).isFalse();
    }

    @Test
    void doesNotEvictActiveLimitsWhenBucketCapacityIsReached() {
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(new MutableClock());
        for (int i = 0; i < 5000; i++) {
            limiter.allowMfaAttempt("owner-" + i);
        }
        assertThat(limiter.allowMfaAttempt("new-owner")).isFalse();
        for (int i = 0; i < 4; i++) {
            assertThat(limiter.allowMfaAttempt("owner-0")).isTrue();
        }
        assertThat(limiter.allowMfaAttempt("owner-0")).isFalse();
    }

    @Test
    void honorsConfiguredPasswordLimitsWithoutConsumingBucketsOnRejectedAttempts() {
        MutableClock clock = new MutableClock();
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setWindow(Duration.ofSeconds(90));
        properties.setPasswordIpLimit(3);
        properties.setPasswordPairLimit(2);
        properties.setPasswordAccountLimit(4);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock, properties);

        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isFalse();
        assertThat(limiter.allowPasswordAttempt("source-1", "another-owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-1", "third-owner")).isFalse();
        assertThat(limiter.allowPasswordAttempt("source-2", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-2", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-3", "owner")).isFalse();
        clock.advanceSeconds(89);
        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isFalse();
        clock.advanceSeconds(1);
        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isTrue();
        assertThat(limiter.retryAfterSeconds()).isEqualTo(90);
    }

    @Test
    void honorsConfiguredMfaLimitCapacityAndFractionalRetryWindow() {
        MutableClock clock = new MutableClock();
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setWindow(Duration.ofMillis(1500));
        properties.setMaxBuckets(3);
        properties.setMfaLimit(2);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock, properties);

        assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("OWNER")).isTrue();
        assertThat(limiter.allowMfaAttempt("owner")).isFalse();
        assertThat(limiter.allowMfaAttempt("another-owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("third-owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("fourth-owner")).isFalse();
        assertThat(limiter.retryAfterSeconds()).isEqualTo(2);
        clock.advanceSeconds(2);
        assertThat(limiter.allowMfaAttempt("fourth-owner")).isTrue();
    }

}
