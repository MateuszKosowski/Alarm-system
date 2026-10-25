package pl.schoolalarm.mobile.notifications;

/** Pure channel migration/routing choices; channel edits themselves stay under Android's control. */
final class AlarmChannelPolicy {
    private AlarmChannelPolicy() { }

    static int initialVisualImportance(int soundImportance) {
        return Math.max(0, Math.min(4, soundImportance));
    }

    static int effectiveImportance(int soundImportance, int visualImportance) {
        return Math.min(soundImportance, visualImportance);
    }

    static String audioOwner(boolean soundConsent, boolean vibrationConsent,
                             boolean visualHasSound, boolean visualHasVibration) {
        // The visual channel must not restore a vibration the source channel disabled.
        // The legacy channel owns the entire cue in this conflict, avoiding a second sound.
        if (visualVibrationBlocked(vibrationConsent, visualHasVibration)) {
            return soundConsent ? "channel" : "blocked";
        }
        if (!visualHasSound) return "player";
        return soundConsent ? "channel" : "blocked";
    }

    static boolean visualVibrationBlocked(boolean vibrationConsent, boolean visualHasVibration) {
        return !vibrationConsent && visualHasVibration;
    }

    static String channelOwnedResult(boolean suppressPeek, boolean vibrationConsent,
                                     boolean visualHasVibration) {
        return suppressPeek || visualVibrationBlocked(vibrationConsent, visualHasVibration)
                ? "legacy_channel_owned" : "channel_owned";
    }

    static boolean suppressVisualPeek(int soundImportance, int visualImportance) {
        return soundImportance < 4 && visualImportance >= 4;
    }

    static boolean usesVisualChannel(String result) {
        return "accepted".equals(result) || "duplicate".equals(result)
                || "channel_owned".equals(result) || "expired".equals(result)
                || "another_alarm_active".equals(result);
    }

    static boolean manualHaptics(String result, boolean visualHasVibration) {
        return usesVisualChannel(result) && !"expired".equals(result)
                && !"another_alarm_active".equals(result) && !visualHasVibration;
    }
}
