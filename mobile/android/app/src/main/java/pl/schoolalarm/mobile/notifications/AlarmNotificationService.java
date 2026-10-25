package pl.schoolalarm.mobile.notifications;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.os.Vibrator;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import pl.schoolalarm.mobile.MainActivity;
import pl.schoolalarm.mobile.R;

/** Preserves the user's channel while all alarm cues use the same finite sound engine. */
public final class AlarmNotificationService {
    public static final String CHANNEL_ID = "school_alarms_v2";
    public static final String VISUAL_CHANNEL_ID = "school_alarm_visual_v1";
    public static final String ACTION_OPEN_TEST = "pl.schoolalarm.mobile.OPEN_ALARM_TEST";
    static final String ACTION_DISMISS_TEST = "pl.schoolalarm.mobile.DISMISS_ALARM_TEST";
    static final String EXTRA_LOCAL_TEST_KEY = "localTestKey";
    private static final int TEST_NOTIFICATION_ID = 9107;
    private static final String TEST_TAG = "local_alarm_test";
    private static final int PUSH_TEST_NOTIFICATION_ID = 9_109;
    private static final String PUSH_TEST_TAG = "remote_alarm_test";
    private static final Object REMOTE_HAPTICS_LOCK = new Object();
    private static String remoteHapticsKey;
    private static boolean hapticsAreRemote;
    private static String localTestKey;
    // A new channel version is necessary: Android does not update an existing channel's pattern.
    // The finite channel effect also matches remote haptics if Android schedules it later.
    private static final long[] VIBRATION_PATTERN = {0, 1_400, 250, 1_400, 250, 1_400};

    private final Context context;
    private final NotificationManager manager;
    private final AudioManager audio;

    public AlarmNotificationService(Context context) {
        this.context = context.getApplicationContext();
        manager = this.context.getSystemService(NotificationManager.class);
        audio = this.context.getSystemService(AudioManager.class);
    }

    public Map<String, Object> getStatus() {
        Map<String, Object> status = emptyStatus();
        List<String> readErrors = new ArrayList<>();
        status.put("readErrors", readErrors);
        status.put("manufacturer", Build.MANUFACTURER);
        status.put("model", Build.MODEL);
        status.put("androidVersion", Build.VERSION.RELEASE);
        status.put("sdkInt", Build.VERSION.SDK_INT);
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            status.put("appVersion", info.versionName);
            status.put("appBuild", Long.toString(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode() : info.versionCode));
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            addReadError(readErrors, "deviceInfo");
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return status;
        }
        status.put("supported", true);
        status.put("dndReason", "policy_unavailable");
        status.put("notificationsEnabled", read(readErrors, "notificationsEnabled", this::notificationsEnabled));
        if (manager != null) {
            status.put("policyAccessGranted", read(readErrors, "policyAccessGranted",
                    manager::isNotificationPolicyAccessGranted));
            NotificationChannel alarmChannel = read(readErrors, "channel", () -> {
                NotificationChannel existing = manager.getNotificationChannel(CHANNEL_ID);
                // Creating a channel does not require notification policy access.
                return existing == null ? createChannel() : existing;
            });
            if (alarmChannel != null) {
                try {
                    // OEMs can apply app-wide sound/vibration switches to these returned values.
                    // Keep the effective public API state; persisted channel defaults may differ.
                    AudioAttributes attributes = alarmChannel.getAudioAttributes();
                    NotificationChannel visualChannel = visualChannel(alarmChannel);
                    status.put("soundChannelImportance", alarmChannel.getImportance());
                    status.put("legacyChannelBypassesDnd", alarmChannel.canBypassDnd());
                    status.put("channelCreated", visualChannel != null);
                    status.put("channelImportance", visualChannel == null ? null
                            : AlarmChannelPolicy.effectiveImportance(alarmChannel.getImportance(),
                                    visualChannel.getImportance()));
                    status.put("channelEnabled", alarmChannel.getImportance() != NotificationManager.IMPORTANCE_NONE
                            && visualChannel != null
                            && visualChannel.getImportance() != NotificationManager.IMPORTANCE_NONE);
                    if (visualChannel == null) {
                        addReadError(readErrors, "channel");
                    } else {
                        status.put("visualChannelCreated", true);
                        status.put("visualChannelEnabled", visualChannel.getImportance() != NotificationManager.IMPORTANCE_NONE);
                        status.put("visualChannelImportance", visualChannel.getImportance());
                        status.put("visualChannelSoundEnabled", visualChannel.getSound() != null);
                        status.put("visualChannelVibrationEnabled", visualChannel.shouldVibrate());
                        status.put("visualChannelBypassesDnd", visualChannel.canBypassDnd());
                        status.put("channelBypassesDnd", visualChannel.canBypassDnd());
                        status.put("notificationAudioOwner", AlarmChannelPolicy.audioOwner(
                                alarmChannel.getSound() != null, alarmChannel.shouldVibrate(),
                                visualChannel.getSound() != null, visualChannel.shouldVibrate()));
                    }
                    status.put("soundEnabled", alarmChannel.getSound() != null);
                    status.put("soundUsage", attributes == null ? null : attributes.getUsage());
                    status.put("soundContentType", attributes == null ? null : attributes.getContentType());
                    status.put("vibrationEnabled", alarmChannel.shouldVibrate());
                    captureAudioMapping(status, readErrors, attributes);
                } catch (RuntimeException unavailable) {
                    addReadError(readErrors, "channel");
                }
                // Fingerprinting is optional and must not invalidate a readable, enabled channel.
                status.put("channelConfigurationFingerprint", read(readErrors, "channelFingerprint",
                        () -> combinedConfigurationFingerprint(alarmChannel,
                                manager.getNotificationChannel(VISUAL_CHANNEL_ID))));
            } else {
                addReadError(readErrors, "channel");
            }
            Integer filter = read(readErrors, "dndPolicy", manager::getCurrentInterruptionFilter);
            if (filter != null) status.put("interruptionFilter", filter);
            Boolean alarmsAllowed = null;
            if (filter != null && filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                alarmsAllowed = read(readErrors, "dndPolicy", () -> {
                    // The consolidated active policy is readable independently of policy access on API 30+.
                    NotificationManager.Policy policy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? manager.getConsolidatedNotificationPolicy() : manager.getNotificationPolicy();
                    return policy == null ? null : (policy.priorityCategories
                            & NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS) != 0;
                });
            }
            AlarmSettingsState.DndAssessment dnd = AlarmSettingsState.assessDnd(
                    filter == null ? NotificationManager.INTERRUPTION_FILTER_UNKNOWN : filter,
                    Build.VERSION.SDK_INT, alarmsAllowed);
            status.put("dndAllowance", dnd.allowance);
            status.put("dndReason", dnd.reason);
            // Compatibility only: unknown must not be reported as a confirmed block.
            status.put("dndBlocksAlarm", "blocked".equals(dnd.allowance));
        } else {
            addReadError(readErrors, "notificationsEnabled");
            addReadError(readErrors, "policyAccessGranted");
            addReadError(readErrors, "channel");
            addReadError(readErrors, "dndPolicy");
        }
        status.put("hasVibrator", read(readErrors, "vibrator", () -> {
            Vibrator vibrator = context.getSystemService(Vibrator.class);
            return vibrator != null && vibrator.hasVibrator();
        }));
        if (audio != null) {
            status.put("alarmVolume", read(readErrors, "alarmVolume",
                    () -> audio.getStreamVolume(AudioManager.STREAM_ALARM)));
            status.put("alarmVolumeMax", read(readErrors, "alarmVolume",
                    () -> audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)));
            status.put("alarmStreamMuted", read(readErrors, "alarmStreamMuted",
                    () -> audio.isStreamMute(AudioManager.STREAM_ALARM)));
            Integer ringerMode = read(readErrors, "ringerMode", audio::getRingerMode);
            status.put("ringerMode", ringerMode);
            status.put("ringerSilent", ringerMode == null ? null : ringerMode == AudioManager.RINGER_MODE_SILENT);
        } else {
            addReadError(readErrors, "alarmVolume");
            addReadError(readErrors, "alarmStreamMuted");
            addReadError(readErrors, "ringerMode");
        }
        return status;
    }

    /** Public attributes suggest a volume stream; they do not prove the device's playback route. */
    private void captureAudioMapping(Map<String, Object> status, List<String> readErrors,
                                     AudioAttributes attributes) {
        if (attributes == null) return;
        try {
            int flags = attributes.getFlags();
            int stream = attributes.getVolumeControlStream();
            status.put("soundFlags", flags);
            // Default/unresolved sentinels (including -1) are not stream IDs to query.
            if (stream < 0) return;
            if (audio == null) {
                addReadError(readErrors, "audioMapping");
                return;
            }
            int volume = audio.getStreamVolume(stream);
            int maximum = audio.getStreamMaxVolume(stream);
            boolean muted = audio.isStreamMute(stream);
            // Publish a complete estimate only after all reads succeed.
            status.put("soundVolumeControlStreamEstimate", stream);
            status.put("soundStreamVolumeEstimate", volume);
            status.put("soundStreamVolumeMaxEstimate", maximum);
            status.put("soundStreamMutedEstimate", muted);
        } catch (RuntimeException unavailable) {
            addReadError(readErrors, "audioMapping");
        }
    }

    private static <T> T read(List<String> errors, String code, Supplier<T> operation) {
        try {
            return operation.get();
        } catch (RuntimeException unavailable) {
            addReadError(errors, code);
            return null;
        }
    }

    private static void addReadError(List<String> errors, String code) {
        if (!errors.contains(code)) errors.add(code);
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

    private String combinedConfigurationFingerprint(NotificationChannel sound,
                                                     NotificationChannel visual) {
        return Integer.toHexString(Objects.hash(configurationFingerprint(sound),
                visual == null ? null : configurationFingerprint(visual)));
    }

    public boolean notificationsEnabled() {
        return manager != null && manager.areNotificationsEnabled()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED);
    }

    public boolean channelExists() {
        try {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null
                    && manager.getNotificationChannel(CHANNEL_ID) != null;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public boolean visualChannelExists() {
        try {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null
                    && manager.getNotificationChannel(VISUAL_CHANNEL_ID) != null;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private NotificationChannel visualChannel(NotificationChannel soundChannel) {
        NotificationChannel existing = manager.getNotificationChannel(VISUAL_CHANNEL_ID);
        if (existing != null) return existing;
        NotificationChannel visual = new NotificationChannel(VISUAL_CHANNEL_ID,
                "Alarmy szkolne — na ekranie",
                AlarmChannelPolicy.initialVisualImportance(soundChannel.getImportance()));
        visual.setDescription("Wyświetlanie alarmów szkolnych i prób na ekranie telefonu.");
        visual.setSound(null, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        visual.enableVibration(false);
        visual.setLockscreenVisibility(soundChannel.getLockscreenVisibility());
        visual.setShowBadge(soundChannel.canShowBadge());
        try {
            if (soundChannel.canBypassDnd() && manager.isNotificationPolicyAccessGranted()) {
                visual.setBypassDnd(true);
            }
        } catch (RuntimeException unavailable) {
            // Optional DND inheritance must not make an otherwise readable channel unavailable.
        }
        try {
            manager.createNotificationChannel(visual);
        } catch (SecurityException accessChanged) {
            // Policy access may be revoked between the read and channel creation.
            visual.setBypassDnd(false);
            manager.createNotificationChannel(visual);
        }
        return manager.getNotificationChannel(VISUAL_CHANNEL_ID);
    }

    private NotificationChannel createChannel() {
        NotificationChannel alarmChannel = new NotificationChannel(CHANNEL_ID,
                "Alarmy szkolne", NotificationManager.IMPORTANCE_HIGH);
        alarmChannel.setDescription("Alarmy szkolne i lokalna próba dźwięku oraz wibracji.");
        // DND exceptions remain under the user's control in the system settings.
        // Never request a bypass or overwrite an existing channel during status reads.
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

    public Map<String, Object> showTest() {
        Map<String, Object> status = getStatus();
        if (!AlarmSettingsState.canRunTest(status)) {
            throw new NotReadyException(status);
        }
        stopTestVibration();
        String playbackKey = "local_test_" + UUID.randomUUID();
        synchronized (REMOTE_HAPTICS_LOCK) { localTestKey = playbackKey; }
        Intent launchApp = new Intent(context, MainActivity.class)
                .setAction(ACTION_OPEN_TEST)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(context, TEST_NOTIFICATION_ID,
                launchApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent deleteIntent = PendingIntent.getBroadcast(context, TEST_NOTIFICATION_ID,
                new Intent(context, AlarmTestDismissReceiver.class).setAction(ACTION_DISMISS_TEST)
                        .setData(Uri.parse("alarmsystem://dismiss-local-test/" + playbackKey))
                        .putExtra(EXTRA_LOCAL_TEST_KEY, playbackKey),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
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
                .setShowWhen(true);
        try {
            String playbackResult = postNotification(playbackKey, false, true,
                    AlarmPlaybackSession.TIMEOUT_MS, status, builder,
                    notification -> manager.notify(TEST_TAG, TEST_NOTIFICATION_ID, notification));
            if (manualHapticsAllowed(status, playbackResult)) playHaptics(playbackKey, false);
        } catch (RuntimeException exception) {
            cancelTest(playbackKey);
            throw exception;
        }
        return status;
    }

    /** Posts only a validated remote test. Visual delivery remains useful if sound is restricted. */
    public String showPushTest(String eventId, String message, long remainingMillis) {
        long enteredAt = SystemClock.elapsedRealtime();
        if (remainingMillis <= 0) return "expired";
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
        if (!AlarmSettingsState.canRunTest(status)) return "channel_disabled";
        boolean audible = AlarmSettingsState.audioReady(status);
        String playbackKey = "remote_test_" + eventId;
        String text = "Alarm testowy — " + message;
        PendingIntent contentIntent = PendingIntent.getActivity(context, PUSH_TEST_NOTIFICATION_ID,
                new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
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
                .setShowWhen(true);
        long remaining = RemoteAlarmAudioRouting.remainingMillis(remainingMillis,
                SystemClock.elapsedRealtime() - enteredAt);
        if (remaining <= 0) return "expired";
        String playbackResult = postNotification(playbackKey, false, false, remaining, status, builder,
                notification -> manager.notify(PUSH_TEST_TAG, PUSH_TEST_NOTIFICATION_ID, notification));
        // Respect the channel's vibration setting. The effect is finite even during deep sleep.
        if (manualHapticsAllowed(status, playbackResult)) {
            try {
                playHaptics(playbackKey, true);
            } catch (RuntimeException ignored) {
                // The notification has already been handed to Android; a haptics failure keeps it.
                audible = false;
            }
        }
        return audible ? "displayed" : "sound_blocked";
    }

    /** School alarms retain their channel preferences while using separately owned alarm audio. */
    public String showSchoolAlarm(String alarmId, String message, boolean cancelled, long remainingMillis) {
        long enteredAt = SystemClock.elapsedRealtime();
        String playbackKey = "school_alarm_" + alarmId;
        // A cancellation must also stop playback if notifications have since been disabled.
        if (cancelled) stopRemoteSignals(playbackKey);
        if (!cancelled && remainingMillis <= 0) {
            clearSchoolAlarm(alarmId);
            return "expired";
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || manager == null) return "failed";
        if (!notificationsEnabled()) return "notifications_disabled";
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        if (channel == null) channel = createChannel();
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return "channel_disabled";
        }
        Map<String, Object> settings = getStatus();
        if (!AlarmSettingsState.canRunTest(settings)) return "channel_disabled";
        boolean audible = AlarmSettingsState.audioReady(settings);
        PendingIntent open = PendingIntent.getActivity(context, alarmId.hashCode(),
                new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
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
                .setShowWhen(true);
        long remaining = RemoteAlarmAudioRouting.remainingMillis(remainingMillis,
                SystemClock.elapsedRealtime() - enteredAt);
        if (!cancelled && remaining <= 0) {
            clearSchoolAlarm(alarmId);
            return "expired";
        }
        String playbackResult = postNotification(playbackKey, cancelled, false,
                cancelled ? AlarmPlaybackSession.TIMEOUT_MS : remaining, settings, builder,
                notification -> manager.notify("school_alarm_" + alarmId, 0, notification));
        if (manualHapticsAllowed(settings, playbackResult)) {
            try { playHaptics(cancelled ? RemoteAlarmAudioRouting.cancellationKey(playbackKey)
                    : playbackKey, true); }
            catch (RuntimeException failure) { audible = false; }
        }
        return audible ? "displayed" : "sound_blocked";
    }

    public void clearSchoolAlarm(String alarmId) {
        stopRemoteSignals("school_alarm_" + alarmId);
        stopRemoteSignals("school_alarm_cancel_" + alarmId);
        if (manager != null) manager.cancel("school_alarm_" + alarmId, 0);
    }

    private interface NotificationPoster {
        void post(Notification notification);
    }

    private String postNotification(String key, boolean cancelled, boolean local, long remainingMillis,
                                        Map<String, Object> settings,
                                        Notification.Builder builder,
                                        NotificationPoster poster) {
        return RemoteAlarmAudioRouting.post(key, cancelled, new RemoteAlarmAudioRouting.Player() {
            @Override
            public String start(String eventKey) {
                String owner = (String) settings.get("notificationAudioOwner");
                if ("blocked".equals(owner)) return "visual_sound_blocked";
                if ("channel".equals(owner)) {
                    return AlarmChannelPolicy.channelOwnedResult(suppressVisualPeek(settings),
                            Boolean.TRUE.equals(settings.get("vibrationEnabled")),
                            Boolean.TRUE.equals(settings.get("visualChannelVibrationEnabled")));
                }
                return local ? AlarmPlaybackService.startLocal(context, eventKey)
                        : AlarmPlaybackService.start(context, eventKey, remainingMillis);
            }

            @Override
            public void stop(String eventKey) {
                AlarmPlaybackService.stop(context, eventKey);
            }

            @Override
            public void abort(String eventKey) {
                AlarmPlaybackService.abort(context, eventKey);
            }
        }, useVisualChannel -> {
            NotificationChannel sound = manager.getNotificationChannel(CHANNEL_ID);
            NotificationChannel visual = manager.getNotificationChannel(VISUAL_CHANNEL_ID);
            if (!notificationsEnabled() || sound == null || visual == null
                    || sound.getImportance() == NotificationManager.IMPORTANCE_NONE
                    || visual.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                // Never route around a channel the user disabled during a queued player start.
                throw new NotReadyException(getStatus());
            }
            builder.setChannelId(useVisualChannel ? VISUAL_CHANNEL_ID : CHANNEL_ID);
            if (useVisualChannel && suppressVisualPeek(settings)) {
                // Preserve a later user downgrade of the old channel instead of raising its alerts.
                // The normal HIGH visual route is ungrouped and can show a heads-up banner.
                builder.setGroup("owned_alarm_audio_" + key)
                        .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY);
            }
            poster.post(builder.build());
        });
    }

    private static boolean suppressVisualPeek(Map<String, Object> settings) {
        Object soundImportance = settings.get("soundChannelImportance");
        Object visualImportance = settings.get("visualChannelImportance");
        return soundImportance instanceof Number && visualImportance instanceof Number
                && AlarmChannelPolicy.suppressVisualPeek(((Number) soundImportance).intValue(),
                        ((Number) visualImportance).intValue());
    }

    private static boolean manualHapticsAllowed(Map<String, Object> settings, String result) {
        return AlarmSettingsState.vibrationAllowed(settings)
                && AlarmChannelPolicy.manualHaptics(result,
                        Boolean.TRUE.equals(settings.get("visualChannelVibrationEnabled"))
                                && !suppressVisualPeek(settings));
    }

    private void playHaptics(String key, boolean remote) {
        synchronized (REMOTE_HAPTICS_LOCK) {
            cancelHaptics(context);
            remoteHapticsKey = null;
            AndroidPushTestVibration.play(context);
            remoteHapticsKey = key;
            hapticsAreRemote = remote;
        }
    }

    private void stopRemoteSignals(String key) {
        try { AlarmPlaybackService.stop(context, key); }
        catch (RuntimeException ignored) { /* Retain the visual cancellation if service cleanup fails. */ }
        stopCueHaptics(context, key);
    }

    /** A null key stops the current remote cue; a specific key never stops a newer alarm's cue. */
    static void stopRemoteHaptics(Context context, String key) {
        synchronized (REMOTE_HAPTICS_LOCK) {
            if (remoteHapticsKey != null && hapticsAreRemote
                    && (key == null || key.equals(remoteHapticsKey))) {
                cancelHaptics(context);
                remoteHapticsKey = null;
            }
        }
    }

    static void stopCueHaptics(Context context, String key) {
        synchronized (REMOTE_HAPTICS_LOCK) {
            if (key != null && key.equals(remoteHapticsKey)) {
                cancelHaptics(context);
                remoteHapticsKey = null;
            }
        }
    }

    private static void cancelHaptics(Context context) {
        AndroidAlarmTestVibration.get(context).stop();
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        if (vibrator != null) vibrator.cancel();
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

    /** Stops only the current local sound and haptics, retaining its notification in the drawer. */
    public void stopTestVibration() {
        String key;
        synchronized (REMOTE_HAPTICS_LOCK) {
            key = localTestKey;
            localTestKey = null;
        }
        if (key == null) return;
        AlarmPlaybackService.stop(context, key);
        stopCueHaptics(context, key);
    }

    /** Explicit removal requested by the user, or cleanup after a failed test start. */
    public void cancelTest() {
        cancelTest(null, false);
    }

    /** A delayed dismissal from an older attempt must not stop its replacement. */
    void cancelTest(String expectedKey) {
        if (expectedKey == null) return;
        cancelTest(expectedKey, true);
    }

    private void cancelTest(String expectedKey, boolean scoped) {
        String key;
        synchronized (REMOTE_HAPTICS_LOCK) {
            if (scoped && !expectedKey.equals(localTestKey)) return;
            key = localTestKey;
            localTestKey = null;
            if (manager != null) manager.cancel(TEST_TAG, TEST_NOTIFICATION_ID);
        }
        if (key == null) return;
        AlarmPlaybackService.stop(context, key);
        stopCueHaptics(context, key);
    }

    private Map<String, Object> emptyStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("supported", false);
        status.put("notificationsEnabled", false);
        status.put("policyAccessGranted", false);
        status.put("channelCreated", false);
        status.put("channelEnabled", false);
        status.put("channelImportance", null);
        status.put("channelBypassesDnd", false);
        status.put("soundChannelImportance", null);
        status.put("legacyChannelBypassesDnd", null);
        status.put("visualChannelCreated", null);
        status.put("visualChannelEnabled", null);
        status.put("visualChannelImportance", null);
        status.put("visualChannelSoundEnabled", null);
        status.put("visualChannelVibrationEnabled", null);
        status.put("visualChannelBypassesDnd", null);
        status.put("notificationAudioOwner", null);
        status.put("soundEnabled", false);
        status.put("vibrationEnabled", false);
        status.put("hasVibrator", false);
        status.put("soundUsage", null);
        status.put("soundContentType", null);
        status.put("soundFlags", null);
        status.put("soundVolumeControlStreamEstimate", null);
        status.put("soundStreamVolumeEstimate", null);
        status.put("soundStreamVolumeMaxEstimate", null);
        status.put("soundStreamMutedEstimate", null);
        status.put("alarmVolume", null);
        status.put("alarmVolumeMax", null);
        status.put("alarmStreamMuted", null);
        status.put("interruptionFilter", NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        status.put("ringerSilent", null);
        status.put("ringerMode", null);
        status.put("dndBlocksAlarm", false);
        status.put("dndAllowance", "unknown");
        status.put("dndReason", "unsupported");
        status.put("channelConfigurationFingerprint", null);
        status.put("appVersion", null);
        status.put("appBuild", null);
        return status;
    }
}
