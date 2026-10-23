package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public final class AlarmSettingsStateTest {
    @Test
    public void currentFilterCanConfirmAlarmsWithoutNotificationPolicyAccess() {
        assertDnd(1, 36, null, "allowed", "dnd_off");
        assertDnd(4, 36, null, "allowed", "alarms_only");
        assertDnd(2, 36, true, "allowed", "alarms_allowed");
    }

    @Test
    public void knownPoliciesThatSuppressAlarmStreamAreBlocked() {
        assertDnd(3, 36, null, "blocked", "total_silence");
        assertDnd(2, 36, false, "blocked", "alarms_disallowed");
    }

    @Test
    public void missingPolicyAndUnrecognizedFiltersStayUnknown() {
        assertDnd(2, 36, null, "unknown", "policy_unavailable");
        assertDnd(0, 36, true, "unknown", "filter_unknown");
        assertDnd(99, 36, true, "unknown", "filter_unknown");
        assertDnd(2, 27, true, "unknown", "legacy_priority");
        assertDnd(1, 24, true, "unknown", "unsupported");
    }

    @Test
    public void notificationTrialDoesNotRequireAudioOrDndConfiguration() {
        Map<String, Object> status = notificationStatus();
        status.put("channelImportance", 2);
        status.put("soundEnabled", false);
        status.put("alarmVolume", 0);
        status.put("alarmStreamMuted", true);
        status.put("dndAllowance", "blocked");
        status.put("hasVibrator", false);
        status.put("policyAccessGranted", false);
        status.put("channelBypassesDnd", false);

        assertTrue(AlarmSettingsState.canRunTest(status));
        assertFalse(AlarmSettingsState.audioReady(status));
        assertFalse(AlarmSettingsState.vibrationAllowed(status));
    }

    @Test
    public void disabledOrUnreadableNotificationsCannotBeTested() {
        for (String required : List.of("supported", "notificationsEnabled", "channelCreated", "channelEnabled")) {
            Map<String, Object> status = notificationStatus();
            status.put(required, false);
            assertFalse(required, AlarmSettingsState.canRunTest(status));
        }
        for (String unavailable : List.of("notificationsEnabled", "channel")) {
            Map<String, Object> status = notificationStatus();
            status.put("readErrors", List.of(unavailable));
            assertFalse(unavailable, AlarmSettingsState.canRunTest(status));
        }
    }

    @Test
    public void unrelatedReadFailuresDoNotBlockNotificationTrial() {
        Map<String, Object> status = notificationStatus();
        status.put("readErrors", List.of("deviceInfo", "alarmVolume", "dndPolicy", "vibrator"));
        assertTrue(AlarmSettingsState.canRunTest(status));
    }

    @Test
    public void unavailableFingerprintDoesNotInvalidateReadableChannelOrAudioSettings() {
        Map<String, Object> status = audibleStatus();
        status.put("channelConfigurationFingerprint", null);
        status.put("readErrors", List.of("channelFingerprint"));
        assertTrue(AlarmSettingsState.canRunTest(status));
        assertTrue(AlarmSettingsState.audioReady(status));
    }

    @Test
    public void defaultImportanceAndAllowedAlarmCategoryCanBeReadyWithoutBypassOrVibrator() {
        Map<String, Object> status = audibleStatus();
        status.put("policyAccessGranted", false);
        status.put("channelBypassesDnd", false);
        status.put("vibrationEnabled", false);
        status.put("hasVibrator", false);
        assertTrue(AlarmSettingsState.audioReady(status));
    }

    @Test
    public void unknownMuteOrDndCannotBeReportedAsAudioReady() {
        Map<String, Object> status = audibleStatus();
        status.put("alarmStreamMuted", null);
        assertFalse(AlarmSettingsState.audioReady(status));
        status.put("alarmStreamMuted", false);
        status.put("dndAllowance", "unknown");
        assertFalse(AlarmSettingsState.audioReady(status));
    }

    @Test
    public void lowImportanceAndZeroVolumeCannotBeReportedAsAudioReady() {
        Map<String, Object> status = audibleStatus();
        status.put("channelImportance", 2);
        assertFalse(AlarmSettingsState.audioReady(status));
        status.put("channelImportance", 3);
        status.put("soundUsage", 5);
        assertTrue(AlarmSettingsState.audioReady(status));
        status.put("soundUsage", null);
        assertTrue(AlarmSettingsState.audioReady(status));
        status.put("alarmVolume", 0);
        assertFalse(AlarmSettingsState.audioReady(status));
    }

    @Test
    public void failedCriticalReadsCannotConfirmAlarmReadinessFromStaleValues() {
        for (String group : List.of("notificationsEnabled", "channel", "alarmVolume",
                "alarmStreamMuted", "dndPolicy")) {
            Map<String, Object> status = audibleStatus();
            status.put("readErrors", List.of(group));
            assertFalse(group, AlarmSettingsState.audioReady(status));
        }
    }

    @Test
    public void extraVibrationRespectsChannelHardwareAndCurrentDndPolicy() {
        Map<String, Object> status = audibleStatus();
        status.put("vibrationEnabled", true);
        status.put("hasVibrator", true);
        assertTrue(AlarmSettingsState.vibrationAllowed(status));
        for (String allowance : List.of("blocked", "unknown")) {
            status.put("dndAllowance", allowance);
            assertFalse(allowance, AlarmSettingsState.vibrationAllowed(status));
        }
        status.put("dndAllowance", "allowed");
        status.put("vibrationEnabled", false);
        assertFalse(AlarmSettingsState.vibrationAllowed(status));
        status.put("vibrationEnabled", true);
        status.put("hasVibrator", false);
        assertFalse(AlarmSettingsState.vibrationAllowed(status));
    }

    private static Map<String, Object> notificationStatus() {
        Map<String, Object> status = new HashMap<>();
        status.put("supported", true);
        status.put("notificationsEnabled", true);
        status.put("channelCreated", true);
        status.put("channelEnabled", true);
        status.put("readErrors", List.of());
        return status;
    }

    private static Map<String, Object> audibleStatus() {
        Map<String, Object> status = notificationStatus();
        status.put("channelImportance", 3);
        status.put("soundEnabled", true);
        status.put("soundUsage", 4);
        status.put("alarmVolume", 4);
        status.put("alarmVolumeMax", 7);
        status.put("alarmStreamMuted", false);
        status.put("dndAllowance", "allowed");
        return status;
    }

    private static void assertDnd(int filter, int sdkInt, Boolean alarmsAllowed, String allowance, String reason) {
        AlarmSettingsState.DndAssessment assessment = AlarmSettingsState.assessDnd(filter, sdkInt, alarmsAllowed);
        assertEquals(allowance, assessment.allowance);
        assertEquals(reason, assessment.reason);
    }
}
