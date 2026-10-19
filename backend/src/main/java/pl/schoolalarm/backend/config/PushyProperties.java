package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.pushy")
public class PushyProperties {
    private static final String TEST_MESSAGE = "Alarm testowy — to tylko próba.";
    private static final int MIN_MESSAGE_LENGTH = TEST_MESSAGE.codePointCount(0, TEST_MESSAGE.length());
    private String secretApiKey = "";
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration requestTimeout = Duration.ofSeconds(10);
    private Duration testTtl = Duration.ofSeconds(120);
    private int maxMessageLength = 240;
    private int maxTestTtlSeconds = 300;
    private int clockSkewSeconds = 30;

    public String getSecretApiKey() {
        return secretApiKey;
    }

    public void setSecretApiKey(String secretApiKey) {
        this.secretApiKey = secretApiKey == null ? "" : secretApiKey.strip();
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public Duration getTestTtl() {
        return testTtl;
    }

    public void setTestTtl(Duration testTtl) {
        this.testTtl = testTtl;
    }

    public int getMaxMessageLength() {
        return maxMessageLength;
    }

    public void setMaxMessageLength(int maxMessageLength) {
        this.maxMessageLength = maxMessageLength;
    }

    public int getMaxTestTtlSeconds() {
        return maxTestTtlSeconds;
    }

    public void setMaxTestTtlSeconds(int maxTestTtlSeconds) {
        this.maxTestTtlSeconds = maxTestTtlSeconds;
    }

    public int getClockSkewSeconds() {
        return clockSkewSeconds;
    }

    public void setClockSkewSeconds(int clockSkewSeconds) {
        this.clockSkewSeconds = clockSkewSeconds;
    }

    public boolean isConfigured() {
        return !secretApiKey.isBlank();
    }

    @PostConstruct
    public void validate() {
        if (secretApiKey.length() > 4096 || secretApiKey.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalStateException("PUSHY_SECRET_API_KEY has an invalid format");
        }
        validateTimeout(connectTimeout, Duration.ofSeconds(30), "PUSHY_CONNECT_TIMEOUT");
        validateTimeout(requestTimeout, Duration.ofSeconds(60), "PUSHY_REQUEST_TIMEOUT");
        // These are shared with the Android build to keep its receiver and the backend compatible.
        if (maxTestTtlSeconds < 1 || maxTestTtlSeconds > 3600) {
            throw new IllegalStateException("PUSH_TEST_MAX_TTL_SECONDS must be between 1 and 3600");
        }
        if (clockSkewSeconds < 0 || clockSkewSeconds > 300) {
            throw new IllegalStateException("PUSH_TEST_CLOCK_SKEW_SECONDS must be between 0 and 300");
        }
        if (testTtl == null || testTtl.compareTo(Duration.ofSeconds(1)) < 0
                || testTtl.compareTo(Duration.ofSeconds(maxTestTtlSeconds)) > 0 || testTtl.getNano() != 0) {
            throw new IllegalStateException("PUSHY_TEST_TTL must be whole seconds between 1s and PUSH_TEST_MAX_TTL_SECONDS");
        }
        if (maxMessageLength < MIN_MESSAGE_LENGTH || maxMessageLength > 1000) {
            throw new IllegalStateException("PUSH_TEST_MAX_MESSAGE_LENGTH must fit the test message and be at most 1000");
        }
    }

    private void validateTimeout(Duration value, Duration maximum, String name) {
        if (value == null || value.compareTo(Duration.ofMillis(100)) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalStateException(name + " must be between 100ms and " + maximum.toSeconds() + "s");
        }
    }

    @Override
    public String toString() {
        return "PushyProperties[secretApiKey=REDACTED, configured=" + isConfigured()
                + ", connectTimeout=" + connectTimeout + ", requestTimeout=" + requestTimeout
                + ", testTtl=" + testTtl + ", maxMessageLength=" + maxMessageLength
                + ", maxTestTtlSeconds=" + maxTestTtlSeconds + ", clockSkewSeconds=" + clockSkewSeconds + "]";
    }
}
