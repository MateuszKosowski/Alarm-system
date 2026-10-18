package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.util.Map;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.DeviceJoinAttemptProperties;

@Component
public class DeviceJoinAttemptLimiter {
    private final DeviceJoinAttemptProperties properties;
    private final TokenBucketRegistry<String> buckets;

    @Autowired
    public DeviceJoinAttemptLimiter(DeviceJoinAttemptProperties properties) {
        this(System::nanoTime, properties);
    }

    DeviceJoinAttemptLimiter(Clock clock) {
        this(clock, new DeviceJoinAttemptProperties());
    }

    DeviceJoinAttemptLimiter(Clock clock, DeviceJoinAttemptProperties properties) {
        this(TokenBucketRegistry.clockTicker(clock), properties);
    }

    private DeviceJoinAttemptLimiter(LongSupplier ticker, DeviceJoinAttemptProperties properties) {
        this.properties = properties;
        buckets = new TokenBucketRegistry<>(properties.getWindow(), properties.getMaxBuckets(), ticker);
    }

    public RateLimitDecision reserve(String remoteAddress) {
        String address = remoteAddress == null ? "" : remoteAddress;
        return buckets.reserve(Map.of(address, properties.getMaxAttempts()));
    }

    public boolean allow(String remoteAddress) {
        return reserve(remoteAddress).allowed();
    }
}
