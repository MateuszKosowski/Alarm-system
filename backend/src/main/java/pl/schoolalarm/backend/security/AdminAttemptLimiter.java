package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.AdminAttemptProperties;

@Component
public class AdminAttemptLimiter {
    private final Clock clock;
    private final AdminAttemptProperties properties;
    private final Map<String, AttemptBucket> buckets = new LinkedHashMap<>();

    @Autowired
    public AdminAttemptLimiter(AdminAttemptProperties properties) {
        this(Clock.systemUTC(), properties);
    }

    AdminAttemptLimiter(Clock clock) {
        this(clock, new AdminAttemptProperties());
    }

    AdminAttemptLimiter(Clock clock, AdminAttemptProperties properties) {
        this.clock = clock;
        this.properties = properties;
    }

    public synchronized boolean allowPasswordAttempt(String address, String username) {
        String account = bounded(username).toLowerCase(Locale.ROOT);
        String source = bounded(address);
        return reserve(Map.of("password-ip:" + source, properties.getPasswordIpLimit(),
                "password-pair:" + source + ":" + account, properties.getPasswordPairLimit(),
                "password-account:" + account, properties.getPasswordAccountLimit()));
    }

    public synchronized boolean allowMfaAttempt(String username) {
        return reserve(Map.of("mfa-account:" + bounded(username).toLowerCase(Locale.ROOT), properties.getMfaLimit()));
    }

    public long retryAfterSeconds() {
        return properties.getWindow().toSeconds() + (properties.getWindow().getNano() > 0 ? 1 : 0);
    }

    private boolean reserve(Map<String, Integer> limits) {
        Instant now = clock.instant();
        buckets.values().removeIf(bucket -> !bucket.expiresAt().isAfter(now));
        long newKeys = limits.keySet().stream().filter(key -> !buckets.containsKey(key)).count();
        if (buckets.size() + newKeys > properties.getMaxBuckets()) {
            return false;
        }
        for (Map.Entry<String, Integer> entry : limits.entrySet()) {
            AttemptBucket existing = buckets.get(entry.getKey());
            if (existing != null && existing.attempts() >= entry.getValue()) {
                return false;
            }
        }
        for (String key : limits.keySet()) {
            AttemptBucket bucket = buckets.computeIfAbsent(key,
                    ignored -> new AttemptBucket(now.plus(properties.getWindow())));
            bucket.reserve();
        }
        return true;
    }

    private String bounded(String value) {
        if (value == null) {
            return "";
        }
        return value.substring(0, Math.min(value.length(), 255));
    }
}
