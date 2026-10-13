package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.DeviceJoinAttemptProperties;

@Component
public class DeviceJoinAttemptLimiter {
    private final Clock clock;
    private final DeviceJoinAttemptProperties properties;
    private final Map<String, AttemptBucket> buckets = new HashMap<>();

    @Autowired
    public DeviceJoinAttemptLimiter(DeviceJoinAttemptProperties properties) {
        this(Clock.systemUTC(), properties);
    }

    DeviceJoinAttemptLimiter(Clock clock) {
        this(clock, new DeviceJoinAttemptProperties());
    }

    DeviceJoinAttemptLimiter(Clock clock, DeviceJoinAttemptProperties properties) {
        this.clock = clock;
        this.properties = properties;
    }

    public synchronized boolean allow(String remoteAddress) {
        Instant now = clock.instant();
        buckets.values().removeIf(bucket -> !bucket.expiresAt().isAfter(now));
        String address = remoteAddress == null ? "" : remoteAddress;
        AttemptBucket bucket = buckets.get(address);
        if (bucket == null) {
            if (buckets.size() >= properties.getMaxBuckets()) {
                return false;
            }
            bucket = new AttemptBucket(now.plus(properties.getWindow()));
            buckets.put(address, bucket);
        }
        if (bucket.attempts() >= properties.getMaxAttempts()) {
            return false;
        }
        bucket.reserve();
        return true;
    }

    public long retryAfterSeconds() {
        return properties.getWindow().toSeconds() + (properties.getWindow().getNano() > 0 ? 1 : 0);
    }
}
