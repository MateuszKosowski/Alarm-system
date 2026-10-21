package pl.schoolalarm.backend.config;

import java.time.ZoneId;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.admin")
public class AdminDisplayProperties {

    private ZoneId displayZone = ZoneId.of("Europe/Warsaw");
    private int refreshSeconds = 15;

    public ZoneId getDisplayZone() {
        return displayZone;
    }

    public void setDisplayZone(ZoneId displayZone) {
        this.displayZone = displayZone;
    }

    public int getRefreshSeconds() {
        return refreshSeconds;
    }

    public void setRefreshSeconds(int refreshSeconds) {
        this.refreshSeconds = refreshSeconds;
    }

    @PostConstruct
    void validate() {
        if (displayZone == null) {
            throw new IllegalStateException("ADMIN_DISPLAY_ZONE must be a valid time zone, for example Europe/Warsaw");
        }
        if (refreshSeconds != 0 && (refreshSeconds < 5 || refreshSeconds > 300)) {
            throw new IllegalStateException("APP_ADMIN_REFRESH_SECONDS must be 0 (disabled) or between 5 and 300");
        }
    }
}
