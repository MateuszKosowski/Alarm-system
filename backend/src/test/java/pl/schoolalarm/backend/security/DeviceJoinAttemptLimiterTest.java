package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import pl.schoolalarm.backend.config.DeviceJoinAttemptProperties;

class DeviceJoinAttemptLimiterTest {
    @Test
    void limitsSixtyAttemptsPerAddressAndResetsAfterOneMinute() {
        MutableClock clock = new MutableClock();
        DeviceJoinAttemptLimiter limiter = new DeviceJoinAttemptLimiter(clock);
        for (int i = 0; i < 60; i++) {
            assertThat(limiter.allow("192.0.2.1")).isTrue();
        }
        assertThat(limiter.allow("192.0.2.1")).isFalse();
        assertThat(limiter.allow("192.0.2.2")).isTrue();
        clock.advanceSeconds(59);
        assertThat(limiter.allow("192.0.2.1")).isFalse();
        clock.advanceSeconds(1);
        assertThat(limiter.allow("192.0.2.1")).isTrue();
    }

    @Test
    void capacityExhaustionDoesNotEvictAnExistingLimitAndExpiredCapacityCanBeReused() {
        MutableClock clock = new MutableClock();
        DeviceJoinAttemptLimiter limiter = new DeviceJoinAttemptLimiter(clock);
        for (int i = 0; i < 4096; i++) {
            assertThat(limiter.allow("address-" + i)).isTrue();
        }
        assertThat(limiter.allow("new-address")).isFalse();
        for (int i = 1; i < 60; i++) {
            assertThat(limiter.allow("address-0")).isTrue();
        }
        assertThat(limiter.allow("address-0")).isFalse();
        clock.advanceSeconds(60);
        assertThat(limiter.allow("new-address")).isTrue();
    }

    @Test
    void honorsConfiguredAttemptLimitCapacityAndFractionalRetryWindow() {
        MutableClock clock = new MutableClock();
        DeviceJoinAttemptProperties properties = new DeviceJoinAttemptProperties();
        properties.setWindow(Duration.ofMillis(1500));
        properties.setMaxAttempts(2);
        properties.setMaxBuckets(1);
        DeviceJoinAttemptLimiter limiter = new DeviceJoinAttemptLimiter(clock, properties);

        assertThat(limiter.allow("source-1")).isTrue();
        assertThat(limiter.allow("source-1")).isTrue();
        assertThat(limiter.allow("source-1")).isFalse();
        assertThat(limiter.allow("source-2")).isFalse();
        assertThat(limiter.retryAfterSeconds()).isEqualTo(2);
        clock.advanceSeconds(1);
        assertThat(limiter.allow("source-1")).isFalse();
        clock.advanceSeconds(1);
        assertThat(limiter.allow("source-2")).isTrue();
    }

}
