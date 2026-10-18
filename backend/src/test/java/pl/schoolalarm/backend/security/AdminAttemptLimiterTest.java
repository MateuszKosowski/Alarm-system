package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import pl.schoolalarm.backend.config.AdminAttemptProperties;

class AdminAttemptLimiterTest {
    @Test
    void mfaQuotaIsSharedAcrossSessionsAndCaseVariationsAndRefillsOneTokenPerMinute() {
        TestClock clock = new TestClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        }
        assertThat(limiter.reserveMfaAttempt("OWNER").allowed()).isFalse();
        assertThat(limiter.reserveMfaAttempt("OWNER").retryAfterSeconds()).isEqualTo(60);
        assertThat(limiter.allowMfaAttempt("another-owner")).isTrue();

        clock.advance(Duration.ofSeconds(60).minusNanos(1));
        assertThat(limiter.allowMfaAttempt("owner")).isFalse();
        clock.advance(Duration.ofNanos(1));
        assertThat(limiter.allowMfaAttempt("OWNER")).isTrue();
        assertThat(limiter.allowMfaAttempt("owner")).isFalse();
    }

    @Test
    void passwordPairAndAccountQuotasSurviveSourceAndCaseChanges() {
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(new TestClock());
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isTrue();
        }
        assertThat(limiter.reservePasswordAttempt("source-1", "OWNER").allowed()).isFalse();
        assertThat(limiter.reservePasswordAttempt("source-1", "owner").retryAfterSeconds()).isEqualTo(30);
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allowPasswordAttempt("source-2", "owner")).isTrue();
            assertThat(limiter.allowPasswordAttempt("source-3", "OWNER")).isTrue();
        }
        assertThat(limiter.reservePasswordAttempt("source-4", "owner").allowed()).isFalse();
        assertThat(limiter.reservePasswordAttempt("source-4", "owner").retryAfterSeconds()).isEqualTo(10);
        assertThat(limiter.allowPasswordAttempt("source-4", "another-owner")).isTrue();
    }

    @Test
    void passwordIpQuotaCannotBeBypassedByChangingUsernames() {
        TestClock clock = new TestClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        for (int i = 0; i < 20; i++) {
            assertThat(limiter.allowPasswordAttempt("shared-source", "owner-" + i)).isTrue();
        }
        assertThat(limiter.reservePasswordAttempt("shared-source", "new-owner").allowed()).isFalse();
        assertThat(limiter.reservePasswordAttempt("shared-source", "new-owner").retryAfterSeconds()).isEqualTo(15);
        assertThat(limiter.allowPasswordAttempt("another-source", "new-owner")).isTrue();

        clock.advance(Duration.ofSeconds(15));
        assertThat(limiter.allowPasswordAttempt("shared-source", "new-owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("shared-source", "yet-another-owner")).isFalse();
    }

    @Test
    void passwordAccountRefillsOneTokenEveryTenSecondsAcrossSourceChanges() {
        TestClock clock = new TestClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        for (int source = 0; source < 3; source++) {
            for (int attempt = 0; attempt < 10; attempt++) {
                assertThat(limiter.allowPasswordAttempt("source-" + source, "owner")).isTrue();
            }
        }
        clock.advance(Duration.ofSeconds(10).minusNanos(1));
        assertThat(limiter.allowPasswordAttempt("new-source", "owner")).isFalse();
        clock.advance(Duration.ofNanos(1));
        assertThat(limiter.allowPasswordAttempt("new-source", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("another-source", "OWNER")).isFalse();
    }

    @Test
    void rejectionByOnePasswordQuotaDoesNotConsumeAnyOtherQuota() {
        AdminAttemptProperties properties = properties(Duration.ofSeconds(90), 3, 2, 4);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(new TestClock(), properties);

        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-1", "owner")).isFalse();
        assertThat(limiter.allowPasswordAttempt("source-1", "another-owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-1", "third-owner")).isFalse();

        assertThat(limiter.allowPasswordAttempt("source-2", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-2", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-3", "owner")).isFalse();
        assertThat(limiter.allowPasswordAttempt("source-3", "new-owner-1")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-3", "new-owner-2")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-3", "new-owner-3")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source-3", "new-owner-4")).isFalse();
    }

    @Test
    void passwordRetryWaitsUntilAllRelevantQuotasHaveAtLeastOneToken() {
        TestClock clock = new TestClock();
        AdminAttemptProperties properties = properties(Duration.ofSeconds(6), 2, 1, 1);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock, properties);
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source", "another-owner")).isTrue();
        assertThat(limiter.reservePasswordAttempt("source", "owner").retryAfterSeconds()).isEqualTo(6);

        clock.advance(Duration.ofSeconds(3));
        assertThat(limiter.reservePasswordAttempt("source", "owner").allowed()).isFalse();
        assertThat(limiter.reservePasswordAttempt("source", "owner").retryAfterSeconds()).isEqualTo(3);
        clock.advance(Duration.ofSeconds(3));
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isFalse();
    }

    @Test
    void mfaRefillsGraduallyWithoutResettingEveryFiveMinutes() {
        TestClock clock = new TestClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        }
        for (int minute = 1; minute <= 6; minute++) {
            clock.advance(Duration.ofMinutes(1));
            assertThat(limiter.allowMfaAttempt("owner")).isTrue();
            assertThat(limiter.allowMfaAttempt("owner")).isFalse();
        }
    }

    @Test
    void mfaAndPasswordDoNotShareTheSameAccountQuota() {
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(new TestClock());
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        }
        assertThat(limiter.allowMfaAttempt("owner")).isFalse();
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allowPasswordAttempt("source", "owner")).isTrue();
        }
    }

    @Test
    void fullRegistryRejectsNewAccountsWithoutResettingAnActiveQuota() {
        TestClock clock = new TestClock();
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setWindow(Duration.ofMillis(1500));
        properties.setMaxBuckets(3);
        properties.setMfaLimit(2);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock, properties);

        assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("OWNER")).isTrue();
        assertThat(limiter.allowMfaAttempt("another-owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("third-owner")).isTrue();
        assertThat(limiter.reserveMfaAttempt("new-owner").allowed()).isFalse();
        assertThat(limiter.reserveMfaAttempt("new-owner").retryAfterSeconds()).isEqualTo(1);
        assertThat(limiter.reserveMfaAttempt("owner").retryAfterSeconds()).isEqualTo(1);

        clock.advance(Duration.ofMillis(749));
        assertThat(limiter.allowMfaAttempt("new-owner")).isFalse();
        clock.advance(Duration.ofMillis(1));
        assertThat(limiter.allowMfaAttempt("new-owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("owner")).isFalse();
    }

    @Test
    void registryCapacityFailureDoesNotConsumeExistingPasswordQuotas() {
        TestClock clock = new TestClock();
        AdminAttemptProperties properties = properties(Duration.ofSeconds(6), 2, 2, 2);
        properties.setMaxBuckets(3);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock, properties);
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isTrue();
        assertThat(limiter.reservePasswordAttempt("source", "another-owner").allowed()).isFalse();
        assertThat(limiter.reservePasswordAttempt("source", "another-owner").retryAfterSeconds()).isEqualTo(3);
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isTrue();
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isFalse();

        clock.advance(Duration.ofSeconds(3));
        assertThat(limiter.allowPasswordAttempt("new-source", "new-owner")).isFalse();
        assertThat(limiter.allowPasswordAttempt("source", "owner")).isTrue();
    }

    @Test
    void anActiveMfaQuotaIsNotRemovedAtItsOriginalFullRefillPeriodBoundary() {
        TestClock clock = new TestClock();
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setWindow(Duration.ofSeconds(3));
        properties.setMaxBuckets(3);
        properties.setMfaLimit(3);
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock, properties);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        }
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        clock.advance(Duration.ofSeconds(2));
        assertThat(limiter.allowMfaAttempt("OWNER")).isTrue();
        assertThat(limiter.allowMfaAttempt("owner")).isTrue();
        assertThat(limiter.allowMfaAttempt("owner")).isFalse();
    }

    @Test
    void longAndMissingUsernamesCannotEscapeTheNormalizedAccountQuota() {
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(new TestClock());
        String prefix = "A".repeat(255);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowMfaAttempt(prefix + i)).isTrue();
        }
        assertThat(limiter.allowMfaAttempt(prefix.toLowerCase() + "another-suffix")).isFalse();
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allowMfaAttempt(null)).isTrue();
        }
        assertThat(limiter.allowMfaAttempt("")).isFalse();
    }

    @Test
    void concurrentMfaRequestsCannotExceedTheAccountQuota() throws Exception {
        TestClock clock = new TestClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        assertThat(concurrentAdmissions(() -> limiter.reserveMfaAttempt("owner").allowed())).isEqualTo(5);
        clock.advance(Duration.ofSeconds(60));
        assertThat(concurrentAdmissions(() -> limiter.reserveMfaAttempt("owner").allowed())).isEqualTo(1);
    }

    @Test
    void concurrentPasswordRequestsCannotExceedTheSharedPairQuota() throws Exception {
        TestClock clock = new TestClock();
        AdminAttemptLimiter limiter = new AdminAttemptLimiter(clock);
        assertThat(concurrentAdmissions(() -> limiter.reservePasswordAttempt("source", "owner").allowed()))
                .isEqualTo(10);
        clock.advance(Duration.ofSeconds(30));
        assertThat(concurrentAdmissions(() -> limiter.reservePasswordAttempt("source", "owner").allowed()))
                .isEqualTo(1);
    }

    private long concurrentAdmissions(Callable<Boolean> request) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(12)) {
            for (int i = 0; i < 100; i++) {
                results.add(executor.submit(() -> {
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent requests did not start");
                    }
                    return request.call();
                }));
            }
            start.countDown();
            long allowed = 0;
            for (Future<Boolean> result : results) {
                if (result.get(5, TimeUnit.SECONDS)) {
                    allowed++;
                }
            }
            return allowed;
        }
    }

    private AdminAttemptProperties properties(Duration refillPeriod, int ip, int pair, int account) {
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setWindow(refillPeriod);
        properties.setPasswordIpLimit(ip);
        properties.setPasswordPairLimit(pair);
        properties.setPasswordAccountLimit(account);
        return properties;
    }

    private static final class TestClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));

        void advance(Duration duration) {
            now.updateAndGet(value -> value.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
