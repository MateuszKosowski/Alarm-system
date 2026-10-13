package pl.schoolalarm.backend.config;

import java.time.ZoneId;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.admin")
public class AdminDisplayProperties {

    private ZoneId displayZone = ZoneId.of("Europe/Warsaw");

    public ZoneId getDisplayZone() {
        return displayZone;
    }

    public void setDisplayZone(ZoneId displayZone) {
        this.displayZone = displayZone;
    }

    @PostConstruct
    void validate() {
        if (displayZone == null) {
            throw new IllegalStateException("ADMIN_DISPLAY_ZONE must be a valid time zone, for example Europe/Warsaw");
        }
    }
}
