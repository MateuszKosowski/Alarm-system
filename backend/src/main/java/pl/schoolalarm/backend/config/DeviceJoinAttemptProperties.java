package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.device.join-attempts")
public class DeviceJoinAttemptProperties {
    // Full refill period; one token returns every window / maxAttempts.
    private Duration window = Duration.ofMinutes(1);
    private int maxAttempts = 60;
    private int maxBuckets = 4096;

    public Duration getWindow() {
        return window;
    }

    public void setWindow(Duration window) {
        this.window = window;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public int getMaxBuckets() {
        return maxBuckets;
    }

    public void setMaxBuckets(int maxBuckets) {
        this.maxBuckets = maxBuckets;
    }

    @PostConstruct
    void validate() {
        if (window == null || window.compareTo(Duration.ofSeconds(1)) < 0
                || window.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalStateException("DEVICE_JOIN_ATTEMPT_WINDOW must be between 1s and 24h");
        }
        if (maxAttempts < 1 || maxAttempts > 1_000_000) {
            throw new IllegalStateException("DEVICE_JOIN_MAX_ATTEMPTS must be between 1 and 1000000");
        }
        if (maxBuckets < 1 || maxBuckets > 1_000_000) {
            throw new IllegalStateException("DEVICE_JOIN_ATTEMPT_MAX_BUCKETS must be between 1 and 1000000");
        }
    }
}
