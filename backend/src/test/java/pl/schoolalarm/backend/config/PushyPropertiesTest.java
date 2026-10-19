package pl.schoolalarm.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class PushyPropertiesTest {
    @Test
    void defaultsStartWithoutAnApiKeyAndUseBoundedTimeoutsAndPhoneCompatibleTestLifetime() {
        PushyProperties properties = new PushyProperties();

        assertThatCode(properties::validate).doesNotThrowAnyException();
        assertThat(properties.isConfigured()).isFalse();
        assertThat(properties.getConnectTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.getRequestTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.getTestTtl()).isEqualTo(Duration.ofSeconds(120));
        assertThat(properties.getMaxMessageLength()).isEqualTo(240);
        assertThat(properties.getMaxTestTtlSeconds()).isEqualTo(300);
        assertThat(properties.getClockSkewSeconds()).isEqualTo(30);
    }

    @Test
    void neverIncludesTheSecretInItsTextRepresentation() {
        PushyProperties properties = new PushyProperties();
        properties.setSecretApiKey("unit-test-secret-never-real");

        assertThat(properties.toString()).contains("REDACTED", "configured=true")
                .doesNotContain("unit-test-secret-never-real");
    }

    @Test
    void rejectsInvalidConfigurationWithoutRepeatingItsSecretValue() {
        PushyProperties properties = new PushyProperties();
        properties.setSecretApiKey("example\ninvalid-key");

        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class)
                .hasMessage("PUSHY_SECRET_API_KEY has an invalid format");
    }

    @Test
    void rejectsTestLifetimesTheAndroidReceiverWouldNotAccept() {
        PushyProperties properties = new PushyProperties();
        for (Duration value : new Duration[]{null, Duration.ZERO, Duration.ofMillis(500),
                Duration.ofMillis(1500), Duration.ofSeconds(301)}) {
            properties.setTestTtl(value);
            assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("PUSHY_TEST_TTL");
        }
    }

    @Test
    void rejectsUnboundedOrMissingTimeoutsAndMessageLimits() {
        PushyProperties properties = new PushyProperties();
        properties.setConnectTimeout(Duration.ZERO);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSHY_CONNECT_TIMEOUT");
        properties.setConnectTimeout(Duration.ofSeconds(5));
        properties.setRequestTimeout(Duration.ofMinutes(5));
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSHY_REQUEST_TIMEOUT");
        properties.setRequestTimeout(Duration.ofSeconds(10));
        properties.setMaxMessageLength(1001);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSH_TEST_MAX_MESSAGE_LENGTH");
    }

    @Test
    void validatesTheSharedMobilePolicyAndRejectsAMessageLimitThatCannotFitTheServerTest() {
        PushyProperties properties = new PushyProperties();
        properties.setMaxTestTtlSeconds(3601);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSH_TEST_MAX_TTL_SECONDS");
        properties.setMaxTestTtlSeconds(300);
        properties.setClockSkewSeconds(301);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSH_TEST_CLOCK_SKEW_SECONDS");
        properties.setClockSkewSeconds(-1);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSH_TEST_CLOCK_SKEW_SECONDS");
        properties.setClockSkewSeconds(0);
        properties.setMaxMessageLength(10);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSH_TEST_MAX_MESSAGE_LENGTH");
    }

    @Test
    void queuedTestLifetimeMustFitTheConfiguredMobileMaximum() {
        PushyProperties properties = new PushyProperties();
        properties.setMaxTestTtlSeconds(60);
        assertThatThrownBy(properties::validate).hasMessageContaining("PUSHY_TEST_TTL");
        properties.setTestTtl(Duration.ofSeconds(60));

        assertThatCode(properties::validate).doesNotThrowAnyException();
    }
}
