package pl.schoolalarm.backend.config;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PushBindingPropertiesTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
            .withBean(PushBindingProperties.class);

    @Test
    void operationalParametersBindFromConfiguration() {
        context.withPropertyValues("alarm.push-binding.ttl=3m", "alarm.push-binding.retry-delay=10s",
                "alarm.push-binding.max-attempts=4", "alarm.push-binding.token-capacity=5",
                "alarm.push-binding.token-refill=2m", "alarm.push-binding.retention=2d").run(application -> {
            assertThat(application).hasNotFailed();
            var properties = application.getBean(PushBindingProperties.class);
            assertThat(properties.getTtl()).isEqualTo(Duration.ofMinutes(3));
            assertThat(properties.getRetryDelay()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.getMaxAttempts()).isEqualTo(4);
            assertThat(properties.getTokenCapacity()).isEqualTo(5);
            assertThat(properties.getTokenRefill()).isEqualTo(Duration.ofMinutes(2));
            assertThat(properties.getRetention()).isEqualTo(Duration.ofDays(2));
        });
    }

    @Test
    void unsafeOrFractionalDurationsFailAtStartup() {
        for (String invalid : new String[]{"ttl=0s", "ttl=29s", "ttl=601s", "ttl=30.5s",
                "retry-delay=0s", "retry-delay=301s", "token-refill=0s", "token-refill=25h",
                "retention=29m", "retention=31d"}) {
            context.withPropertyValues("alarm.push-binding." + invalid)
                    .run(application -> assertThat(application).hasFailed());
        }
    }

    @Test
    void retryAndCapacityBoundsPreventUnboundedSending() {
        for (String invalid : new String[]{"max-attempts=0", "max-attempts=21", "token-capacity=0", "token-capacity=101"}) {
            context.withPropertyValues("alarm.push-binding." + invalid)
                    .run(application -> assertThat(application).hasFailed());
        }
    }
}
