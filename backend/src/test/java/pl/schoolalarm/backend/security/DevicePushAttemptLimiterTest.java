package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import pl.schoolalarm.backend.config.PushApiProperties;
import pl.schoolalarm.backend.security.DevicePushAttemptLimiter.Operation;

class DevicePushAttemptLimiterTest {
    @Test
    void testQuotaRefillsOneTokenInsteadOfResettingTheWholeBurst() {
        TestClock clock = new TestClock();
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(clock, new PushApiProperties());
        UUID device = UUID.randomUUID();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").retryAfterSeconds()).isEqualTo(30);

        clock.advance(Duration.ofSeconds(30));
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isFalse();
    }

    @Test
    void sharedIpLimitCannotBeAvoidedByUsingAnotherInstallation() {
        PushApiProperties properties = new PushApiProperties();
        properties.setTestDeviceLimit(10);
        properties.setTestIpLimit(1);
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(new TestClock(), properties);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertThat(limiter.reserve(Operation.TEST, first, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, second, "192.0.2.1").allowed()).isFalse();
        assertThat(limiter.reserve(Operation.TEST, second, "192.0.2.2").allowed()).isTrue();
    }

    @Test
    void rejectedIpReservationDoesNotConsumeTheDeviceQuota() {
        PushApiProperties properties = new PushApiProperties();
        properties.setTestDeviceLimit(1);
        properties.setTestIpLimit(1);
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(new TestClock(), properties);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertThat(limiter.reserve(Operation.TEST, first, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, second, "192.0.2.1").allowed()).isFalse();
        assertThat(limiter.reserve(Operation.TEST, second, "192.0.2.2").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, second, "192.0.2.3").allowed()).isFalse();
    }

    @Test
    void statusPollingAndEndpointRegistrationDoNotUseTheAlarmTestQuota() {
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(new TestClock(), new PushApiProperties());
        UUID device = UUID.randomUUID();
        for (int index = 0; index < 2; index++) {
            assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isTrue();
        }
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isFalse();
        assertThat(limiter.reserve(Operation.STATUS, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.ENDPOINT, device, "192.0.2.1").allowed()).isTrue();
    }

    @Test
    void fullRegistryRejectsNewKeysWithoutEvictingTheExistingDeviceQuota() {
        PushApiProperties properties = new PushApiProperties();
        properties.setMaxBuckets(2);
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(new TestClock(), properties);
        UUID device = UUID.randomUUID();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, UUID.randomUUID(), "192.0.2.1").allowed()).isFalse();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.TEST, device, "192.0.2.1").allowed()).isFalse();
    }

    @Test
    void exhaustedSchoolStatusReceiptsAndSelfTestsDoNotConsumeCommandCapacity() {
        PushApiProperties properties = new PushApiProperties();
        properties.setSchoolStatusDeviceLimit(1);
        properties.setSchoolReceiptDeviceLimit(1);
        properties.setTestDeviceLimit(1);
        properties.setSchoolCommandDeviceLimit(1);
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(new TestClock(), properties);
        UUID device = UUID.randomUUID();
        for (Operation operation : new Operation[]{Operation.ALARM_STATUS, Operation.ALARM_RECEIPT, Operation.TEST}) {
            assertThat(limiter.reserve(operation, device, "192.0.2.1").allowed()).isTrue();
            assertThat(limiter.reserve(operation, device, "192.0.2.1").allowed()).isFalse();
        }
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, device, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, device, "192.0.2.1").allowed()).isFalse();
    }

    @Test
    void schoolNatAndInstallationQuotasAreBothAtomicAndRefillGradually() {
        PushApiProperties properties = new PushApiProperties();
        properties.setSchoolCommandDeviceLimit(1);
        properties.setSchoolCommandIpLimit(2);
        TestClock clock = new TestClock();
        DevicePushAttemptLimiter limiter = new DevicePushAttemptLimiter(clock, properties);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, first, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, second, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, third, "192.0.2.1").allowed()).isFalse();
        clock.advance(Duration.ofSeconds(30));
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, third, "192.0.2.1").allowed()).isTrue();
        // The IP regains a token at 30s, but the first installation has not yet regained its 60s token.
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, first, "192.0.2.2").retryAfterSeconds()).isEqualTo(30);
        clock.advance(Duration.ofSeconds(30));
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, first, "192.0.2.1").allowed()).isTrue();
        assertThat(limiter.reserve(Operation.ALARM_COMMAND, second, "192.0.2.1").allowed()).isFalse();
    }

    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-10-19T12:00:00Z");
        void advance(Duration duration) { now = now.plus(duration); }
        @Override
        public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
        @Override
        public Instant instant() { return now; }
    }
}
