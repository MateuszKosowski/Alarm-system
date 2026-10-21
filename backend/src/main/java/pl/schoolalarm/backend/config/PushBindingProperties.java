package pl.schoolalarm.backend.config;

import java.time.Duration;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.push-binding")
public class PushBindingProperties {
    private Duration ttl = Duration.ofMinutes(2);
    private Duration retryDelay = Duration.ofSeconds(5);
    private int maxAttempts = 3;
    private int tokenCapacity = 3;
    private Duration tokenRefill = Duration.ofMinutes(1);
    private Duration retention = Duration.ofDays(1);

    public Duration getTtl() { return ttl; }
    public void setTtl(Duration value) { ttl = value; }
    public Duration getRetryDelay() { return retryDelay; }
    public void setRetryDelay(Duration value) { retryDelay = value; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int value) { maxAttempts = value; }
    public int getTokenCapacity() { return tokenCapacity; }
    public void setTokenCapacity(int value) { tokenCapacity = value; }
    public Duration getTokenRefill() { return tokenRefill; }
    public void setTokenRefill(Duration value) { tokenRefill = value; }
    public Duration getRetention() { return retention; }
    public void setRetention(Duration value) { retention = value; }

    @PostConstruct
    public void validate() {
        duration(ttl, 30, 600, "PUSH_BINDING_TTL");
        duration(retryDelay, 1, 300, "PUSH_BINDING_RETRY_DELAY");
        duration(tokenRefill, 1, 86400, "PUSH_BINDING_TOKEN_REFILL");
        duration(retention, 1800, 2592000, "PUSH_BINDING_RETENTION");
        if (maxAttempts < 1 || maxAttempts > 20) throw new IllegalStateException("PUSH_BINDING_MAX_ATTEMPTS must be between 1 and 20");
        if (tokenCapacity < 1 || tokenCapacity > 100) throw new IllegalStateException("PUSH_BINDING_TOKEN_CAPACITY must be between 1 and 100");
    }

    private static void duration(Duration value, long min, long max, String name) {
        if (value == null || value.getNano() != 0 || value.compareTo(Duration.ofSeconds(min)) < 0
                || value.compareTo(Duration.ofSeconds(max)) > 0) {
            throw new IllegalStateException(name + " must contain whole seconds between " + min + "s and " + max + "s");
        }
    }
}
