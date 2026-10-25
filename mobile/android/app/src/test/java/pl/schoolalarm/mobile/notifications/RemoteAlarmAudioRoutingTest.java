package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public final class RemoteAlarmAudioRoutingTest {
    @Test
    public void acceptedPlayerOwnsSoundAndNotificationDoesNotPlayASecondCue() {
        for (String accepted : List.of("accepted", "duplicate")) {
            FakePlayer player = new FakePlayer(accepted);
            RemoteAlarmAudioRouting.post("school_alarm_a", false, player,
                    silent -> {
                        assertEquals(List.of("start:school_alarm_a"), player.operations);
                        assertTrue(silent);
                    });
            assertEquals(List.of("start:school_alarm_a"), player.operations);
        }
    }

    @Test
    public void rejectedOrDisabledPlayerRetainsLegacyChannelAlert() {
        for (String rejected : List.of("foreground_start_rejected", "playback_disabled",
                "status_unavailable", "unexpected")) {
            FakePlayer player = new FakePlayer(rejected);
            RemoteAlarmAudioRouting.post("remote_test_a", false, player,
                    silent -> assertFalse(silent));
            assertEquals(List.of("start:remote_test_a"), player.operations);
        }
    }

    @Test
    public void userSelectedVisualSoundUsesItsChannelWithoutRollingBackANonexistentPlayer() {
        FakePlayer player = new FakePlayer("channel_owned");
        try {
            RemoteAlarmAudioRouting.post("remote_test_a", false, player, visual -> {
                assertTrue(visual);
                throw new IllegalStateException("notification rejected");
            });
            fail("Expected notification failure");
        } catch (IllegalStateException expected) {
            assertEquals(List.of("start:remote_test_a"), player.operations);
        }
    }

    @Test
    public void unexpectedStartFailureStillPostsTheLegacyNotification() {
        FakePlayer player = new FakePlayer("accepted");
        player.failStart = true;
        RemoteAlarmAudioRouting.post("remote_test_a", false, player,
                silent -> assertFalse(silent));
        assertEquals(List.of("start:remote_test_a", "abort:remote_test_a"), player.operations);
    }

    @Test
    public void failedNotificationAbortsOnlyThePlayerForThatEventAndPreservesFailure() {
        FakePlayer player = new FakePlayer("accepted");
        RuntimeException failure = new IllegalStateException("notification rejected");
        try {
            RemoteAlarmAudioRouting.post("school_alarm_a", false, player,
                    silent -> { throw failure; });
            fail("Expected notification failure");
        } catch (RuntimeException actual) {
            assertSame(failure, actual);
        }
        assertEquals(List.of("start:school_alarm_a", "abort:school_alarm_a"), player.operations);
    }

    @Test
    public void failedFallbackNotificationDoesNotStopAnUnrelatedPlayer() {
        FakePlayer player = new FakePlayer("foreground_start_rejected");
        try {
            RemoteAlarmAudioRouting.post("school_alarm_a", false, player,
                    silent -> { throw new IllegalStateException("notification rejected"); });
            fail("Expected notification failure");
        } catch (IllegalStateException expected) {
            assertEquals(List.of("start:school_alarm_a"), player.operations);
        }
    }

    @Test
    public void cancellationStopsOriginalThenPlaysADistinctCueWithoutChannelDoubling() {
        FakePlayer player = new FakePlayer("accepted");
        RemoteAlarmAudioRouting.post("school_alarm_a", true, player, silent -> {
            assertTrue(silent);
            assertEquals(List.of("stop:school_alarm_a", "start:school_alarm_cancel_a"), player.operations);
        });
    }

    @Test
    public void cancellationRemainsVisibleWhenPlayerCleanupFails() {
        FakePlayer player = new FakePlayer("accepted");
        player.failStop = true;
        RemoteAlarmAudioRouting.post("school_alarm_a", true, player,
                silent -> assertTrue(silent));
        assertEquals(List.of("stop:school_alarm_a", "start:school_alarm_cancel_a"), player.operations);
    }

    @Test
    public void cancellationNotificationFailureAbortsItsCueWithoutStoppingANewerAlarm() {
        FakePlayer player = new FakePlayer("accepted");
        try {
            RemoteAlarmAudioRouting.post("school_alarm_a", true, player,
                    silent -> { throw new IllegalStateException("notification rejected"); });
            fail("Expected notification failure");
        } catch (IllegalStateException expected) {
            assertEquals(List.of("stop:school_alarm_a", "start:school_alarm_cancel_a",
                    "abort:school_alarm_cancel_a"), player.operations);
        }
    }

    @Test
    public void cancellationBlockedByAnotherAlarmCannotFallBackToChannelAudio() {
        FakePlayer player = new FakePlayer("another_alarm_active");
        RemoteAlarmAudioRouting.post("school_alarm_a", true, player,
                silent -> assertTrue(silent));
        assertEquals(List.of("stop:school_alarm_a", "start:school_alarm_cancel_a"), player.operations);
    }

    @Test
    public void failedRollbackRetainsTheOriginalNotificationFailure() {
        FakePlayer player = new FakePlayer("accepted");
        player.failAbort = true;
        RuntimeException failure = new IllegalStateException("notification rejected");
        try {
            RemoteAlarmAudioRouting.post("school_alarm_a", false, player,
                    silent -> { throw failure; });
            fail("Expected notification failure");
        } catch (RuntimeException actual) {
            assertSame(failure, actual);
        }
    }

    @Test
    public void expiredPlayerResultNeverFallsBackToAnAudibleChannelNotification() {
        FakePlayer player = new FakePlayer("expired");
        RemoteAlarmAudioRouting.post("remote_test_a", false, player,
                silent -> assertTrue(silent));
        assertEquals(List.of("start:remote_test_a"), player.operations);
    }

    @Test
    public void preparationTimeConsumesTheIncomingEventLifetime() {
        assertEquals(5_000, RemoteAlarmAudioRouting.remainingMillis(6_000, 1_000));
        assertEquals(0, RemoteAlarmAudioRouting.remainingMillis(1_000, 1_000));
        assertEquals(0, RemoteAlarmAudioRouting.remainingMillis(1_000, 6_000));
        assertEquals(0, RemoteAlarmAudioRouting.remainingMillis(0, 0));
        assertEquals(0, RemoteAlarmAudioRouting.remainingMillis(-1, 0));
        assertEquals(6_000, RemoteAlarmAudioRouting.remainingMillis(6_000, -1));
        assertEquals(Long.MAX_VALUE - 1, RemoteAlarmAudioRouting.remainingMillis(Long.MAX_VALUE, 1));
    }

    private static final class FakePlayer implements RemoteAlarmAudioRouting.Player {
        final String result;
        final List<String> operations = new ArrayList<>();
        boolean failStart;
        boolean failStop;
        boolean failAbort;

        FakePlayer(String result) {
            this.result = result;
        }

        @Override
        public String start(String key) {
            operations.add("start:" + key);
            if (failStart) throw new IllegalStateException("start rejected");
            return result;
        }

        @Override
        public void stop(String key) {
            operations.add("stop:" + key);
            if (failStop) throw new IllegalStateException("stop rejected");
        }

        @Override
        public void abort(String key) {
            operations.add("abort:" + key);
            if (failAbort) throw new IllegalStateException("abort rejected");
        }
    }
}
