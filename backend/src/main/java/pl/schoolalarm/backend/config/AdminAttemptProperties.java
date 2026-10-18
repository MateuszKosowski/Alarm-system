package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.admin.attempts")
public class AdminAttemptProperties {
    // Full refill period; each quota returns one token per window / limit.
    private Duration window = Duration.ofMinutes(5);
    private int maxBuckets = 4096;
    private int passwordIpLimit = 20;
    private int passwordPairLimit = 10;
    private int passwordAccountLimit = 30;
    private int mfaLimit = 5;

    public Duration getWindow() {
        return window;
    }

    public void setWindow(Duration window) {
        this.window = window;
    }

    public int getMaxBuckets() {
        return maxBuckets;
    }

    public void setMaxBuckets(int maxBuckets) {
        this.maxBuckets = maxBuckets;
    }

    public int getPasswordIpLimit() {
        return passwordIpLimit;
    }

    public void setPasswordIpLimit(int passwordIpLimit) {
        this.passwordIpLimit = passwordIpLimit;
    }

    public int getPasswordPairLimit() {
        return passwordPairLimit;
    }

    public void setPasswordPairLimit(int passwordPairLimit) {
        this.passwordPairLimit = passwordPairLimit;
    }

    public int getPasswordAccountLimit() {
        return passwordAccountLimit;
    }

    public void setPasswordAccountLimit(int passwordAccountLimit) {
        this.passwordAccountLimit = passwordAccountLimit;
    }

    public int getMfaLimit() {
        return mfaLimit;
    }

    public void setMfaLimit(int mfaLimit) {
        this.mfaLimit = mfaLimit;
    }

    @PostConstruct
    void validate() {
        if (window == null || window.compareTo(Duration.ofSeconds(1)) < 0
                || window.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalStateException("ADMIN_ATTEMPT_WINDOW must be between 1s and 24h");
        }
        if (maxBuckets < 3 || maxBuckets > 1_000_000) {
            throw new IllegalStateException("ADMIN_ATTEMPT_MAX_BUCKETS must be between 3 and 1000000");
        }
        validateLimit(passwordIpLimit, "ADMIN_PASSWORD_IP_LIMIT");
        validateLimit(passwordPairLimit, "ADMIN_PASSWORD_PAIR_LIMIT");
        validateLimit(passwordAccountLimit, "ADMIN_PASSWORD_ACCOUNT_LIMIT");
        validateLimit(mfaLimit, "ADMIN_MFA_ATTEMPT_LIMIT");
    }

    private void validateLimit(int limit, String name) {
        if (limit < 1 || limit > 1_000_000) {
            throw new IllegalStateException(name + " must be between 1 and 1000000");
        }
    }
}
