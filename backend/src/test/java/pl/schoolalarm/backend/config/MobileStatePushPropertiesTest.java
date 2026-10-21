package pl.schoolalarm.backend.config;

import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MobileStatePushPropertiesTest {
    @ParameterizedTest
    @MethodSource("invalidTtls")
    void validatesReceiverCompatibleWholeSecondLifetime(Duration ttl) {
        MobileStatePushProperties properties = new MobileStatePushProperties();
        properties.setTtl(ttl);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MOBILE_STATE_PUSH_TTL");
    }

    @org.junit.jupiter.api.Test
    void acceptsDefaultAndBoundaries() {
        MobileStatePushProperties properties = new MobileStatePushProperties();
        assertThatCode(properties::validate).doesNotThrowAnyException();
        properties.setTtl(Duration.ofSeconds(1));
        assertThatCode(properties::validate).doesNotThrowAnyException();
        properties.setTtl(Duration.ofSeconds(300));
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    static Stream<Duration> invalidTtls() {
        return Stream.of(null, Duration.ZERO, Duration.ofSeconds(-1), Duration.ofMillis(1500), Duration.ofSeconds(301));
    }
}
