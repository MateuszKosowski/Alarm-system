package pl.schoolalarm.backend.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class SecurityPropertiesTest {
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"PT0S", "PT0.5S", "PT24H0.000000001S"})
    void rejectsAttemptWindowsThatDisableProtectionOrExceedTheSupportedRange(String value) {
        Duration window = value == null ? null : Duration.parse(value);
        AdminAttemptProperties admin = new AdminAttemptProperties();
        admin.setWindow(window);
        DeviceJoinAttemptProperties device = new DeviceJoinAttemptProperties();
        device.setWindow(window);

        assertThatThrownBy(admin::validate).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(device::validate).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 1_000_001})
    void rejectsInvalidAttemptLimitsAndBucketCapacity(int invalid) {
        List<Consumer<AdminAttemptProperties>> adminSettings = List.of(
                properties -> properties.setPasswordIpLimit(invalid),
                properties -> properties.setPasswordPairLimit(invalid),
                properties -> properties.setPasswordAccountLimit(invalid),
                properties -> properties.setMfaLimit(invalid),
                properties -> properties.setMaxBuckets(invalid));
        for (Consumer<AdminAttemptProperties> setting : adminSettings) {
            AdminAttemptProperties properties = new AdminAttemptProperties();
            setting.accept(properties);
            assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);
        }
        DeviceJoinAttemptProperties deviceAttempts = new DeviceJoinAttemptProperties();
        deviceAttempts.setMaxAttempts(invalid);
        assertThatThrownBy(deviceAttempts::validate).isInstanceOf(IllegalStateException.class);
        DeviceJoinAttemptProperties deviceBuckets = new DeviceJoinAttemptProperties();
        deviceBuckets.setMaxBuckets(invalid);
        assertThatThrownBy(deviceBuckets::validate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAdminCapacityTooSmallToReserveAllPasswordBuckets() {
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setMaxBuckets(2);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "School:Alarm", "School\nAlarm"})
    void rejectsMissingOrUnsafeAuthenticatorIssuers(String issuer) {
        AdminMfaProperties properties = new AdminMfaProperties();
        properties.setIssuer(issuer);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnOverlongAuthenticatorIssuerAndOverlongMfaLifetimes() {
        AdminMfaProperties issuer = new AdminMfaProperties();
        issuer.setIssuer("a".repeat(101));
        assertThatThrownBy(issuer::validate).isInstanceOf(IllegalStateException.class);
        AdminMfaProperties enrollment = new AdminMfaProperties();
        enrollment.setEnrollmentTtl(Duration.ofHours(1).plusNanos(1));
        assertThatThrownBy(enrollment::validate).isInstanceOf(IllegalStateException.class);
        AdminMfaProperties verification = new AdminMfaProperties();
        verification.setVerificationTtl(Duration.ofDays(7).plusNanos(1));
        assertThatThrownBy(verification::validate).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"PT0S", "PT0.5S"})
    void rejectsMissingOrEffectivelyDisabledMfaLifetimes(String value) {
        Duration duration = value == null ? null : Duration.parse(value);
        AdminMfaProperties enrollment = new AdminMfaProperties();
        enrollment.setEnrollmentTtl(duration);
        assertThatThrownBy(enrollment::validate).isInstanceOf(IllegalStateException.class);
        AdminMfaProperties verification = new AdminMfaProperties();
        verification.setVerificationTtl(duration);
        assertThatThrownBy(verification::validate).isInstanceOf(IllegalStateException.class);
    }
}
