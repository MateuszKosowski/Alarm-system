package pl.schoolalarm.mobile.notifications;

/** Coordinates the visual notification with a separately owned, finite alarm sound. */
final class RemoteAlarmAudioRouting {
    interface Player {
        String start(String key);
        void stop(String key);
        void abort(String key);
    }

    interface Publisher {
        void post(boolean useVisualChannel);
    }

    private RemoteAlarmAudioRouting() {
    }

    static String post(String key, boolean cancelled, Player player, Publisher publisher) {
        if (cancelled) {
            try { player.stop(key); }
            catch (RuntimeException ignored) { /* The visual cancellation still needs to be posted. */ }
            key = cancellationKey(key);
        }
        String result;
        try {
            result = player.start(key);
        } catch (RuntimeException rejected) {
            // A request could have reached the service before its caller failed.
            try { player.abort(key); }
            catch (RuntimeException ignored) { /* Still retain the existing visual delivery. */ }
            // A failed player request must not prevent the existing notification fallback.
            publisher.post(false);
            return "foreground_start_rejected";
        }
        boolean playerOwnsSound = "accepted".equals(result) || "duplicate".equals(result);
        try {
            // The default visual channel is silent; it needs no group-level alert suppression.
            // A user-selected visual sound owns audio itself and never runs the separate player.
            publisher.post(AlarmChannelPolicy.usesVisualChannel(result));
        } catch (RuntimeException failedNotification) {
            // Never leave an unaccompanied alarm playing when posting its notification failed.
            if (playerOwnsSound) {
                try { player.abort(key); }
                catch (RuntimeException ignored) { /* Keep the original posting failure. */ }
            }
            throw failedNotification;
        }
        return result;
    }

    static String cancellationKey(String key) {
        return key.startsWith("school_alarm_")
                ? "school_alarm_cancel_" + key.substring("school_alarm_".length())
                : "cancel_" + key;
    }

    static long remainingMillis(long lifetimeMillis, long elapsedMillis) {
        if (lifetimeMillis <= 0 || elapsedMillis >= lifetimeMillis) return 0;
        return lifetimeMillis - Math.max(0, elapsedMillis);
    }
}
