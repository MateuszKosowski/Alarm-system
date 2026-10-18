package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import pl.schoolalarm.backend.config.DeviceJoinAttemptProperties;

class DeviceJoinAttemptLimiterTest {
    @Test
    void permitsInitialBurstAndRefillsOneTokenEachSecondPerAddress() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = new DeviceJoinAttemptLimiter(clock);
        for (int i = 0; i < 60; i++) {
            assertThat(limiter.reserve("192.0.2.1").allowed()).isTrue();
        }
        assertThat(limiter.reserve("192.0.2.1").allowed()).isFalse();
        assertThat(limiter.reserve("192.0.2.1").retryAfterSeconds()).isEqualTo(1);
        assertThat(limiter.reserve("192.0.2.2").allowed()).isTrue();

        clock.advance(Duration.ofNanos(999_999_999));
        assertThat(limiter.reserve("192.0.2.1").allowed()).isFalse();
        clock.advance(Duration.ofNanos(1));
        assertThat(limiter.reserve("192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve("192.0.2.1").allowed()).isFalse();
    }

    @Test
    void ongoingTrafficNeverReceivesAPeriodicResetToFullCapacity() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 4, Duration.ofSeconds(4), 10);
        for (int i = 0; i < 4; i++) {
            assertThat(limiter.allow("source")).isTrue();
        }

        for (int second = 1; second <= 8; second++) {
            clock.advance(Duration.ofSeconds(1));
            assertThat(limiter.allow("source")).isTrue();
            assertThat(limiter.allow("source")).isFalse();
        }
    }

    @Test
    void rejectedAttemptsDoNotPostponeTheNextRefill() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 1, Duration.ofSeconds(3), 10);
        assertThat(limiter.allow("source")).isTrue();
        assertThat(limiter.reserve("source").retryAfterSeconds()).isEqualTo(3);

        clock.advance(Duration.ofMillis(1001));
        assertThat(limiter.reserve("source").retryAfterSeconds()).isEqualTo(2);
        clock.advance(Duration.ofMillis(1000));
        assertThat(limiter.reserve("source").retryAfterSeconds()).isEqualTo(1);
        clock.advance(Duration.ofMillis(998));
        assertThat(limiter.allow("source")).isFalse();
        clock.advance(Duration.ofMillis(1));
        assertThat(limiter.allow("source")).isTrue();
    }

    @Test
    void idleTimeCannotAccumulateMoreThanTheConfiguredCapacity() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 3, Duration.ofSeconds(3), 10);
        assertThat(limiter.allow("source")).isTrue();
        clock.advance(Duration.ofHours(12));

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.allow("source")).isTrue();
        }
        assertThat(limiter.allow("source")).isFalse();
    }

    @Test
    void fullRegistryRejectsNewSourcesWithoutEvictingAnExistingQuota() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 2, Duration.ofSeconds(2), 3);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.allow("source-" + i)).isTrue();
        }
        assertThat(limiter.reserve("new-source").allowed()).isFalse();
        assertThat(limiter.reserve("new-source").retryAfterSeconds()).isEqualTo(1);

        assertThat(limiter.allow("source-0")).isTrue();
        assertThat(limiter.allow("source-0")).isFalse();
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.allow("new-source")).isTrue();
        assertThat(limiter.allow("source-0")).isTrue();
        assertThat(limiter.allow("source-0")).isFalse();
    }

    @Test
    void partiallyRefilledBucketCannotBeRemovedAtItsOldWindowBoundary() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 3, Duration.ofSeconds(3), 1);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.allow("source")).isTrue();
        }
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.allow("source")).isTrue();
        assertThat(limiter.allow("new-source")).isFalse();

        clock.advance(Duration.ofSeconds(2));
        assertThat(limiter.reserve("new-source").allowed()).isFalse();
        assertThat(limiter.reserve("new-source").retryAfterSeconds()).isEqualTo(1);
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.allow("new-source")).isTrue();
    }

    @Test
    void fractionalIntervalsRoundRetryUpAndRegistryWaitsForACompletelyFullBucket() {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 2, Duration.ofMillis(1500), 1);
        assertThat(limiter.allow("source")).isTrue();
        assertThat(limiter.allow("source")).isTrue();
        assertThat(limiter.reserve("source").retryAfterSeconds()).isEqualTo(1);
        assertThat(limiter.reserve("new-source").retryAfterSeconds()).isEqualTo(2);

        clock.advance(Duration.ofMillis(1499));
        assertThat(limiter.allow("new-source")).isFalse();
        assertThat(limiter.reserve("new-source").retryAfterSeconds()).isEqualTo(1);
        clock.advance(Duration.ofMillis(1));
        assertThat(limiter.allow("new-source")).isTrue();
    }

    @Test
    void missingAddressesShareOneQuota() {
        DeviceJoinAttemptLimiter limiter = limiter(new TestClock(), 2, Duration.ofSeconds(2), 10);
        assertThat(limiter.allow(null)).isTrue();
        assertThat(limiter.allow("")).isTrue();
        assertThat(limiter.allow(null)).isFalse();
        assertThat(limiter.allow("")).isFalse();
    }

    @Test
    void concurrentRequestsCannotSpendTheSameTokensTwice() throws Exception {
        TestClock clock = new TestClock();
        DeviceJoinAttemptLimiter limiter = limiter(clock, 7, Duration.ofSeconds(7), 10);
        assertThat(concurrentAdmissions(limiter)).isEqualTo(7);
        clock.advance(Duration.ofSeconds(1));
        assertThat(concurrentAdmissions(limiter)).isEqualTo(1);
    }

    private long concurrentAdmissions(DeviceJoinAttemptLimiter limiter) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(12)) {
            for (int i = 0; i < 100; i++) {
                results.add(executor.submit(() -> {
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent requests did not start");
                    }
                    return limiter.reserve("shared-source").allowed();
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

    private DeviceJoinAttemptLimiter limiter(TestClock clock, int capacity, Duration refillPeriod, int maxBuckets) {
        DeviceJoinAttemptProperties properties = new DeviceJoinAttemptProperties();
        properties.setMaxAttempts(capacity);
        properties.setWindow(refillPeriod);
        properties.setMaxBuckets(maxBuckets);
        return new DeviceJoinAttemptLimiter(clock, properties);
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
