package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.push-outbox")
public class PushOutboxProperties {
    private boolean enabled = true;
    private Duration recoveryBackoff = Duration.ofSeconds(5);
    private Duration contentionBackoff = Duration.ofMillis(250);
    private Duration stallTimeout = Duration.ofMinutes(2);
    private Duration queryTimeout = Duration.ofSeconds(5);
    private Duration lease = Duration.ofSeconds(30);
    private int batchSize = 10;
    private int maxAttempts = 5;
    private Duration initialBackoff = Duration.ofSeconds(2);
    private Duration maxBackoff = Duration.ofSeconds(30);

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Duration getRecoveryBackoff() { return recoveryBackoff; }
    public void setRecoveryBackoff(Duration recoveryBackoff) { this.recoveryBackoff = recoveryBackoff; }
    public Duration getContentionBackoff() { return contentionBackoff; }
    public void setContentionBackoff(Duration contentionBackoff) { this.contentionBackoff = contentionBackoff; }
    public Duration getStallTimeout() { return stallTimeout; }
    public void setStallTimeout(Duration stallTimeout) { this.stallTimeout = stallTimeout; }
    public Duration getQueryTimeout() { return queryTimeout; }
    public void setQueryTimeout(Duration queryTimeout) { this.queryTimeout = queryTimeout; }
    public Duration getLease() { return lease; }
    public void setLease(Duration lease) { this.lease = lease; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public Duration getInitialBackoff() { return initialBackoff; }
    public void setInitialBackoff(Duration initialBackoff) { this.initialBackoff = initialBackoff; }
    public Duration getMaxBackoff() { return maxBackoff; }
    public void setMaxBackoff(Duration maxBackoff) { this.maxBackoff = maxBackoff; }

    @PostConstruct
    public void validate() {
        requireDuration(recoveryBackoff, Duration.ofMillis(100), Duration.ofMinutes(5), "PUSH_OUTBOX_RECOVERY_BACKOFF");
        requireDuration(contentionBackoff, Duration.ofMillis(10), Duration.ofSeconds(10), "PUSH_OUTBOX_CONTENTION_BACKOFF");
        requireDuration(stallTimeout, Duration.ofSeconds(5), Duration.ofMinutes(30), "PUSH_OUTBOX_STALL_TIMEOUT");
        requireDuration(queryTimeout, Duration.ofSeconds(1), Duration.ofSeconds(30), "PUSH_OUTBOX_QUERY_TIMEOUT");
        if (queryTimeout.getNano() != 0) {
            throw new IllegalStateException("PUSH_OUTBOX_QUERY_TIMEOUT must be a whole number of seconds");
        }
        requireDuration(lease, Duration.ofSeconds(5), Duration.ofMinutes(5), "PUSH_OUTBOX_LEASE");
        requireDuration(initialBackoff, Duration.ofSeconds(1), Duration.ofMinutes(5), "PUSH_OUTBOX_INITIAL_BACKOFF");
        requireDuration(maxBackoff, initialBackoff, Duration.ofHours(1), "PUSH_OUTBOX_MAX_BACKOFF");
        if (batchSize < 1 || batchSize > 100 || maxAttempts < 1 || maxAttempts > 20) {
            throw new IllegalStateException("PUSH_OUTBOX_BATCH_SIZE must be 1..100 and PUSH_OUTBOX_MAX_ATTEMPTS 1..20");
        }
    }

    public Duration retryDelay(int attemptCount) {
        long multiplier = 1L << (int) Math.min(Math.max(0L, (long) attemptCount - 1), 19);
        Duration delay = initialBackoff.multipliedBy(multiplier);
        return delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
    }

    private static void requireDuration(Duration value, Duration min, Duration max, String name) {
        if (value == null || value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            throw new IllegalStateException(name + " is outside its allowed range");
        }
    }
}
