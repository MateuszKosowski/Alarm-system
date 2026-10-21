package pl.schoolalarm.backend.config;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchoolAlarmPropertiesTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
            .withBean(SchoolAlarmProperties.class);

    @Test
    void cancelledDisplayDefaultsToThirtyMinutes() {
        context.run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBean(SchoolAlarmProperties.class).getCancelledDisplayTtl())
                    .isEqualTo(Duration.ofMinutes(30));
        });
    }

    @Test
    void cancelledDisplayBindsConfiguredDurationIncludingBothBounds() {
        for (Duration value : new Duration[]{Duration.ofSeconds(1), Duration.ofMinutes(7), Duration.ofDays(7)}) {
            context.withPropertyValues("alarm.school-alarms.cancelled-display-ttl=" + value)
                    .run(application -> {
                        assertThat(application).hasNotFailed();
                        assertThat(application.getBean(SchoolAlarmProperties.class).getCancelledDisplayTtl())
                                .isEqualTo(value);
                    });
        }
    }

    @Test
    void cancelledDisplayRejectsNonPositiveFractionalOrExcessiveDurationsAtStartup() {
        for (String invalid : new String[]{"0s", "-1s", "PT0.5S", "PT1.5S", "604801s", "8d"}) {
            context.withPropertyValues("alarm.school-alarms.cancelled-display-ttl=" + invalid)
                    .run(application -> {
                        assertThat(application).hasFailed();
                        assertThat(application.getStartupFailure())
                                .hasRootCauseMessage("SCHOOL_ALARM_CANCELLED_DISPLAY_TTL must be whole seconds within its allowed range");
                    });
        }
    }

    @Test
    void cancelledDisplayRejectsMissingDuration() {
        var properties = new SchoolAlarmProperties();
        properties.setCancelledDisplayTtl(null);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SCHOOL_ALARM_CANCELLED_DISPLAY_TTL");
    }
}
