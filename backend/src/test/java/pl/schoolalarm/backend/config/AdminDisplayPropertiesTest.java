package pl.schoolalarm.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AdminDisplayPropertiesTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
            .withBean(AdminDisplayProperties.class);

    @Test
    void bindsConfiguredDisplayZone() {
        context.withPropertyValues("alarm.admin.display-zone=UTC").run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBean(AdminDisplayProperties.class).getDisplayZone()).isEqualTo(ZoneId.of("UTC"));
        });
    }

    @Test
    void rejectsInvalidDisplayZoneDuringStartup() {
        context.withPropertyValues("alarm.admin.display-zone=Invalid/Zone").run(application ->
                assertThat(application).hasFailed());
    }

    @Test
    void rejectsMissingDisplayZone() {
        AdminDisplayProperties properties = new AdminDisplayProperties();
        properties.setDisplayZone(null);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void bindsRefreshIntervalAndAllowsDisablingIt() {
        for (int value : new int[] {0, 5, 30, 300}) {
            context.withPropertyValues("alarm.admin.refresh-seconds=" + value).run(application -> {
                assertThat(application).hasNotFailed();
                assertThat(application.getBean(AdminDisplayProperties.class).getRefreshSeconds()).isEqualTo(value);
            });
        }
    }

    @Test
    void rejectsUnsafeRefreshIntervals() {
        for (int value : new int[] {-1, 1, 301}) {
            context.withPropertyValues("alarm.admin.refresh-seconds=" + value).run(application ->
                    assertThat(application).hasFailed());
        }
    }
}
