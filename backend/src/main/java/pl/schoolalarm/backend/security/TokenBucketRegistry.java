package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Bounded, atomic reservations across all quotas applying to one request. */
final class TokenBucketRegistry<K> {
    private final Duration refillPeriod;
    private final int maxBuckets;
    private final LongSupplier ticker;
    private final Map<K, TokenBucket> buckets = new LinkedHashMap<>();

    TokenBucketRegistry(Duration refillPeriod, int maxBuckets, LongSupplier ticker) {
        if (maxBuckets < 1) {
            throw new IllegalArgumentException("The bucket registry must have a positive capacity.");
        }
        this.refillPeriod = Objects.requireNonNull(refillPeriod);
        this.maxBuckets = maxBuckets;
        this.ticker = Objects.requireNonNull(ticker);
    }

    static LongSupplier clockTicker(Clock clock) {
        Instant origin = clock.instant();
        return () -> Duration.between(origin, clock.instant()).toNanos();
    }

    synchronized RateLimitDecision reserve(Map<K, Integer> limits) {
        long now = ticker.getAsLong();
        // Only fully replenished buckets can be discarded without granting extra quota.
        buckets.values().removeIf(bucket -> bucket.isFull(now));
        long waitNanos = 0;
        int newBuckets = 0;
        for (Map.Entry<K, Integer> limit : limits.entrySet()) {
            TokenBucket existing = buckets.get(limit.getKey());
            if (existing == null) {
                newBuckets++;
            } else {
                waitNanos = Math.max(waitNanos, existing.nanosUntilToken(now));
            }
        }

        int slotsNeeded = buckets.size() + newBuckets - maxBuckets;
        if (slotsNeeded > 0) {
            // A requested key becoming full does not free a slot: it would be recreated.
            long[] releaseTimes = buckets.entrySet().stream()
                    .filter(entry -> !limits.containsKey(entry.getKey()))
                    .mapToLong(entry -> entry.getValue().nanosUntilFull(now))
                    .sorted().toArray();
            waitNanos = Math.max(waitNanos, releaseTimes[slotsNeeded - 1]);
        }
        if (waitNanos > 0) {
            return RateLimitDecision.rejectAfterNanos(waitNanos);
        }

        for (Map.Entry<K, Integer> limit : limits.entrySet()) {
            TokenBucket bucket = buckets.computeIfAbsent(limit.getKey(),
                    key -> new TokenBucket(limit.getValue(), refillPeriod, now));
            if (!bucket.tryConsume(now)) {
                throw new IllegalStateException("Token availability changed during an atomic reservation.");
            }
        }
        return RateLimitDecision.permit();
    }
}
