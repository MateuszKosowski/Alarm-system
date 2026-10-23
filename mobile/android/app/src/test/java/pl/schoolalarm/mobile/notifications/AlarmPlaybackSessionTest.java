package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public final class AlarmPlaybackSessionTest {
    @Test
    public void directAlarmPlaybackCompletesAndReleasesResourcesWithoutClaimingAudibility() {
        Fixture fixture = new Fixture();
        fixture.platform.settings.put("ringerMode", 1);
        fixture.platform.settings.put("channelBypassesDnd", false);
        fixture.platform.settings.put("soundUsage", 5);
        fixture.start("remote-secret-key");
        FakePlayback playback = fixture.platform.latest();
        assertEquals("preparing", fixture.platform.snapshot.get("status"));
        playback.callbacks.prepared();
        assertEquals("playing", fixture.platform.snapshot.get("status"));
        assertEquals("granted", fixture.platform.snapshot.get("focusResult"));
        assertEquals(1, playback.starts);
        playback.callbacks.completed();
        assertEquals("completed", fixture.platform.snapshot.get("status"));
        assertEquals(1, playback.releases);
        assertEquals(1, fixture.platform.idleCount);
        assertEquals(1, fixture.platform.cancelledTimeouts);
        assertFalse(fixture.platform.snapshot.toString().contains("remote-secret-key"));
        assertFalse(fixture.platform.snapshot.containsKey("heard"));
        assertEquals(true, fixture.platform.snapshot.get("foregroundServiceStarted"));
    }

    @Test
    public void cancellingPreparingAlarmMakesAllLateCallbacksAndTimeoutHarmless() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback first = fixture.platform.latest();
        fixture.requests.cancel("first");
        fixture.session.stop("first", "cancelled");
        Map<String, Object> stopped = new LinkedHashMap<>(fixture.platform.snapshot);
        first.callbacks.prepared();
        first.callbacks.completed();
        first.callbacks.failed();
        first.callbacks.focusLost("audio_focus_lost");
        fixture.platform.timeouts.get(0).run();
        assertEquals(stopped, fixture.platform.snapshot);
        assertEquals(0, first.starts);
        assertEquals(0, first.focusRequests);
        assertEquals(1, first.releases);
    }

    @Test
    public void oldStopCompletionAndTimeoutCannotAffectNewAlarm() {
        Fixture fixture = new Fixture();
        fixture.start("old");
        FakePlayback old = fixture.platform.latest();
        fixture.start("new");
        FakePlayback newest = fixture.platform.latest();
        fixture.session.stop("old", "cancelled");
        old.callbacks.prepared();
        old.callbacks.failed();
        old.callbacks.completed();
        fixture.platform.timeouts.get(0).run();
        assertEquals("preparing", fixture.platform.snapshot.get("status"));
        assertEquals(1, old.releases);
        assertEquals(0, newest.releases);
        newest.callbacks.prepared();
        assertEquals(1, newest.starts);
        assertEquals("playing", fixture.platform.snapshot.get("status"));
    }

    @Test
    public void expiredQueuedRequestCannotInterruptAnotherPlayingAlarm() {
        Fixture fixture = new Fixture();
        AlarmPlaybackRequests.Request expired = fixture.requests.accept("expired", 1_000);
        fixture.start("current");
        FakePlayback current = fixture.platform.latest();
        current.callbacks.prepared();
        fixture.platform.now = 1_001;
        fixture.session.start(expired, "2026-10-23T12:00:00.000Z");
        assertTrue(fixture.session.isActive());
        assertEquals(0, current.releases);
        assertEquals(1, fixture.platform.playbacks.size());
        assertEquals("timeout", fixture.platform.snapshot.get("stopReason"));
    }

    @Test
    public void delayedStopAllCannotStopRequestAcceptedAfterDisablingTheOldReceiver() {
        Fixture fixture = new Fixture();
        fixture.start("old");
        AlarmPlaybackRequests.Request lastCancelled = fixture.requests.cancelAll();
        fixture.start("new");
        FakePlayback newest = fixture.platform.latest();
        fixture.session.stopThrough(lastCancelled.token, "remote_disabled");
        newest.callbacks.prepared();
        assertEquals("playing", fixture.platform.snapshot.get("status"));
        assertEquals(0, newest.releases);
    }

    @Test
    public void remoteDisableNeverStopsAnActiveLocalTest() {
        Fixture fixture = new Fixture();
        AlarmPlaybackRequests.Request local = fixture.requests.accept("local_test", 6_000,
                AlarmPlaybackRequests.Source.LOCAL_TEST);
        fixture.session.start(local, "2026-10-23T12:00:00.000Z");
        fixture.platform.latest().callbacks.prepared();
        fixture.session.stopRemoteThrough(local.token, "remote_disabled");
        assertEquals("playing", fixture.platform.snapshot.get("status"));
        assertEquals("local_test", fixture.platform.snapshot.get("source"));
        assertEquals(0, fixture.platform.latest().releases);
    }

    @Test
    public void blockedCancellationDoesNotReleaseAnUnrelatedPlayingAlarm() {
        Fixture fixture = new Fixture();
        fixture.start("school_alarm_b");
        FakePlayback alarm = fixture.platform.latest();
        alarm.callbacks.prepared();
        AlarmPlaybackRequests.Request cancellation = fixture.requests.accept("school_alarm_cancel_a", 6_000,
                AlarmPlaybackRequests.Source.SCHOOL_ALARM_CANCEL);
        fixture.session.start(cancellation, "2026-10-23T12:00:00.000Z");
        assertEquals(0, alarm.releases);
        assertTrue(fixture.session.isActive());
        assertEquals(1, fixture.platform.playbacks.size());
    }

    @Test
    public void staleExplicitStopTokenCannotStopNewAttemptWithMatchingKey() {
        Fixture fixture = new Fixture();
        fixture.start("current");
        int token = ((Number) fixture.platform.snapshot.get("attemptId")).intValue();
        fixture.session.stop("current", token - 1, "user_stopped");
        fixture.platform.latest().callbacks.prepared();
        assertEquals("playing", fixture.platform.snapshot.get("status"));
        fixture.session.stop("current", token, "user_stopped");
        assertEquals("stopped", fixture.platform.snapshot.get("status"));
    }

    @Test
    public void settingsAreReadAgainAfterPreparationAndUserSoundDisableIsRespected() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback playback = fixture.platform.latest();
        fixture.platform.settings.put("soundEnabled", false);
        playback.callbacks.prepared();
        assertEquals("blocked", fixture.platform.snapshot.get("status"));
        assertEquals("sound_disabled", fixture.platform.snapshot.get("stopReason"));
        assertEquals(0, playback.starts);
        assertEquals(0, playback.focusRequests);
        assertEquals(1, playback.releases);
    }

    @Test
    public void cancellationOnReceiverThreadBeforePreparedCallbackCannotAcquireFocus() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        fixture.requests.cancel("first");
        FakePlayback playback = fixture.platform.latest();
        playback.callbacks.prepared();
        assertEquals("cancelled", fixture.platform.snapshot.get("stopReason"));
        assertEquals(0, playback.focusRequests);
        assertEquals(0, playback.starts);
        assertEquals(1, playback.releases);
    }

    @Test
    public void cancellationDuringFocusRequestCannotStartAudio() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback playback = fixture.platform.latest();
        playback.duringFocus = () -> fixture.requests.cancel("first");
        playback.callbacks.prepared();
        assertEquals("stopped", fixture.platform.snapshot.get("status"));
        assertEquals("cancelled", fixture.platform.snapshot.get("stopReason"));
        assertEquals(0, playback.starts);
        assertEquals(1, playback.releases);
    }

    @Test
    public void focusDenialReleasesWithoutStarting() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback playback = fixture.platform.latest();
        playback.focusGranted = false;
        playback.callbacks.prepared();
        assertEquals("audio_focus_denied", fixture.platform.snapshot.get("stopReason"));
        assertEquals("denied", fixture.platform.snapshot.get("focusResult"));
        assertEquals(0, playback.starts);
        assertEquals(1, playback.releases);
    }

    @Test
    public void focusLossReentrantInsideRequestCannotBeOverriddenByGrantedReturn() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback playback = fixture.platform.latest();
        playback.duringFocus = () -> playback.callbacks.focusLost("audio_focus_lost");
        playback.callbacks.prepared();
        assertEquals("audio_focus_lost", fixture.platform.snapshot.get("stopReason"));
        assertEquals(0, playback.starts);
        assertEquals(1, playback.releases);
    }

    @Test
    public void slowForegroundStartupConsumesDeadlineAndCannotReplayStaleAlarm() {
        Fixture fixture = new Fixture();
        AlarmPlaybackRequests.Request request = fixture.requests.accept("queued", 6_000);
        fixture.platform.now = 6_001;
        fixture.session.start(request, "2026-10-23T12:00:00.000Z");
        assertEquals("failed", fixture.platform.snapshot.get("status"));
        assertEquals("timeout", fixture.platform.snapshot.get("stopReason"));
        assertTrue(fixture.platform.playbacks.isEmpty());
    }

    @Test
    public void remainingAlarmTtlShortensPreparationAndPlaybackDeadline() {
        Fixture fixture = new Fixture();
        AlarmPlaybackRequests.Request request = fixture.requests.accept("short_ttl", 1_000);
        fixture.platform.now = 300;
        fixture.session.start(request, "2026-10-23T12:00:00.000Z");
        assertEquals(700, fixture.platform.lastDelay);
        FakePlayback playback = fixture.platform.latest();
        playback.callbacks.prepared();
        assertEquals("playing", fixture.platform.snapshot.get("status"));
        fixture.platform.timeouts.get(0).run();
        assertEquals("timeout", fixture.platform.snapshot.get("stopReason"));
        assertEquals(1, playback.releases);
    }

    @Test
    public void timeoutDuringPreparationReleasesAndPreventsLateStart() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback playback = fixture.platform.latest();
        fixture.platform.timeouts.get(0).run();
        playback.callbacks.prepared();
        assertEquals("timeout", fixture.platform.snapshot.get("stopReason"));
        assertEquals(0, playback.starts);
        assertEquals(1, playback.releases);
    }

    @Test
    public void timeoutWhilePlayingReleasesAndIgnoresCompletion() {
        Fixture fixture = new Fixture();
        fixture.start("first");
        FakePlayback playback = fixture.platform.latest();
        playback.callbacks.prepared();
        fixture.platform.timeouts.get(0).run();
        playback.callbacks.completed();
        assertEquals("timeout", fixture.platform.snapshot.get("stopReason"));
        assertEquals(1, playback.releases);
        assertEquals(1, fixture.platform.idleCount);
    }

    @Test
    public void setupFailureIsTerminalWithoutLeakingTimeout() {
        Fixture fixture = new Fixture();
        fixture.platform.failSetup = true;
        fixture.start("first");
        assertEquals("player_setup_failed", fixture.platform.snapshot.get("stopReason"));
        assertEquals(1, fixture.platform.cancelledTimeouts);
        assertEquals(1, fixture.platform.idleCount);
    }

    @Test
    public void prepareAndStartFailuresReleaseResources() {
        Fixture fixture = new Fixture();
        fixture.platform.failPrepare = true;
        fixture.start("first");
        assertEquals("prepare_failed", fixture.platform.snapshot.get("stopReason"));
        assertEquals(1, fixture.platform.latest().releases);
        fixture.platform.failPrepare = false;
        fixture.start("second");
        FakePlayback playback = fixture.platform.latest();
        playback.failStart = true;
        playback.callbacks.prepared();
        assertEquals("playback_start_failed", fixture.platform.snapshot.get("stopReason"));
        assertEquals(1, playback.releases);
    }

    @Test
    public void dndUnknownAndUnavailableCriticalReadsNeverStartPlayback() {
        Fixture fixture = new Fixture();
        fixture.platform.settings.put("dndAllowance", "unknown");
        fixture.start("unknown");
        assertEquals("status_unavailable", fixture.platform.snapshot.get("stopReason"));
        fixture.platform.settings.put("dndAllowance", "allowed");
        fixture.platform.settings.put("readErrors", java.util.Arrays.asList("alarmVolume"));
        fixture.start("read_error");
        assertEquals("status_unavailable", fixture.platform.snapshot.get("stopReason"));
        assertTrue(fixture.platform.playbacks.isEmpty());
    }

    @Test
    public void soundAndNotificationRestrictionsAreRespectedWithoutUsingRingerAsABlock() {
        Map<String, Object> settings = allowedSettings();
        settings.put("ringerMode", 0);
        assertNull(AlarmPlaybackSession.blockingReason(settings));
        settings.put("dndAllowance", "blocked");
        assertEquals("dnd_blocked", AlarmPlaybackSession.blockingReason(settings));
        settings.put("dndAllowance", "allowed");
        settings.put("notificationsEnabled", false);
        assertEquals("notifications_disabled", AlarmPlaybackSession.blockingReason(settings));
        settings.put("notificationsEnabled", true);
        settings.put("channelEnabled", false);
        assertEquals("channel_disabled", AlarmPlaybackSession.blockingReason(settings));
        settings.put("channelEnabled", true);
        settings.put("channelImportance", 2);
        assertEquals("sound_disabled", AlarmPlaybackSession.blockingReason(settings));
        settings.put("channelImportance", 4);
        settings.put("alarmVolume", 0);
        assertEquals("alarm_volume_zero", AlarmPlaybackSession.blockingReason(settings));
        settings.put("alarmVolume", 7);
        settings.put("alarmStreamMuted", true);
        assertEquals("alarm_stream_muted", AlarmPlaybackSession.blockingReason(settings));
    }

    private static Map<String, Object> allowedSettings() {
        Map<String, Object> settings = new HashMap<>();
        for (String field : new String[]{"supported", "notificationsEnabled", "channelCreated",
                "channelEnabled", "soundEnabled"}) settings.put(field, true);
        settings.put("alarmStreamMuted", false);
        settings.put("channelImportance", 4);
        settings.put("alarmVolume", 7);
        settings.put("alarmVolumeMax", 7);
        settings.put("dndAllowance", "allowed");
        settings.put("readErrors", new ArrayList<String>());
        return settings;
    }

    private static final class Fixture {
        final AlarmPlaybackRequests requests = new AlarmPlaybackRequests();
        final FakePlatform platform = new FakePlatform(requests);
        final AlarmPlaybackSession session = new AlarmPlaybackSession(platform);

        void start(String key) {
            AlarmPlaybackRequests.Request request = requests.accept(key,
                    platform.now + AlarmPlaybackSession.TIMEOUT_MS);
            session.start(request, "2026-10-23T12:00:00.000Z");
        }
    }

    private static final class FakePlatform implements AlarmPlaybackSession.Platform {
        final AlarmPlaybackRequests requests;
        final Map<String, Object> settings = allowedSettings();
        final List<FakePlayback> playbacks = new ArrayList<>();
        final List<Runnable> timeouts = new ArrayList<>();
        Map<String, Object> snapshot;
        long now;
        long lastDelay;
        int idleCount;
        int cancelledTimeouts;
        boolean failSetup;
        boolean failPrepare;

        FakePlatform(AlarmPlaybackRequests requests) { this.requests = requests; }
        public Map<String, Object> readSettings() { return settings; }
        public boolean requestAllowed(AlarmPlaybackRequests.Request request) {
            return requests.isAllowed(request, true);
        }
        public AlarmPlaybackSession.Playback createPlayback(AlarmPlaybackSession.Callbacks callbacks) throws Exception {
            if (failSetup) throw new Exception("setup");
            FakePlayback playback = new FakePlayback(callbacks);
            playback.failPrepare = failPrepare;
            playbacks.add(playback);
            return playback;
        }
        public Runnable scheduleTimeout(Runnable callback, long delayMs) {
            assertTrue(delayMs > 0 && delayMs <= AlarmPlaybackSession.TIMEOUT_MS);
            lastDelay = delayMs;
            timeouts.add(callback);
            return () -> cancelledTimeouts++;
        }
        public long elapsedRealtimeMs() { return now; }
        public String utcNow() { return "2026-10-23T12:00:00.000Z"; }
        public void changed(int token, Map<String, Object> snapshot) { this.snapshot = snapshot; }
        public void idle() { idleCount++; }
        FakePlayback latest() { return playbacks.get(playbacks.size() - 1); }
    }

    private static final class FakePlayback implements AlarmPlaybackSession.Playback {
        final AlarmPlaybackSession.Callbacks callbacks;
        int starts;
        int releases;
        int focusRequests;
        boolean focusGranted = true;
        boolean failPrepare;
        boolean failStart;
        Runnable duringFocus;

        FakePlayback(AlarmPlaybackSession.Callbacks callbacks) { this.callbacks = callbacks; }
        public void prepareAsync() throws Exception { if (failPrepare) throw new Exception("prepare"); }
        public boolean requestFocus() {
            focusRequests++;
            if (duringFocus != null) duringFocus.run();
            return focusGranted;
        }
        public void start() { if (failStart) throw new IllegalStateException("start"); starts++; }
        public void release() { releases++; }
    }
}
