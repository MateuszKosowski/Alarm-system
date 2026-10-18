package pl.schoolalarm.backend.security;

/** Admission and retry delay calculated together under the limiter's lock. */
public record RateLimitDecision(boolean allowed, long retryAfterSeconds) {
    static RateLimitDecision permit() {
        return new RateLimitDecision(true, 0);
    }

    static RateLimitDecision rejectAfterNanos(long nanos) {
        long seconds = nanos / 1_000_000_000L + (nanos % 1_000_000_000L == 0 ? 0 : 1);
        return new RateLimitDecision(false, Math.max(1, seconds));
    }
}
