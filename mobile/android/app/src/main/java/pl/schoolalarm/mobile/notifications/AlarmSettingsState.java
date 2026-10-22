package pl.schoolalarm.mobile.notifications;

import java.util.Map;

/** Pure decisions shared by local tests and remote notification diagnostics. */
final class AlarmSettingsState {
    private AlarmSettingsState() {
    }

    static final class DndAssessment {
        final String allowance;
        final String reason;

        DndAssessment(String allowance, String reason) {
            this.allowance = allowance;
            this.reason = reason;
        }
    }

    static DndAssessment assessDnd(int interruptionFilter, int sdkInt, Boolean priorityAlarmsAllowed) {
        if (sdkInt < 26) return new DndAssessment("unknown", "unsupported");
        // Public NotificationManager interruption filter values; no Android runtime is needed here.
        switch (interruptionFilter) {
            case 1:
                return new DndAssessment("allowed", "dnd_off");
            case 4:
                return new DndAssessment("allowed", "alarms_only");
            case 3:
                return new DndAssessment("blocked", "total_silence");
            case 2:
                if (sdkInt < 28) return new DndAssessment("unknown", "legacy_priority");
                if (priorityAlarmsAllowed == null) {
                    return new DndAssessment("unknown", "policy_unavailable");
                }
                return priorityAlarmsAllowed
                        ? new DndAssessment("allowed", "alarms_allowed")
                        : new DndAssessment("blocked", "alarms_disallowed");
            default:
                return new DndAssessment("unknown", "filter_unknown");
        }
    }

    static boolean canRunTest(Map<String, Object> status) {
        return known(status, "notificationsEnabled") && known(status, "channel")
                && Boolean.TRUE.equals(status.get("supported"))
                && Boolean.TRUE.equals(status.get("notificationsEnabled"))
                && Boolean.TRUE.equals(status.get("channelCreated"))
                && Boolean.TRUE.equals(status.get("channelEnabled"));
    }

    static boolean audioReady(Map<String, Object> status) {
        return canRunTest(status)
                && numberAtLeast(status.get("channelImportance"), 3)
                && Boolean.TRUE.equals(status.get("soundEnabled"))
                && Integer.valueOf(4).equals(status.get("soundUsage")) // AudioAttributes.USAGE_ALARM
                && numberAtLeast(status.get("alarmVolume"), 1)
                && numberAtLeast(status.get("alarmVolumeMax"), 1)
                && Boolean.FALSE.equals(status.get("alarmStreamMuted"))
                && "allowed".equals(status.get("dndAllowance"));
    }

    static boolean vibrationAllowed(Map<String, Object> status) {
        return canRunTest(status)
                && numberAtLeast(status.get("channelImportance"), 3)
                && Boolean.TRUE.equals(status.get("vibrationEnabled"))
                && Boolean.TRUE.equals(status.get("hasVibrator"))
                && "allowed".equals(status.get("dndAllowance"));
    }

    private static boolean numberAtLeast(Object value, int minimum) {
        return value instanceof Number && ((Number) value).intValue() >= minimum;
    }

    private static boolean known(Map<String, Object> status, String group) {
        Object errors = status.get("readErrors");
        return !(errors instanceof Iterable<?>) || !contains((Iterable<?>) errors, group);
    }

    private static boolean contains(Iterable<?> values, String value) {
        for (Object item : values) {
            if (value.equals(item)) return true;
        }
        return false;
    }
}
