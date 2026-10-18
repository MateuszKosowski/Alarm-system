package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.AdminAttemptProperties;

@Component
public class AdminAttemptLimiter {
    private final AdminAttemptProperties properties;
    private final TokenBucketRegistry<AttemptKey> buckets;

    @Autowired
    public AdminAttemptLimiter(AdminAttemptProperties properties) {
        this(System::nanoTime, properties);
    }

    AdminAttemptLimiter(Clock clock) {
        this(clock, new AdminAttemptProperties());
    }

    AdminAttemptLimiter(Clock clock, AdminAttemptProperties properties) {
        this(TokenBucketRegistry.clockTicker(clock), properties);
    }

    private AdminAttemptLimiter(LongSupplier ticker, AdminAttemptProperties properties) {
        this.properties = properties;
        buckets = new TokenBucketRegistry<>(properties.getWindow(), properties.getMaxBuckets(), ticker);
    }

    public RateLimitDecision reservePasswordAttempt(String address, String username) {
        String account = bounded(username).toLowerCase(Locale.ROOT);
        String source = bounded(address);
        return buckets.reserve(Map.of(
                new AttemptKey("password-ip", source, ""), properties.getPasswordIpLimit(),
                new AttemptKey("password-pair", source, account), properties.getPasswordPairLimit(),
                new AttemptKey("password-account", "", account), properties.getPasswordAccountLimit()));
    }

    public RateLimitDecision reserveMfaAttempt(String username) {
        String account = bounded(username).toLowerCase(Locale.ROOT);
        return buckets.reserve(Map.of(new AttemptKey("mfa-account", "", account), properties.getMfaLimit()));
    }

    public boolean allowPasswordAttempt(String address, String username) {
        return reservePasswordAttempt(address, username).allowed();
    }

    public boolean allowMfaAttempt(String username) {
        return reserveMfaAttempt(username).allowed();
    }

    private String bounded(String value) {
        if (value == null) {
            return "";
        }
        return value.substring(0, Math.min(value.length(), 255));
    }

    private record AttemptKey(String category, String source, String account) {
    }
}
