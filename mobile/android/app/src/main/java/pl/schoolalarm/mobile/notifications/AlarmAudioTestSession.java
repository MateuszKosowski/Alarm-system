package pl.schoolalarm.mobile.notifications;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Main-thread, foreground-only experiment; it never claims that the user heard playback. */
final class AlarmAudioTestSession {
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
        boolean isVisible();
        Playback createPlayback(Callbacks callbacks) throws Exception;
        Runnable scheduleTimeout(Runnable callback, long delayMs);
        long elapsedRealtimeMs();
        String utcNow();
    }

    private static final String[] BOOLEAN_FIELDS = {
            "supported", "notificationsEnabled", "channelCreated", "channelEnabled",
            "soundEnabled", "alarmStreamMuted", "channelBypassesDnd", "policyAccessGranted",
            "soundStreamMutedEstimate"
    };
    private static final String[] NUMBER_FIELDS = {
            "channelImportance", "soundUsage", "soundContentType", "alarmVolume", "alarmVolumeMax",
            "ringerMode", "interruptionFilter", "soundFlags", "soundVolumeControlStreamEstimate",
            "soundStreamVolumeEstimate", "soundStreamVolumeMaxEstimate"
    };
    private static final List<String> SAFE_READ_ERRORS = Arrays.asList(
            "deviceInfo", "notificationsEnabled", "policyAccessGranted", "channel", "channelFingerprint",
            "dndPolicy", "vibrator", "alarmVolume", "alarmStreamMuted", "ringerMode", "audioMapping");
    private static final List<String> CRITICAL_READ_ERRORS = Arrays.asList(
            "notificationsEnabled", "channel", "dndPolicy", "alarmVolume", "alarmStreamMuted");
    private static final List<String> SAFE_DND_REASONS = Arrays.asList(
            "unsupported", "dnd_off", "alarms_only", "total_silence", "legacy_priority",
            "policy_unavailable", "alarms_allowed", "alarms_disallowed", "filter_unknown");

    private final Platform platform;
    private int nextAttemptId;
    private Attempt current;

    private static final class Attempt {
        final int id;
        final String requestedAt;
        final long deadlineMs;
        Map<String, Object> preconditions = new LinkedHashMap<>();
        String startedAt;
        String finishedAt;
        String status = "preparing";
        String focusResult = "not_requested";
        String stopReason;
        Playback playback;
        Runnable cancelTimeout;
        boolean preparedHandled;

        Attempt(int id, String requestedAt, long deadlineMs) {
            this.id = id;
            this.requestedAt = requestedAt;
            this.deadlineMs = deadlineMs;
        }

        boolean active() {
            return "preparing".equals(status) || "playing".equals(status);
        }
    }

    AlarmAudioTestSession(Platform platform) {
        this.platform = platform;
    }

    Map<String, Object> start() {
        stop("restarted", null);
        long deadlineMs = platform.elapsedRealtimeMs() + TIMEOUT_MS;
        Attempt attempt = new Attempt(++nextAttemptId, platform.utcNow(), deadlineMs);
        current = attempt;
        String block = assess(attempt);
        if (block != null) {
            finish(attempt, "blocked", block);
            return snapshot();
        }
        long remainingMs = attempt.deadlineMs - platform.elapsedRealtimeMs();
        if (remainingMs <= 0) {
            finish(attempt, "failed", "timeout");
            return snapshot();
        }
        try {
            attempt.cancelTimeout = platform.scheduleTimeout(
                    () -> finish(attempt, "failed", "timeout"), remainingMs);
            attempt.playback = platform.createPlayback(new Callbacks() {
                @Override
                public void prepared() {
                    onPrepared(attempt);
                }

                @Override
                public void completed() {
                    finish(attempt, "completed", "completed");
                }

                @Override
                public void failed() {
                    finish(attempt, "failed", "playback_failed");
                }

                @Override
                public void focusLost(String reason) {
                    if (!Arrays.asList("audio_focus_lost", "audio_focus_lost_transient",
                            "audio_focus_ducked").contains(reason)) reason = "audio_focus_lost";
                    finish(attempt, "stopped", reason);
                }
            });
        } catch (Exception unavailable) {
            finish(attempt, "failed", "player_setup_failed");
            return snapshot();
        }
        try {
            attempt.playback.prepareAsync();
        } catch (Exception unavailable) {
            finish(attempt, "failed", "prepare_failed");
        }
        return snapshot();
    }

    private void onPrepared(Attempt attempt) {
        if (!isActive(attempt) || attempt.preparedHandled) return;
        attempt.preparedHandled = true;
        // The settings may have changed while the asynchronous player was preparing.
        String block = assess(attempt);
        if (block != null) {
            finish(attempt, "blocked", block);
            return;
        }
        if (platform.elapsedRealtimeMs() >= attempt.deadlineMs) {
            finish(attempt, "failed", "timeout");
            return;
        }
        boolean granted;
        try {
            granted = attempt.playback.requestFocus();
        } catch (RuntimeException unavailable) {
            granted = false;
        }
        if (!isActive(attempt)) return;
        attempt.focusResult = granted ? "granted" : "denied";
        if (!granted) {
            finish(attempt, "failed", "audio_focus_denied");
            return;
        }
        try {
            attempt.playback.start();
            if (isActive(attempt)) {
                attempt.startedAt = platform.utcNow();
                attempt.status = "playing";
            }
        } catch (RuntimeException unavailable) {
            finish(attempt, "failed", "playback_start_failed");
        }
    }

    void stop(String reason, Integer expectedAttemptId) {
        if (current == null || (expectedAttemptId != null && expectedAttemptId != current.id)) return;
        finish(current, "stopped", reason);
    }

    Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attemptId", current == null ? 0 : current.id);
        result.put("requestedAt", current == null ? null : current.requestedAt);
        result.put("startedAt", current == null ? null : current.startedAt);
        result.put("finishedAt", current == null ? null : current.finishedAt);
        result.put("status", current == null ? "not_run" : current.status);
        result.put("focusResult", current == null ? "not_requested" : current.focusResult);
        result.put("stopReason", current == null ? null : current.stopReason);
        Map<String, Object> preconditions = new LinkedHashMap<>();
        if (current != null) {
            preconditions.putAll(current.preconditions);
            if (preconditions.get("readErrors") instanceof List<?>) {
                preconditions.put("readErrors", new ArrayList<>((List<?>) preconditions.get("readErrors")));
            }
        }
        result.put("preconditions", preconditions);
        return result;
    }

    private boolean isActive(Attempt attempt) {
        return current == attempt && attempt.active();
    }

    private void finish(Attempt attempt, String status, String reason) {
        if (!isActive(attempt)) return;
        // Mark terminal before releasing; a queued callback can never resume this attempt.
        attempt.status = status;
        attempt.stopReason = reason;
        attempt.finishedAt = platform.utcNow();
        if (attempt.cancelTimeout != null) {
            try {
                attempt.cancelTimeout.run();
            } catch (RuntimeException unavailable) {
                // Terminal state still prevents a delayed timeout from affecting a newer test.
            }
            attempt.cancelTimeout = null;
        }
        Playback playback = attempt.playback;
        attempt.playback = null;
        if (playback != null) {
            try {
                playback.release();
            } catch (RuntimeException unavailable) {
                // A cleanup failure must never allow a callback to revive a stopped test.
            }
        }
    }

    private String assess(Attempt attempt) {
        Map<String, Object> settings;
        try {
            settings = platform.readSettings();
        } catch (RuntimeException unavailable) {
            return "status_unavailable";
        }
        if (settings == null) return "status_unavailable";
        attempt.preconditions = safePreconditions(settings);
        if (!Boolean.TRUE.equals(settings.get("supported"))) {
            return Boolean.FALSE.equals(settings.get("supported")) ? "unsupported" : "status_unavailable";
        }
        if (!platform.isVisible()) return "activity_not_visible";
        Object errors = settings.get("readErrors");
        if (!(errors instanceof Iterable<?>)) return "status_unavailable";
        for (Object error : (Iterable<?>) errors) {
            if (CRITICAL_READ_ERRORS.contains(error)) return "status_unavailable";
        }
        for (String field : Arrays.asList("notificationsEnabled", "channelCreated", "channelEnabled",
                "soundEnabled", "alarmStreamMuted")) {
            if (!(settings.get(field) instanceof Boolean)) return "status_unavailable";
        }
        if (!Boolean.TRUE.equals(settings.get("notificationsEnabled"))) return "notifications_disabled";
        if (!Boolean.TRUE.equals(settings.get("channelCreated"))
                || !Boolean.TRUE.equals(settings.get("channelEnabled"))) return "channel_disabled";
        if (!Boolean.TRUE.equals(settings.get("soundEnabled"))) return "sound_disabled";
        if (!(settings.get("alarmVolume") instanceof Number)
                || !(settings.get("alarmVolumeMax") instanceof Number)) return "status_unavailable";
        if (((Number) settings.get("alarmVolumeMax")).intValue() <= 0) return "status_unavailable";
        if (((Number) settings.get("alarmVolume")).intValue() <= 0) return "alarm_volume_zero";
        if (Boolean.TRUE.equals(settings.get("alarmStreamMuted"))) return "alarm_stream_muted";
        if ("blocked".equals(settings.get("dndAllowance"))) return "dnd_blocked";
        if (!"allowed".equals(settings.get("dndAllowance"))) return "status_unavailable";
        return null;
    }

    private static Map<String, Object> safePreconditions(Map<String, Object> settings) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String field : BOOLEAN_FIELDS) {
            Object value = settings.get(field);
            if (value instanceof Boolean) result.put(field, value);
        }
        for (String field : NUMBER_FIELDS) {
            Object value = settings.get(field);
            if (value instanceof Number) result.put(field, ((Number) value).intValue());
        }
        Object allowance = settings.get("dndAllowance");
        if (Arrays.asList("allowed", "blocked", "unknown").contains(allowance)) result.put("dndAllowance", allowance);
        Object reason = settings.get("dndReason");
        if (SAFE_DND_REASONS.contains(reason)) result.put("dndReason", reason);
        List<String> errors = new ArrayList<>();
        Object sourceErrors = settings.get("readErrors");
        if (sourceErrors instanceof Iterable<?>) {
            for (Object error : (Iterable<?>) sourceErrors) {
                if (SAFE_READ_ERRORS.contains(error) && !errors.contains(error)) errors.add((String) error);
            }
        }
        result.put("readErrors", errors);
        return result;
    }
}
