package pl.schoolalarm.mobile.notifications;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Finite remote playback, with stale-callback and cancellation guards independent of Android. */
final class AlarmPlaybackSession {
    static final long TIMEOUT_MS = 6_000;

    interface Callbacks {
        void prepared();
        void completed();
        void failed();
        void focusLost(String reason);
    }

    interface Playback {
        void prepareAsync() throws Exception;
        boolean requestFocus();
        void start();
        void release();
    }

    interface Platform {
        Map<String, Object> readSettings();
        boolean requestAllowed(AlarmPlaybackRequests.Request request);
        Playback createPlayback(Callbacks callbacks) throws Exception;
        Runnable scheduleTimeout(Runnable callback, long delayMs);
        long elapsedRealtimeMs();
        String utcNow();
        void changed(int token, Map<String, Object> snapshot);
        void idle();
    }

    private static final class Attempt {
        final AlarmPlaybackRequests.Request request;
        final String requestedAt;
        final long deadline;
        String startedAt;
        String finishedAt;
        String status = "preparing";
        String focusResult = "not_requested";
        String stopReason;
        Playback playback;
        Runnable cancelTimeout;
        boolean preparedHandled;

        Attempt(AlarmPlaybackRequests.Request request, String requestedAt, long deadline) {
            this.request = request;
            this.requestedAt = requestedAt;
            this.deadline = deadline;
        }

        boolean active() {
            return "preparing".equals(status) || "playing".equals(status);
        }
    }

    private final Platform platform;
    private Attempt current;

    AlarmPlaybackSession(Platform platform) {
        this.platform = platform;
    }

    void start(AlarmPlaybackRequests.Request request, String requestedAt) {
        Attempt attempt = new Attempt(request, requestedAt, request.deadlineMs);
        String block = assess(attempt);
        if (block != null) {
            attempt.status = "blocked";
            attempt.stopReason = block;
            attempt.finishedAt = platform.utcNow();
            publish(attempt);
            if (!isActive()) platform.idle();
            return;
        }
        long remaining = attempt.deadline - platform.elapsedRealtimeMs();
        if (remaining <= 0) {
            attempt.status = "failed";
            attempt.stopReason = "timeout";
            attempt.finishedAt = platform.utcNow();
            publish(attempt);
            if (!isActive()) platform.idle();
            return;
        }
        finish(current, "stopped", "replaced", false);
        current = attempt;
        publish(attempt);
        try {
            attempt.cancelTimeout = platform.scheduleTimeout(
                    () -> finish(attempt, "failed", "timeout", true), remaining);
            attempt.playback = platform.createPlayback(new Callbacks() {
                public void prepared() { onPrepared(attempt); }
                public void completed() { finish(attempt, "completed", "completed", true); }
                public void failed() { finish(attempt, "failed", "playback_failed", true); }
                public void focusLost(String reason) {
                    if (!Arrays.asList("audio_focus_lost", "audio_focus_lost_transient",
                            "audio_focus_ducked").contains(reason)) reason = "audio_focus_lost";
                    finish(attempt, "stopped", reason, true);
                }
            });
        } catch (Exception unavailable) {
            finish(attempt, "failed", "player_setup_failed", true);
            return;
        }
        try {
            attempt.playback.prepareAsync();
        } catch (Exception unavailable) {
            finish(attempt, "failed", "prepare_failed", true);
        }
    }

    void stop(String key, String reason) {
        if (current == null || (key != null && !current.request.key.equals(key))) return;
        finish(current, "stopped", reason, true);
    }

    void stop(String key, int expectedToken, String reason) {
        if (current == null || current.request.token != expectedToken) return;
        stop(key, reason);
    }

    void stopThrough(int lastCancelledToken, String reason) {
        if (current == null || current.request.token > lastCancelledToken) return;
        stop(null, reason);
    }

    void stopRemoteThrough(int lastCancelledToken, String reason) {
        if (current == null || !current.request.source.remote) return;
        stopThrough(lastCancelledToken, reason);
    }

    boolean isActive() {
        return current != null && current.active();
    }

    private void onPrepared(Attempt attempt) {
        if (!active(attempt) || attempt.preparedHandled) return;
        attempt.preparedHandled = true;
        String block = assess(attempt);
        if (block != null) {
            finish(attempt, "blocked", block, true);
            return;
        }
        if (platform.elapsedRealtimeMs() >= attempt.deadline) {
            finish(attempt, "failed", "timeout", true);
            return;
        }
        boolean granted;
        try {
            granted = attempt.playback.requestFocus();
        } catch (RuntimeException unavailable) {
            granted = false;
        }
        if (!active(attempt)) return;
        attempt.focusResult = granted ? "granted" : "denied";
        if (!granted) {
            finish(attempt, "failed", "audio_focus_denied", true);
            return;
        }
        // CANCEL or disabling push may arrive from the receiver thread during requestAudioFocus.
        if (!platform.requestAllowed(attempt.request)) {
            finish(attempt, "stopped", "cancelled", true);
            return;
        }
        try {
            attempt.playback.start();
            if (active(attempt)) {
                attempt.status = "playing";
                attempt.startedAt = platform.utcNow();
                publish(attempt);
            }
        } catch (RuntimeException unavailable) {
            finish(attempt, "failed", "playback_start_failed", true);
        }
    }

    private boolean active(Attempt attempt) {
        return attempt != null && current == attempt && attempt.active();
    }

    private void finish(Attempt attempt, String status, String reason, boolean notifyIdle) {
        if (!active(attempt)) return;
        attempt.status = status;
        attempt.stopReason = reason;
        attempt.finishedAt = platform.utcNow();
        if (attempt.cancelTimeout != null) {
            try { attempt.cancelTimeout.run(); } catch (RuntimeException ignored) { }
            attempt.cancelTimeout = null;
        }
        Playback playback = attempt.playback;
        attempt.playback = null;
        if (playback != null) {
            try { playback.release(); } catch (RuntimeException ignored) { }
        }
        publish(attempt);
        if (notifyIdle) platform.idle();
    }

    private void publish(Attempt attempt) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attemptId", attempt.request.token);
        result.put("source", attempt.request.source.diagnosticName);
        result.put("requestedAt", attempt.requestedAt);
        result.put("startedAt", attempt.startedAt);
        result.put("finishedAt", attempt.finishedAt);
        result.put("status", attempt.status);
        result.put("focusResult", attempt.focusResult);
        result.put("stopReason", attempt.stopReason);
        result.put("foregroundServiceStarted", true);
        platform.changed(attempt.request.token, result);
    }

    private String assess(Attempt attempt) {
        if (!platform.requestAllowed(attempt.request)) return "cancelled";
        try {
            return blockingReason(platform.readSettings());
        } catch (RuntimeException unavailable) {
            return "status_unavailable";
        }
    }

    static String blockingReason(Map<String, Object> settings) {
        if (settings == null || !Boolean.TRUE.equals(settings.get("supported"))) return "status_unavailable";
        Object errors = settings.get("readErrors");
        if (!(errors instanceof Iterable<?>)) return "status_unavailable";
        for (Object error : (Iterable<?>) errors) {
            if (Arrays.asList("notificationsEnabled", "channel", "dndPolicy", "alarmVolume",
                    "alarmStreamMuted").contains(error)) return "status_unavailable";
        }
        for (String field : Arrays.asList("notificationsEnabled", "channelCreated", "channelEnabled",
                "soundEnabled", "alarmStreamMuted")) {
            if (!(settings.get(field) instanceof Boolean)) return "status_unavailable";
        }
        if (!Boolean.TRUE.equals(settings.get("notificationsEnabled"))) return "notifications_disabled";
        if (!Boolean.TRUE.equals(settings.get("channelCreated"))
                || !Boolean.TRUE.equals(settings.get("channelEnabled"))) return "channel_disabled";
        if (!Boolean.TRUE.equals(settings.get("soundEnabled"))) return "sound_disabled";
        if (!(settings.get("channelImportance") instanceof Number)) return "status_unavailable";
        if (((Number) settings.get("channelImportance")).intValue() < 3) return "sound_disabled";
        if (!(settings.get("alarmVolume") instanceof Number)
                || !(settings.get("alarmVolumeMax") instanceof Number)
                || ((Number) settings.get("alarmVolumeMax")).intValue() <= 0) return "status_unavailable";
        if (((Number) settings.get("alarmVolume")).intValue() <= 0) return "alarm_volume_zero";
        if (Boolean.TRUE.equals(settings.get("alarmStreamMuted"))) return "alarm_stream_muted";
        if ("blocked".equals(settings.get("dndAllowance"))) return "dnd_blocked";
        if (!"allowed".equals(settings.get("dndAllowance"))) return "status_unavailable";
        return null;
    }
}
