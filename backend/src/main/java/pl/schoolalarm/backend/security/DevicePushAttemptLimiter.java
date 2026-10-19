package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.PushApiProperties;

@Component
public class DevicePushAttemptLimiter {
    public enum Operation { ENDPOINT, TEST, STATUS }

    private final PushApiProperties properties;
    private final TokenBucketRegistry<String> buckets;

    @Autowired
    public DevicePushAttemptLimiter(PushApiProperties properties) {
        this(System::nanoTime, properties);
    }

    DevicePushAttemptLimiter(Clock clock, PushApiProperties properties) {
        this(TokenBucketRegistry.clockTicker(clock), properties);
    }

    private DevicePushAttemptLimiter(LongSupplier ticker, PushApiProperties properties) {
        this.properties = properties;
        buckets = new TokenBucketRegistry<>(properties.getWindow(), properties.getMaxBuckets(), ticker);
    }

    public RateLimitDecision reserve(Operation operation, UUID deviceId, String remoteAddress) {
        int deviceLimit = switch (operation) {
            case ENDPOINT -> properties.getEndpointDeviceLimit();
            case TEST -> properties.getTestDeviceLimit();
            case STATUS -> properties.getStatusDeviceLimit();
        };
        int ipLimit = switch (operation) {
            case ENDPOINT -> properties.getEndpointIpLimit();
            case TEST -> properties.getTestIpLimit();
            case STATUS -> properties.getStatusIpLimit();
        };
        String address = remoteAddress == null ? "" : remoteAddress;
        return buckets.reserve(Map.of(operation + ":device:" + deviceId, deviceLimit,
                operation + ":ip:" + address, ipLimit));
    }
}
