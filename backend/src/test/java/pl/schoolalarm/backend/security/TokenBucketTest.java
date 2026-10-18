package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

class TokenBucketTest {
    @Test
    void permitsInitialBurstThenRefillsOneTokenPerSecond() {
        TokenBucket bucket = new TokenBucket(60, Duration.ofMinutes(1), 0);

        consume(bucket, 60, 0);
        assertThat(bucket.tryConsume(0)).isFalse();
        assertThat(bucket.nanosUntilToken(0)).isEqualTo(nanos(1));
        assertThat(bucket.tryConsume(nanos(1) - 1)).isFalse();
        assertThat(bucket.nanosUntilToken(nanos(1) - 1)).isEqualTo(1);
        assertThat(bucket.tryConsume(nanos(1))).isTrue();
        assertThat(bucket.tryConsume(nanos(1))).isFalse();
        assertThat(bucket.nanosUntilFull(nanos(1))).isEqualTo(nanos(60));
    }

    @Test
    void retainsFractionalTimeAcrossRefillsAndSuccessfulRequests() {
        TokenBucket bucket = new TokenBucket(4, Duration.ofSeconds(4), 0);
        consume(bucket, 4, 0);

        long firstRequest = Duration.ofMillis(1500).toNanos();
        assertThat(bucket.tryConsume(firstRequest)).isTrue();
        assertThat(bucket.nanosUntilToken(firstRequest)).isEqualTo(Duration.ofMillis(500).toNanos());
        assertThat(bucket.nanosUntilFull(firstRequest)).isEqualTo(Duration.ofMillis(3500).toNanos());
        assertThat(bucket.tryConsume(nanos(2) - 1)).isFalse();
        assertThat(bucket.tryConsume(nanos(2))).isTrue();
    }

    @Test
    void deniedRequestsDoNotPostponeTheNextToken() {
        TokenBucket bucket = new TokenBucket(1, Duration.ofSeconds(1), 0);
        consume(bucket, 1, 0);

        for (int milliseconds = 100; milliseconds < 1000; milliseconds += 100) {
            long now = Duration.ofMillis(milliseconds).toNanos();
            assertThat(bucket.tryConsume(now)).isFalse();
            assertThat(bucket.nanosUntilToken(now)).isEqualTo(nanos(1) - now);
        }
        assertThat(bucket.tryConsume(nanos(1))).isTrue();
    }

    @Test
    void longIdleTimeRestoresAtMostCapacityWithoutRetainingSurplusCredit() {
        TokenBucket bucket = new TokenBucket(3, Duration.ofSeconds(3), 0);
        consume(bucket, 3, 0);

        long idleUntil = Duration.ofHours(24).plusMillis(500).toNanos();
        consume(bucket, 3, idleUntil);
        assertThat(bucket.tryConsume(idleUntil)).isFalse();
        assertThat(bucket.nanosUntilToken(idleUntil)).isEqualTo(nanos(1));
        assertThat(bucket.tryConsume(idleUntil + nanos(1) - 1)).isFalse();
        assertThat(bucket.tryConsume(idleUntil + nanos(1))).isTrue();
    }

    @Test
    void initiallyFullBucketDoesNotBankIdleTimeBeforeItsFirstRequest() {
        TokenBucket bucket = new TokenBucket(1, Duration.ofSeconds(1), 0);
        long firstRequest = Duration.ofSeconds(10).plusMillis(500).toNanos();

        assertThat(bucket.tryConsume(firstRequest)).isTrue();
        assertThat(bucket.tryConsume(firstRequest)).isFalse();
        assertThat(bucket.nanosUntilToken(firstRequest)).isEqualTo(nanos(1));
        assertThat(bucket.tryConsume(firstRequest + nanos(1) - 1)).isFalse();
        assertThat(bucket.tryConsume(firstRequest + nanos(1))).isTrue();
    }

    @Test
    void statusQueriesRefillWithoutConsumingTokens() {
        TokenBucket bucket = new TokenBucket(3, Duration.ofSeconds(3), 0);
        assertThat(bucket.isFull(0)).isTrue();
        assertThat(bucket.nanosUntilToken(0)).isZero();
        assertThat(bucket.nanosUntilFull(0)).isZero();
        consume(bucket, 3, 0);

        assertThat(bucket.isFull(nanos(1))).isFalse();
        assertThat(bucket.nanosUntilToken(nanos(1))).isZero();
        assertThat(bucket.nanosUntilFull(nanos(1))).isEqualTo(nanos(2));
        assertThat(bucket.isFull(nanos(3))).isTrue();
        assertThat(bucket.nanosUntilFull(nanos(3))).isZero();
        consume(bucket, 3, nanos(3));
        assertThat(bucket.tryConsume(nanos(3))).isFalse();
    }

    @Test
    void roundsIndividualRefillIntervalsUpToNanosecondPrecision() {
        TokenBucket bucket = new TokenBucket(3, Duration.ofNanos(10), 0);
        consume(bucket, 3, 0);

        assertThat(bucket.nanosUntilFull(0)).isEqualTo(12);
        assertThat(bucket.tryConsume(3)).isFalse();
        assertThat(bucket.nanosUntilToken(3)).isEqualTo(1);
        assertThat(bucket.tryConsume(4)).isTrue();
        assertThat(bucket.tryConsume(7)).isFalse();
        assertThat(bucket.tryConsume(8)).isTrue();
    }

    @Test
    void usesAtLeastOneNanosecondPerToken() {
        TokenBucket bucket = new TokenBucket(3, Duration.ofNanos(1), 0);
        consume(bucket, 3, 0);

        assertThat(bucket.nanosUntilToken(0)).isEqualTo(1);
        assertThat(bucket.nanosUntilFull(0)).isEqualTo(3);
        assertThat(bucket.tryConsume(1)).isTrue();
        assertThat(bucket.tryConsume(1)).isFalse();
    }

    @Test
    void ignoresBackwardTicksWithoutIssuingTokensOrNegativeWaits() {
        TokenBucket bucket = new TokenBucket(1, Duration.ofNanos(10), 100);
        consume(bucket, 1, 100);

        assertThat(bucket.tryConsume(99)).isFalse();
        assertThat(bucket.nanosUntilToken(99)).isEqualTo(10);
        assertThat(bucket.nanosUntilFull(99)).isEqualTo(10);
        assertThat(bucket.isFull(99)).isFalse();
        assertThat(bucket.tryConsume(109)).isFalse();
        assertThat(bucket.tryConsume(110)).isTrue();
    }

    @Test
    void refillsAcrossSignedNanotimeOverflow() {
        long start = Long.MAX_VALUE - 4;
        TokenBucket bucket = new TokenBucket(1, Duration.ofNanos(10), start);
        consume(bucket, 1, start);

        assertThat(bucket.tryConsume(start + 9)).isFalse();
        assertThat(bucket.nanosUntilToken(start + 9)).isEqualTo(1);
        assertThat(bucket.tryConsume(start + 10)).isTrue();
        assertThat(bucket.tryConsume(start + 10)).isFalse();
        assertThat(bucket.nanosUntilToken(start + 10)).isEqualTo(10);
    }

    @Test
    void handlesVeryLargeElapsedTimeWithoutOverflowingRefillMultiplication() {
        TokenBucket bucket = new TokenBucket(3, Duration.ofNanos(3), 0);
        consume(bucket, 3, 0);
        long now = Long.MAX_VALUE - 1;

        assertThat(bucket.isFull(now)).isTrue();
        consume(bucket, 3, now);
        assertThat(bucket.tryConsume(now)).isFalse();
        assertThat(bucket.nanosUntilFull(now)).isEqualTo(3);
        assertThat(bucket.tryConsume(now + 1)).isTrue();
    }

    @Test
    void supportsLargestRepresentableFullRefillSpan() {
        TokenBucket bucket = new TokenBucket(1, Duration.ofNanos(Long.MAX_VALUE), 0);
        consume(bucket, 1, 0);

        assertThat(bucket.nanosUntilFull(0)).isEqualTo(Long.MAX_VALUE);
        assertThat(bucket.nanosUntilToken(Long.MAX_VALUE - 1)).isEqualTo(1);
        assertThat(bucket.tryConsume(Long.MAX_VALUE)).isTrue();
    }

    @Test
    void rejectsInvalidCapacityAndUnrepresentableRefillSpans() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TokenBucket(0, Duration.ofSeconds(1), 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokenBucket(-1, Duration.ofSeconds(1), 0));
        assertThatNullPointerException().isThrownBy(() -> new TokenBucket(1, null, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokenBucket(1, Duration.ZERO, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokenBucket(1, Duration.ofNanos(-1), 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TokenBucket(1, Duration.ofSeconds(Long.MAX_VALUE), 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TokenBucket(2, Duration.ofNanos(Long.MAX_VALUE), 0));
    }

    @Test
    void concurrentRequestsCannotSpendTheSameTokenTwice() throws Exception {
        TokenBucket bucket = new TokenBucket(20, Duration.ofMinutes(1), 0);
        List<Callable<Boolean>> requests = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            requests.add(() -> bucket.tryConsume(0));
        }

        try (var executor = Executors.newFixedThreadPool(8)) {
            int accepted = 0;
            for (var result : executor.invokeAll(requests)) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertThat(accepted).isEqualTo(20);
        }
        assertThat(bucket.tryConsume(0)).isFalse();
    }

    private static long nanos(long seconds) {
        return Duration.ofSeconds(seconds).toNanos();
    }

    private static void consume(TokenBucket bucket, int tokens, long nowNanos) {
        for (int index = 0; index < tokens; index++) {
            assertThat(bucket.tryConsume(nowNanos)).isTrue();
        }
    }
}
