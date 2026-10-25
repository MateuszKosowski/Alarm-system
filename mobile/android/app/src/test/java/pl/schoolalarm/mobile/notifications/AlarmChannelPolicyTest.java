package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.*;

import org.junit.Test;

public final class AlarmChannelPolicyTest {
    @Test
    public void migrationKeepsBlockedLowAndDefaultImportanceInsteadOfGrantingNewHighAlerts() {
        for (int importance : new int[]{0, 1, 2, 3, 4}) {
            assertEquals(importance, AlarmChannelPolicy.initialVisualImportance(importance));
        }
        assertEquals(4, AlarmChannelPolicy.initialVisualImportance(5));
    }

    @Test
    public void eitherChannelCanRestrictPlaybackAfterMigration() {
        assertEquals(0, AlarmChannelPolicy.effectiveImportance(4, 0));
        assertEquals(0, AlarmChannelPolicy.effectiveImportance(0, 4));
        assertEquals(2, AlarmChannelPolicy.effectiveImportance(4, 2));
        assertEquals(2, AlarmChannelPolicy.effectiveImportance(2, 4));
        assertEquals(3, AlarmChannelPolicy.effectiveImportance(4, 3));
        assertEquals(4, AlarmChannelPolicy.effectiveImportance(4, 4));
    }

    @Test
    public void normalHighSilentVisualChannelDoesNotNeedGroupPeekSuppression() {
        assertFalse(AlarmChannelPolicy.suppressVisualPeek(4, 4));
        assertTrue(AlarmChannelPolicy.usesVisualChannel("accepted"));
        assertTrue(AlarmChannelPolicy.manualHaptics("accepted", false));
    }

    @Test
    public void laterSourceDowngradeCannotCreateAHighBannerThroughTheNewChannel() {
        assertTrue(AlarmChannelPolicy.suppressVisualPeek(3, 4));
        assertTrue(AlarmChannelPolicy.suppressVisualPeek(2, 4));
        assertFalse(AlarmChannelPolicy.suppressVisualPeek(4, 3));
        assertFalse(AlarmChannelPolicy.suppressVisualPeek(3, 3));
    }

    @Test
    public void userChosenVisualSoundHasOneOwnerAndNeverOverridesOldSoundRefusal() {
        assertEquals("player", AlarmChannelPolicy.audioOwner(true, true, false, false));
        assertEquals("player", AlarmChannelPolicy.audioOwner(false, true, false, false));
        assertEquals("channel", AlarmChannelPolicy.audioOwner(true, true, true, false));
        assertEquals("blocked", AlarmChannelPolicy.audioOwner(false, true, true, false));
        assertTrue(AlarmChannelPolicy.usesVisualChannel("channel_owned"));
        assertFalse(AlarmChannelPolicy.usesVisualChannel("visual_sound_blocked"));
        assertFalse(AlarmChannelPolicy.usesVisualChannel("legacy_channel_owned"));
    }

    @Test
    public void userChosenVisualVibrationCannotOverrideSourceRefusalOrDuplicateItsSound() {
        for (boolean visualHasSound : new boolean[]{false, true}) {
            assertEquals("channel", AlarmChannelPolicy.audioOwner(true, false, visualHasSound, true));
            String route = AlarmChannelPolicy.channelOwnedResult(false, false, true);
            assertEquals("legacy_channel_owned", route);
            assertFalse(AlarmChannelPolicy.usesVisualChannel(route));
            assertFalse(AlarmChannelPolicy.manualHaptics(route, true));
            assertEquals("blocked", AlarmChannelPolicy.audioOwner(false, false, visualHasSound, true));
        }
        assertEquals("player", AlarmChannelPolicy.audioOwner(true, true, false, true));
        assertEquals("player", AlarmChannelPolicy.audioOwner(true, false, false, false));
        assertEquals("channel_owned", AlarmChannelPolicy.channelOwnedResult(false, true, true));
        assertEquals("legacy_channel_owned", AlarmChannelPolicy.channelOwnedResult(true, true, true));
    }

    @Test
    public void channelVibrationAndLegacyFallbackDoNotGetASecondManualEffect() {
        assertFalse(AlarmChannelPolicy.manualHaptics("accepted", true));
        assertFalse(AlarmChannelPolicy.manualHaptics("channel_owned", true));
        assertTrue(AlarmChannelPolicy.manualHaptics("channel_owned", false));
        assertFalse(AlarmChannelPolicy.manualHaptics("foreground_start_rejected", false));
        assertFalse(AlarmChannelPolicy.manualHaptics("another_alarm_active", false));
        assertFalse(AlarmChannelPolicy.manualHaptics("expired", false));
    }
}
