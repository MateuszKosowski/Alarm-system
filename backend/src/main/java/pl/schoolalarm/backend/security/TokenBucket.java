package pl.schoolalarm.backend.security;

import java.time.Duration;
import java.util.Objects;

/**
 * A bounded bucket refilled one token at a time using a monotonic nanosecond ticker.
 * Unused time is retained only while the bucket is below capacity.
 */
final class TokenBucket {
    private final int capacity;
    private final long refillIntervalNanos;
    private int tokens;
    private long lastRefillNanos;

    TokenBucket(int capacity, Duration refillPeriod, long nowNanos) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Token bucket capacity must be positive");
        }
        Objects.requireNonNull(refillPeriod, "refillPeriod");
        if (refillPeriod.isZero() || refillPeriod.isNegative()) {
            throw new IllegalArgumentException("Token bucket refill period must be positive");
        }
        long periodNanos;
        try {
            periodNanos = refillPeriod.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Token bucket refill period is too large", exception);
        }
        long intervalNanos = Math.ceilDiv(periodNanos, capacity);
        if (intervalNanos > Long.MAX_VALUE / capacity) {
            throw new IllegalArgumentException("Token bucket refill span is too large");
        }
        this.capacity = capacity;
        this.refillIntervalNanos = intervalNanos;
        this.tokens = capacity;
        this.lastRefillNanos = nowNanos;
    }

    synchronized boolean tryConsume(long nowNanos) {
        refill(nowNanos);
        if (tokens == 0) {
            return false;
        }
        tokens--;
        return true;
    }

    synchronized long nanosUntilToken(long nowNanos) {
        refill(nowNanos);
        return tokens > 0 ? 0 : refillIntervalNanos - elapsedSinceRefill(nowNanos);
    }

    synchronized long nanosUntilFull(long nowNanos) {
        refill(nowNanos);
        return tokens == capacity ? 0
                : (capacity - (long) tokens) * refillIntervalNanos - elapsedSinceRefill(nowNanos);
    }

    synchronized boolean isFull(long nowNanos) {
        refill(nowNanos);
        return tokens == capacity;
    }

    private void refill(long nowNanos) {
        // Subtraction also handles System.nanoTime() wrapping from MAX_VALUE to MIN_VALUE.
        long elapsed = nowNanos - lastRefillNanos;
        if (elapsed < 0) {
            return;
        }
        if (tokens == capacity) {
            lastRefillNanos = nowNanos;
            return;
        }
        long restored = elapsed / refillIntervalNanos;
        if (restored >= capacity - tokens) {
            tokens = capacity;
            // Discard surplus idle time, including the fractional interval at capacity.
            lastRefillNanos = nowNanos;
        } else if (restored > 0) {
            tokens += (int) restored;
            lastRefillNanos += restored * refillIntervalNanos;
        }
    }

    private long elapsedSinceRefill(long nowNanos) {
        return Math.max(0, nowNanos - lastRefillNanos);
    }
}
