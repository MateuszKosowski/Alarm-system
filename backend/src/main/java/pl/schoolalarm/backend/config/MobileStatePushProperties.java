package pl.schoolalarm.backend.config;

import java.time.Duration;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.mobile-state-push")
public class MobileStatePushProperties {
    private Duration ttl = Duration.ofMinutes(5);

    public Duration getTtl() { return ttl; }
    public void setTtl(Duration ttl) { this.ttl = ttl; }

    @PostConstruct
    public void validate() {
        if (ttl == null || ttl.getNano() != 0 || ttl.compareTo(Duration.ofSeconds(1)) < 0
                || ttl.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalStateException("MOBILE_STATE_PUSH_TTL must be whole seconds between 1s and 5m");
        }
    }
}
