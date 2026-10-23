package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.*;

import org.junit.Test;

public final class AlarmPlaybackRequestsTest {
    @Test
    public void duplicateStartsCannotReplayEvenAfterCompletionOrCancellation() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request first = requests.accept("first", 6_000);
        assertSame(first, requests.claim("first", first.token));
        assertNull(requests.claim("first", first.token));
        requests.cancel("first");
        assertNull(requests.accept("first", 7_000));
        assertFalse(requests.isAllowed(first));
    }

    @Test
    public void cancellationBeforeServiceDeliveryLeavesATombstone() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request first = requests.accept("queued", 6_000);
        requests.cancel("queued");
        assertNull(requests.claim("queued", first.token));
        assertFalse(requests.isAllowed(first));
        assertNull(requests.accept("queued", 7_000));
    }

    @Test
    public void oldCancellationCannotCancelNewerRequest() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request old = requests.accept("old", 6_000);
        AlarmPlaybackRequests.Request newest = requests.accept("new", 7_000);
        requests.cancel("old");
        assertFalse(requests.isAllowed(old));
        assertTrue(requests.isAllowed(newest));
        assertFalse(requests.isLatest(old.token));
        assertTrue(requests.isLatest(newest.token));
        assertNull(requests.claim("new", old.token));
    }

    @Test
    public void disablingRemoteReceptionCancelsPlayingAndQueuedRequests() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request playing = requests.accept("playing", 6_000);
        requests.claim(playing.key, playing.token);
        AlarmPlaybackRequests.Request queued = requests.accept("queued", 6_000);
        assertSame(queued, requests.cancelAll());
        assertFalse(requests.isAllowed(playing));
        assertNull(requests.claim(queued.key, queued.token));
        assertNull(requests.accept("queued", 7_000));
    }

    @Test
    public void retainedDeliveredHistoryIsFiniteAndDoesNotEvictTheNewestRequest() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request newest = null;
        for (int index = 0; index < 400; index++) {
            newest = requests.accept("event_" + index, 6_000);
            assertNotNull(newest);
            requests.claim(newest.key, newest.token);
        }
        assertNull(requests.accept(newest.key, 7_000));
        assertTrue(requests.isAllowed(newest));
        assertNotNull(requests.accept("event_0", 7_000));
    }

    @Test
    public void postFailureAndSynchronousRejectionRetainFallbackButActualCancelRemovesIt() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request aborted = requests.accept("aborted", 6_000);
        requests.abort(aborted.key);
        assertTrue(aborted.retryFallback);
        assertEquals("foreground_start_rejected", aborted.fallbackResult);
        assertNull(requests.claim(aborted.key, aborted.token));
        requests.cancel(aborted.key);
        assertFalse(aborted.retryFallback);
        assertNull(aborted.fallbackResult);
        assertNull(requests.accept(aborted.key, 7_000));

        AlarmPlaybackRequests.Request rejected = requests.accept("rejected", 6_000);
        requests.reject(rejected.key, "playback_disabled");
        assertTrue(rejected.retryFallback);
        assertEquals("playback_disabled", requests.find(rejected.key).fallbackResult);
        requests.cancelAll();
        assertFalse(rejected.retryFallback);
        assertNull(rejected.fallbackResult);
    }

    @Test
    public void staleStopTokenCannotCancelAnotherGenerationOfTheSameKey() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request current = requests.accept("same", 6_000);
        assertNull(requests.cancel(current.key, current.token - 1));
        assertTrue(requests.isAllowed(current));
        assertSame(current, requests.cancel(current.key, current.token));
        assertFalse(requests.isAllowed(current));
    }

    @Test
    public void excessivePendingQueueIsRejectedWithoutForgettingCancellationGuards() {
        AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        AlarmPlaybackRequests.Request first = requests.accept("first", 6_000);
        for (int index = 1; index < AlarmPlaybackRequests.HISTORY_LIMIT; index++) {
            assertNotNull(requests.accept("queued_" + index, 6_000));
        }
        assertNull(requests.accept("overflow", 6_000));
        assertSame(first, requests.cancel("first"));
        assertNull(requests.claim(first.key, first.token));
        assertNotNull(requests.accept("after_cancel", 6_000));
    }
}
