package pl.schoolalarm.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PushOutboxPropertiesTest {
    @Test
    void defaultsBoundRecoveryAndGiveSlowRequestsTimeToCompleteTheirLease() {
        PushOutboxProperties properties = new PushOutboxProperties();

        assertThatCode(properties::validate).doesNotThrowAnyException();
        assertThat(properties.isEnabled()).isTrue();
        assertThat(properties.getRecoveryBackoff()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.getContentionBackoff()).isEqualTo(Duration.ofMillis(250));
        assertThat(properties.getStallTimeout()).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.getQueryTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.getLease()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.getBatchSize()).isEqualTo(10);
        assertThat(properties.getMaxAttempts()).isEqualTo(5);
    }

    @Test
    void retriesIncreaseExponentiallyAndStopAtTheConfiguredCap() {
        PushOutboxProperties properties = new PushOutboxProperties();

        assertThat(properties.retryDelay(Integer.MIN_VALUE)).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.retryDelay(0)).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.retryDelay(1)).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.retryDelay(2)).isEqualTo(Duration.ofSeconds(4));
        assertThat(properties.retryDelay(3)).isEqualTo(Duration.ofSeconds(8));
        assertThat(properties.retryDelay(4)).isEqualTo(Duration.ofSeconds(16));
        assertThat(properties.retryDelay(5)).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.retryDelay(20)).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.retryDelay(Integer.MAX_VALUE)).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void honorsConfiguredBackoffWithoutResettingAtEachWindow() {
        PushOutboxProperties properties = new PushOutboxProperties();
        properties.setInitialBackoff(Duration.ofSeconds(3));
        properties.setMaxBackoff(Duration.ofSeconds(10));

        assertThatCode(properties::validate).doesNotThrowAnyException();
        assertThat(properties.retryDelay(1)).isEqualTo(Duration.ofSeconds(3));
        assertThat(properties.retryDelay(2)).isEqualTo(Duration.ofSeconds(6));
        assertThat(properties.retryDelay(3)).isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.retryDelay(4)).isEqualTo(Duration.ofSeconds(10));
    }

    @ParameterizedTest
    @MethodSource("invalidProperties")
    void refusesUnboundedOrContradictorySettings(Consumer<PushOutboxProperties> configure, String expectedName) {
        PushOutboxProperties properties = new PushOutboxProperties();
        configure.accept(properties);

        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(expectedName);
    }

    @Test
    void acceptsBothInclusiveBoundsForRecoveryContentionAndStallDetection() {
        PushOutboxProperties properties = new PushOutboxProperties();
        properties.setRecoveryBackoff(Duration.ofMillis(100));
        properties.setContentionBackoff(Duration.ofMillis(10));
        properties.setStallTimeout(Duration.ofSeconds(5));
        properties.setQueryTimeout(Duration.ofSeconds(1));

        assertThatCode(properties::validate).doesNotThrowAnyException();

        properties.setRecoveryBackoff(Duration.ofMinutes(5));
        properties.setContentionBackoff(Duration.ofSeconds(10));
        properties.setStallTimeout(Duration.ofMinutes(30));
        properties.setQueryTimeout(Duration.ofSeconds(30));

        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    private static Stream<Arguments> invalidProperties() {
        return Stream.of(
                invalid(p -> p.setRecoveryBackoff(null), "PUSH_OUTBOX_RECOVERY_BACKOFF"),
                invalid(p -> p.setRecoveryBackoff(Duration.ofMillis(100).minusNanos(1)), "PUSH_OUTBOX_RECOVERY_BACKOFF"),
                invalid(p -> p.setRecoveryBackoff(Duration.ofMinutes(5).plusNanos(1)), "PUSH_OUTBOX_RECOVERY_BACKOFF"),
                invalid(p -> p.setContentionBackoff(null), "PUSH_OUTBOX_CONTENTION_BACKOFF"),
                invalid(p -> p.setContentionBackoff(Duration.ofMillis(10).minusNanos(1)), "PUSH_OUTBOX_CONTENTION_BACKOFF"),
                invalid(p -> p.setContentionBackoff(Duration.ofSeconds(10).plusNanos(1)), "PUSH_OUTBOX_CONTENTION_BACKOFF"),
                invalid(p -> p.setStallTimeout(null), "PUSH_OUTBOX_STALL_TIMEOUT"),
                invalid(p -> p.setStallTimeout(Duration.ofSeconds(5).minusNanos(1)), "PUSH_OUTBOX_STALL_TIMEOUT"),
                invalid(p -> p.setStallTimeout(Duration.ofMinutes(30).plusNanos(1)), "PUSH_OUTBOX_STALL_TIMEOUT"),
                invalid(p -> p.setQueryTimeout(null), "PUSH_OUTBOX_QUERY_TIMEOUT"),
                invalid(p -> p.setQueryTimeout(Duration.ofMillis(999)), "PUSH_OUTBOX_QUERY_TIMEOUT"),
                invalid(p -> p.setQueryTimeout(Duration.ofSeconds(31)), "PUSH_OUTBOX_QUERY_TIMEOUT"),
                invalid(p -> p.setQueryTimeout(Duration.ofMillis(1_500)), "PUSH_OUTBOX_QUERY_TIMEOUT"),
                invalid(p -> p.setLease(Duration.ofSeconds(4)), "PUSH_OUTBOX_LEASE"),
                invalid(p -> p.setLease(Duration.ofMinutes(6)), "PUSH_OUTBOX_LEASE"),
                invalid(p -> p.setInitialBackoff(Duration.ZERO), "PUSH_OUTBOX_INITIAL_BACKOFF"),
                invalid(p -> p.setInitialBackoff(Duration.ofSeconds(31)), "PUSH_OUTBOX_MAX_BACKOFF"),
                invalid(p -> p.setMaxBackoff(Duration.ofSeconds(1)), "PUSH_OUTBOX_MAX_BACKOFF"),
                invalid(p -> p.setMaxBackoff(Duration.ofHours(2)), "PUSH_OUTBOX_MAX_BACKOFF"),
                invalid(p -> p.setBatchSize(0), "PUSH_OUTBOX_BATCH_SIZE"),
                invalid(p -> p.setBatchSize(101), "PUSH_OUTBOX_BATCH_SIZE"),
                invalid(p -> p.setMaxAttempts(0), "PUSH_OUTBOX_MAX_ATTEMPTS"),
                invalid(p -> p.setMaxAttempts(21), "PUSH_OUTBOX_MAX_ATTEMPTS"));
    }

    private static Arguments invalid(Consumer<PushOutboxProperties> configure, String name) {
        return Arguments.of(configure, name);
    }
}
