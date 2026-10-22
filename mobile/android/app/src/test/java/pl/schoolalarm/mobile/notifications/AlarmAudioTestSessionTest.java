package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public final class AlarmAudioTestSessionTest {
    @Test
    public void ownPlaybackDoesNotRequireNotificationAudioUsageImportanceOrDndAccess() {
        FakePlatform platform = new FakePlatform();
        platform.settings.put("channelImportance", 1);
        platform.settings.put("soundUsage", 5);
        platform.settings.put("policyAccessGranted", false);
        platform.settings.put("channelBypassesDnd", false);
        platform.settings.put("hasVibrator", false);
        platform.settings.put("ringerMode", 1);
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);

        assertEquals("not_run", session.snapshot().get("status"));
        assertEquals("preparing", session.start().get("status"));
        FakePlayback playback = platform.lastPlayback();
        assertEquals(1, playback.prepareCount);
        assertEquals(0, playback.focusRequests);
        playback.callbacks.prepared();
        assertEquals("playing", session.snapshot().get("status"));
        assertEquals("granted", session.snapshot().get("focusResult"));
        assertNotNull(session.snapshot().get("startedAt"));
        assertEquals(1, playback.startCount);

        playback.callbacks.completed();
        Map<String, Object> completed = session.snapshot();
        assertEquals("completed", completed.get("status"));
        assertEquals("completed", completed.get("stopReason"));
        assertNotNull(completed.get("finishedAt"));
        assertEquals(1, playback.releaseCount);
        assertEquals(1, platform.cancelledTimeouts);
        session.stop("user_stopped", null);
        assertEquals(completed, session.snapshot());
        assertFalse(completed.containsKey("heard"));
    }

    @Test
    public void stoppingDuringPreparationPreventsEveryLateCallbackFromStartingAudio() {
        FakePlatform platform = new FakePlatform();
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        int id = (Integer) session.start().get("attemptId");
        FakePlayback playback = platform.lastPlayback();
        session.stop("screen_hidden", id);
        Map<String, Object> stopped = session.snapshot();

        playback.callbacks.prepared();
        playback.callbacks.completed();
        playback.callbacks.failed();
        playback.callbacks.focusLost("audio_focus_lost");
        platform.timeouts.get(0).run();

        assertEquals(stopped, session.snapshot());
        assertEquals(0, playback.startCount);
        assertEquals(0, playback.focusRequests);
        assertEquals(1, playback.releaseCount);
    }

    @Test
    public void restartingIsolatesOldListenersTimeoutAndScopedStopFromTheNewAttempt() {
        FakePlatform platform = new FakePlatform();
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        int firstId = (Integer) session.start().get("attemptId");
        FakePlayback first = platform.lastPlayback();
        int secondId = (Integer) session.start().get("attemptId");
        FakePlayback second = platform.lastPlayback();
        assertTrue(secondId > firstId);
        assertEquals(1, first.releaseCount);

        first.callbacks.prepared();
        first.callbacks.failed();
        first.callbacks.completed();
        platform.timeouts.get(0).run();
        session.stop("user_stopped", firstId);
        assertEquals("preparing", session.snapshot().get("status"));
        assertEquals(0, second.releaseCount);
        second.callbacks.prepared();
        assertEquals("playing", session.snapshot().get("status"));
        assertEquals(1, second.startCount);
        session.stop("user_stopped", secondId);
        assertEquals(1, second.releaseCount);
        assertEquals("user_stopped", session.snapshot().get("stopReason"));
    }

    @Test
    public void deniedAudioFocusCannotStartThePlayer() {
        FakePlatform platform = new FakePlatform();
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        session.start();
        FakePlayback playback = platform.lastPlayback();
        playback.focusGranted = false;
        playback.callbacks.prepared();

        assertEquals("failed", session.snapshot().get("status"));
        assertEquals("audio_focus_denied", session.snapshot().get("stopReason"));
        assertEquals("denied", session.snapshot().get("focusResult"));
        assertNull(session.snapshot().get("startedAt"));
        assertEquals(0, playback.startCount);
        assertEquals(1, playback.releaseCount);
    }

    @Test
    public void focusLossDeliveredInsideRequestCannotBeOverriddenByItsGrantedReturnValue() {
        FakePlatform platform = new FakePlatform();
        platform.failPhase = "focus_loss_during_request";
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        session.start();
        FakePlayback playback = platform.lastPlayback();
        playback.callbacks.prepared();
        assertEquals("stopped", session.snapshot().get("status"));
        assertEquals("audio_focus_lost", session.snapshot().get("stopReason"));
        assertEquals(0, playback.startCount);
        assertEquals(1, playback.releaseCount);
    }

    @Test
    public void everyFocusLossReleasesPlaybackAndNeverResumesIt() {
        for (String reason : Arrays.asList("audio_focus_lost", "audio_focus_lost_transient", "audio_focus_ducked")) {
            FakePlatform platform = new FakePlatform();
            AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
            session.start();
            FakePlayback playback = platform.lastPlayback();
            playback.callbacks.prepared();
            playback.callbacks.focusLost(reason);
            playback.callbacks.prepared();
            assertEquals(reason, session.snapshot().get("stopReason"));
            assertEquals("stopped", session.snapshot().get("status"));
            assertEquals(1, playback.startCount);
            assertEquals(1, playback.releaseCount);
        }
    }

    @Test
    public void totalDeadlineCoversBothPreparationAndPlayback() {
        for (boolean prepared : Arrays.asList(false, true)) {
            FakePlatform platform = new FakePlatform();
            AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
            session.start();
            FakePlayback playback = platform.lastPlayback();
            if (prepared) playback.callbacks.prepared();
            assertEquals(6_000, platform.lastDelayMs);
            platform.timeouts.get(0).run();
            playback.callbacks.prepared();
            assertEquals("failed", session.snapshot().get("status"));
            assertEquals("timeout", session.snapshot().get("stopReason"));
            assertEquals(prepared ? 1 : 0, playback.startCount);
            assertEquals(1, playback.releaseCount);
        }
    }

    @Test
    public void delayedPreparedCallbackCannotStartAfterTheOriginalDeadline() {
        FakePlatform platform = new FakePlatform();
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        session.start();
        FakePlayback playback = platform.lastPlayback();
        platform.elapsedMs = 6_001;
        playback.callbacks.prepared();
        assertEquals("timeout", session.snapshot().get("stopReason"));
        assertEquals(0, playback.focusRequests);
        assertEquals(0, playback.startCount);
        assertEquals(1, playback.releaseCount);
    }

    @Test
    public void settingsAndActivityVisibilityAreCheckedAgainBeforeFocusAndPlayback() {
        for (boolean visible : Arrays.asList(false, true)) {
            FakePlatform platform = new FakePlatform();
            AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
            session.start();
            FakePlayback playback = platform.lastPlayback();
            if (visible) platform.settings.put("dndAllowance", "blocked");
            else platform.visible = false;
            playback.callbacks.prepared();
            assertEquals("blocked", session.snapshot().get("status"));
            assertEquals(visible ? "dnd_blocked" : "activity_not_visible", session.snapshot().get("stopReason"));
            assertEquals(0, playback.focusRequests);
            assertEquals(0, playback.startCount);
            assertEquals(1, playback.releaseCount);
        }
    }

    @Test
    public void explicitDisabledSettingsAreRespectedWithoutCreatingPlayer() {
        assertBlocked("supported", false, "unsupported");
        assertBlocked("notificationsEnabled", false, "notifications_disabled");
        assertBlocked("channelCreated", false, "channel_disabled");
        assertBlocked("channelEnabled", false, "channel_disabled");
        assertBlocked("soundEnabled", false, "sound_disabled");
        assertBlocked("alarmVolume", 0, "alarm_volume_zero");
        assertBlocked("alarmStreamMuted", true, "alarm_stream_muted");
        assertBlocked("dndAllowance", "blocked", "dnd_blocked");
    }

    @Test
    public void missingUnreadableAndUnknownSettingsFailSafely() {
        for (String field : Arrays.asList("supported", "notificationsEnabled", "channelCreated", "channelEnabled",
                "soundEnabled", "alarmVolume", "alarmVolumeMax", "alarmStreamMuted", "dndAllowance", "readErrors")) {
            assertBlocked(field, null, "status_unavailable");
        }
        assertBlocked("dndAllowance", "unknown", "status_unavailable");
        assertBlocked("alarmVolumeMax", 0, "status_unavailable");
        for (String error : Arrays.asList("notificationsEnabled", "channel", "dndPolicy", "alarmVolume", "alarmStreamMuted")) {
            assertBlocked("readErrors", List.of(error), "status_unavailable");
        }
        FakePlatform platform = new FakePlatform();
        platform.readFails = true;
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        assertEquals("status_unavailable", session.start().get("stopReason"));
        assertTrue(platform.playbacks.isEmpty());
    }

    @Test
    public void unrelatedDiagnosticsAndVibrationErrorsDoNotBlockTheAudioExperiment() {
        FakePlatform platform = new FakePlatform();
        platform.settings.put("readErrors", List.of("vibrator", "deviceInfo", "policyAccessGranted",
                "channelFingerprint", "audioMapping", "ringerMode"));
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        assertEquals("preparing", session.start().get("status"));
    }

    @Test
    public void setupPrepareAndStartFailuresReleaseResourcesAndExportOnlyFixedCodes() {
        for (String phase : Arrays.asList("setup", "prepare", "start", "callback")) {
            FakePlatform platform = new FakePlatform();
            platform.failPhase = phase;
            AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
            session.start();
            FakePlayback playback = platform.playbacks.isEmpty() ? null : platform.lastPlayback();
            if ("start".equals(phase)) playback.callbacks.prepared();
            if ("callback".equals(phase)) playback.callbacks.failed();
            assertEquals("failed", session.snapshot().get("status"));
            assertFalse(session.snapshot().toString().contains("private URI"));
            if (playback != null) assertEquals(1, playback.releaseCount);
            assertEquals(1, platform.cancelledTimeouts);
        }
    }

    @Test
    public void exportedPreconditionsExcludeUnknownFieldsAndRawReadErrors() {
        FakePlatform platform = new FakePlatform();
        platform.settings.put("deviceToken", "secret");
        platform.settings.put("channelSoundUri", "private URI");
        platform.settings.put("dndReason", "private URI");
        platform.settings.put("readErrors", Arrays.asList("audioMapping", "private URI", null));
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        Map<String, Object> snapshot = session.start();
        assertFalse(snapshot.toString().contains("secret"));
        assertFalse(snapshot.toString().contains("private URI"));
        Map<?, ?> preconditions = (Map<?, ?>) snapshot.get("preconditions");
        assertEquals(List.of("audioMapping"), preconditions.get("readErrors"));
        preconditions.clear();
        assertFalse(((Map<?, ?>) session.snapshot().get("preconditions")).isEmpty());
    }

    @Test
    public void cleanupExceptionCannotReviveAStoppedAttemptOrEscapeIntoCallback() {
        FakePlatform platform = new FakePlatform();
        platform.failPhase = "release";
        AlarmAudioTestSession session = new AlarmAudioTestSession(platform);
        session.start();
        FakePlayback playback = platform.lastPlayback();
        session.stop("activity_destroyed", null);
        playback.callbacks.prepared();
        assertEquals("stopped", session.snapshot().get("status"));
        assertEquals(0, playback.startCount);
        assertEquals(1, playback.releaseCount);
    }

    private static void assertBlocked(String field, Object value, String reason) {
        FakePlatform platform = new FakePlatform();
        platform.settings.put(field, value);
        Map<String, Object> result = new AlarmAudioTestSession(platform).start();
        assertEquals(field, "blocked", result.get("status"));
        assertEquals(field, reason, result.get("stopReason"));
        assertTrue(field, platform.playbacks.isEmpty());
    }

    private static Map<String, Object> readySettings() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("supported", true);
        settings.put("notificationsEnabled", true);
        settings.put("channelCreated", true);
        settings.put("channelEnabled", true);
        settings.put("channelImportance", 4);
        settings.put("soundEnabled", true);
        settings.put("soundUsage", 4);
        settings.put("soundContentType", 4);
        settings.put("alarmVolume", 11);
        settings.put("alarmVolumeMax", 15);
        settings.put("alarmStreamMuted", false);
        settings.put("dndAllowance", "allowed");
        settings.put("dndReason", "dnd_off");
        settings.put("readErrors", List.of());
        return settings;
    }

    private static final class FakePlatform implements AlarmAudioTestSession.Platform {
        Map<String, Object> settings = readySettings();
        final List<FakePlayback> playbacks = new ArrayList<>();
        final List<Runnable> timeouts = new ArrayList<>();
        boolean visible = true;
        boolean readFails;
        String failPhase;
        long lastDelayMs;
        long elapsedMs;
        int cancelledTimeouts;
        int clockTick;

        @Override
        public Map<String, Object> readSettings() {
            if (readFails) throw new IllegalStateException("private URI");
            return settings;
        }

        @Override
        public boolean isVisible() {
            return visible;
        }

        @Override
        public AlarmAudioTestSession.Playback createPlayback(AlarmAudioTestSession.Callbacks callbacks) {
            if ("setup".equals(failPhase)) throw new IllegalStateException("private URI");
            FakePlayback playback = new FakePlayback(callbacks, failPhase);
            playbacks.add(playback);
            return playback;
        }

        @Override
        public Runnable scheduleTimeout(Runnable callback, long delayMs) {
            lastDelayMs = delayMs;
            timeouts.add(callback);
            return () -> cancelledTimeouts++;
        }

        @Override
        public long elapsedRealtimeMs() {
            return elapsedMs;
        }

        @Override
        public String utcNow() {
            return "2026-10-23T10:00:" + String.format("%02d", clockTick++) + ".000Z";
        }

        FakePlayback lastPlayback() {
            return playbacks.get(playbacks.size() - 1);
        }
    }

    private static final class FakePlayback implements AlarmAudioTestSession.Playback {
        final AlarmAudioTestSession.Callbacks callbacks;
        final String failPhase;
        boolean focusGranted = true;
        int prepareCount;
        int focusRequests;
        int startCount;
        int releaseCount;

        FakePlayback(AlarmAudioTestSession.Callbacks callbacks, String failPhase) {
            this.callbacks = callbacks;
            this.failPhase = failPhase;
        }

        @Override
        public void prepareAsync() {
            prepareCount++;
            if ("prepare".equals(failPhase)) throw new IllegalStateException("private URI");
        }

        @Override
        public boolean requestFocus() {
            focusRequests++;
            if ("focus_loss_during_request".equals(failPhase)) callbacks.focusLost("audio_focus_lost");
            return focusGranted;
        }

        @Override
        public void start() {
            startCount++;
            if ("start".equals(failPhase)) throw new IllegalStateException("private URI");
        }

        @Override
        public void release() {
            releaseCount++;
            if ("release".equals(failPhase)) throw new IllegalStateException("private URI");
        }
    }
}
