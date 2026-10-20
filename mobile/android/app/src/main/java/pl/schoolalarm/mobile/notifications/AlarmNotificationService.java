package pl.schoolalarm.mobile.notifications;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Vibrator;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import pl.schoolalarm.mobile.MainActivity;
import pl.schoolalarm.mobile.R;

/** Uses one system channel for finite, explicitly requested local alarm tests. */
public final class AlarmNotificationService {
    public static final String CHANNEL_ID = "school_alarms_v2";
    public static final String ACTION_OPEN_TEST = "pl.schoolalarm.mobile.OPEN_ALARM_TEST";
    static final String ACTION_DISMISS_TEST = "pl.schoolalarm.mobile.DISMISS_ALARM_TEST";
    private static final int TEST_NOTIFICATION_ID = 9107;
    private static final String TEST_TAG = "local_alarm_test";
    private static final int PUSH_TEST_NOTIFICATION_ID = 9_109;
    private static final String PUSH_TEST_TAG = "remote_alarm_test";
    // A new channel version is necessary: Android does not update an existing channel's pattern.
    // The finite channel effect also matches remote haptics if Android schedules it later.
    private static final long[] VIBRATION_PATTERN = {0, 1_400, 250, 1_400, 250, 1_400};

    private final Context context;
    private final NotificationManager manager;
    private final AudioManager audio;
    private final AlarmTestVibration testVibration;

    public AlarmNotificationService(Context context) {
        this.context = context.getApplicationContext();
        manager = this.context.getSystemService(NotificationManager.class);
        audio = this.context.getSystemService(AudioManager.class);
        testVibration = AndroidAlarmTestVibration.get(this.context);
    }

    public Map<String, Object> getStatus() {
        Map<String, Object> status = emptyStatus();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || manager == null || audio == null) {
            return status;
        }
        boolean policyAccess = manager.isNotificationPolicyAccessGranted();
        NotificationChannel alarmChannel = manager.getNotificationChannel(CHANNEL_ID);
        if (policyAccess && alarmChannel == null) {
            alarmChannel = createChannel();
        }

        boolean soundEnabled = alarmChannel != null && alarmChannel.getSound() != null
                && alarmChannel.getAudioAttributes() != null
                && alarmChannel.getAudioAttributes().getUsage() == AudioAttributes.USAGE_ALARM;
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        int interruptionFilter = manager.getCurrentInterruptionFilter();

        status.put("supported", true);
        status.put("notificationsEnabled", notificationsEnabled());
        status.put("policyAccessGranted", policyAccess);
        status.put("channelCreated", alarmChannel != null);
        status.put("channelEnabled", alarmChannel != null
                && alarmChannel.getImportance() >= NotificationManager.IMPORTANCE_HIGH);
        status.put("channelBypassesDnd", alarmChannel != null && alarmChannel.canBypassDnd());
        status.put("soundEnabled", soundEnabled);
        status.put("vibrationEnabled", alarmChannel != null && alarmChannel.shouldVibrate());
        status.put("hasVibrator", vibrator != null && vibrator.hasVibrator());
        status.put("alarmVolume", audio.getStreamVolume(AudioManager.STREAM_ALARM));
        status.put("alarmVolumeMax", audio.getStreamMaxVolume(AudioManager.STREAM_ALARM));
        status.put("interruptionFilter", interruptionFilter);
        status.put("ringerSilent", audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT);
        status.put("dndBlocksAlarm", dndBlocksAlarm(interruptionFilter, alarmChannel));
        status.put("channelConfigurationFingerprint",
                alarmChannel == null ? null : configurationFingerprint(alarmChannel));
        return status;
    }

    private String configurationFingerprint(NotificationChannel alarmChannel) {
        AudioAttributes attributes = alarmChannel.getAudioAttributes();
        int effectHash = Build.VERSION.SDK_INT >= 35
                ? Objects.hashCode(alarmChannel.getVibrationEffect()) : 0;
        return Integer.toHexString(Objects.hash(
                alarmChannel.getImportance(),
                alarmChannel.getSound() == null ? null : alarmChannel.getSound().toString(),
                attributes == null ? null : attributes.getUsage(),
                attributes == null ? null : attributes.getContentType(),
                attributes == null ? null : attributes.getFlags(),
                alarmChannel.shouldVibrate(),
                Arrays.hashCode(alarmChannel.getVibrationPattern()),
                effectHash,
                alarmChannel.canBypassDnd()));
    }

    public boolean notificationsEnabled() {
        return manager != null && manager.areNotificationsEnabled()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED);
    }

    public boolean channelExists() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null
                && manager.getNotificationChannel(CHANNEL_ID) != null;
    }

    private NotificationChannel createChannel() {
        NotificationChannel alarmChannel = new NotificationChannel(CHANNEL_ID,
                "Alarmy szkolne", NotificationManager.IMPORTANCE_HIGH);
        alarmChannel.setDescription("Alarmy szkolne i lokalna próba dźwięku oraz wibracji.");
        // The user enables the DND exception in this channel's system settings.
        // Never request it during status reads or overwrite an existing channel.
        alarmChannel.setBypassDnd(false);
        alarmChannel.setSound(Uri.parse("android.resource://" + context.getPackageName()
                        + "/raw/school_alarm_test"),
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        alarmChannel.enableVibration(true);
        alarmChannel.setVibrationPattern(VIBRATION_PATTERN);
        alarmChannel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(alarmChannel);
        return manager.getNotificationChannel(CHANNEL_ID);
    }

    private boolean dndBlocksAlarm(int interruptionFilter, NotificationChannel alarmChannel) {
        if (interruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
                || interruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
            return false;
        }
        if (interruptionFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY
                || !manager.isNotificationPolicyAccessGranted()) {
            return true;
        }

        NotificationManager.Policy policy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? manager.getConsolidatedNotificationPolicy() : manager.getNotificationPolicy();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Channel bypass does not prove the alarm audio stream is permitted by the active mode.
            return (policy.priorityCategories & NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS) == 0;
        }
        return alarmChannel == null || !alarmChannel.canBypassDnd();
    }

    private boolean isReady(Map<String, Object> status) {
        return Boolean.TRUE.equals(status.get("supported"))
                && Boolean.TRUE.equals(status.get("notificationsEnabled"))
                && Boolean.TRUE.equals(status.get("policyAccessGranted"))
                && Boolean.TRUE.equals(status.get("channelCreated"))
                && Boolean.TRUE.equals(status.get("channelEnabled"))
                && Boolean.TRUE.equals(status.get("channelBypassesDnd"))
                && Boolean.TRUE.equals(status.get("soundEnabled"))
                && Boolean.TRUE.equals(status.get("vibrationEnabled"))
                && Boolean.TRUE.equals(status.get("hasVibrator"))
                && ((Number) status.get("alarmVolume")).intValue() > 0
                && ((Number) status.get("alarmVolumeMax")).intValue() > 0
                && !Boolean.TRUE.equals(status.get("dndBlocksAlarm"));
    }

    public Map<String, Object> showTest() {
        Map<String, Object> status = getStatus();
        if (!isReady(status)) {
            throw new NotReadyException(status);
        }
        Intent launchApp = new Intent(context, MainActivity.class)
                .setAction(ACTION_OPEN_TEST)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(context, TEST_NOTIFICATION_ID,
                launchApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent deleteIntent = PendingIntent.getBroadcast(context, TEST_NOTIFICATION_ID,
                new Intent(context, AlarmTestDismissReceiver.class).setAction(ACTION_DISMISS_TEST),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_alarm_notification)
                .setContentTitle("TEST — AlarmSystem")
                .setContentText("Alarm testowy — to tylko próba.")
                .setStyle(new Notification.BigTextStyle().bigText("Alarm testowy — to tylko próba."))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(contentIntent)
                .setDeleteIntent(deleteIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .build();
        // Sound remains owned by the existing channel; only the local vibration test repeats.
        try {
            manager.notify(TEST_TAG, TEST_NOTIFICATION_ID, notification);
            testVibration.start();
        } catch (RuntimeException exception) {
            cancelTest();
            throw exception;
        }
        return status;
    }

    /** Posts only a validated remote test. Visual delivery remains useful if sound is restricted. */
    public String showPushTest(String message) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || manager == null) {
            return "failed";
        }
        if (!notificationsEnabled()) {
            return "notifications_disabled";
        }
        NotificationChannel alarmChannel = manager.getNotificationChannel(CHANNEL_ID);
        if (alarmChannel == null) {
            alarmChannel = createChannel();
        }
        if (alarmChannel == null || alarmChannel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return "channel_disabled";
        }
        Map<String, Object> status = getStatus();
        boolean audible = Boolean.TRUE.equals(status.get("soundEnabled"))
                && alarmChannel.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT
                && ((Number) status.get("alarmVolume")).intValue() > 0
                && !Boolean.TRUE.equals(status.get("dndBlocksAlarm"));
        String text = "Alarm testowy — " + message;
        PendingIntent contentIntent = PendingIntent.getActivity(context, PUSH_TEST_NOTIFICATION_ID,
                new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_alarm_notification)
                .setContentTitle("TEST — AlarmSystem")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .build();
        manager.notify(PUSH_TEST_TAG, PUSH_TEST_NOTIFICATION_ID, notification);
        // Respect the channel's vibration setting. The effect is finite even during deep sleep.
        if (alarmChannel.shouldVibrate()
                && alarmChannel.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT
                && !Boolean.TRUE.equals(status.get("dndBlocksAlarm"))) {
            try {
                testVibration.stop();
                AndroidPushTestVibration.play(context);
            } catch (RuntimeException ignored) {
                // The notification has already been handed to Android; a haptics failure keeps it.
                audible = false;
            }
        }
        return audible ? "displayed" : "sound_blocked";
    }

    /** The same system-controlled alarm channel is used for school-wide test state changes. */
    public String showSchoolAlarm(String alarmId, String message, boolean cancelled, long remainingMillis) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || manager == null) return "failed";
        if (!notificationsEnabled()) return "notifications_disabled";
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        if (channel == null) channel = createChannel();
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return "channel_disabled";
        }
        Map<String, Object> settings = getStatus();
        boolean audible = Boolean.TRUE.equals(settings.get("soundEnabled"))
                && ((Number) settings.get("alarmVolume")).intValue() > 0
                && !Boolean.TRUE.equals(settings.get("dndBlocksAlarm"));
        PendingIntent open = PendingIntent.getActivity(context, alarmId.hashCode(),
                new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_alarm_notification)
                .setContentTitle(cancelled ? "Alarm testowy odwołany" : "ALARM TESTOWY — AlarmSystem")
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setTimeoutAfter(cancelled ? 0 : Math.max(1, remainingMillis))
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .build();
        manager.notify("school_alarm_" + alarmId, 0, notification);
        if (!cancelled && channel.shouldVibrate()
                && !Boolean.TRUE.equals(settings.get("dndBlocksAlarm"))) {
            try { AndroidPushTestVibration.play(context); }
            catch (RuntimeException failure) { audible = false; }
        } else if (cancelled) {
            testVibration.stop();
        }
        return audible ? "displayed" : "sound_blocked";
    }

    public void clearSchoolAlarm(String alarmId) {
        if (manager != null) manager.cancel("school_alarm_" + alarmId, 0);
    }

    public static final class NotReadyException extends RuntimeException {
        private final Map<String, Object> status;

        private NotReadyException(Map<String, Object> status) {
            super("Alarm channel is not ready.");
            this.status = status;
        }

        public Map<String, Object> getStatus() {
            return status;
        }
    }

    /** Stops the finite test cue while retaining the notification in Android's drawer. */
    public void stopTestVibration() {
        testVibration.stop();
    }

    /** Explicit removal requested by the user, or cleanup after a failed test start. */
    public void cancelTest() {
        try {
            stopTestVibration();
        } finally {
            if (manager != null) {
                manager.cancel(TEST_TAG, TEST_NOTIFICATION_ID);
            }
        }
    }

    private Map<String, Object> emptyStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("supported", false);
        status.put("notificationsEnabled", false);
        status.put("policyAccessGranted", false);
        status.put("channelCreated", false);
        status.put("channelEnabled", false);
        status.put("channelBypassesDnd", false);
        status.put("soundEnabled", false);
        status.put("vibrationEnabled", false);
        status.put("hasVibrator", false);
        status.put("alarmVolume", 0);
        status.put("alarmVolumeMax", 0);
        status.put("interruptionFilter", NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        status.put("ringerSilent", false);
        status.put("dndBlocksAlarm", true);
        status.put("channelConfigurationFingerprint", null);
        return status;
    }
}
