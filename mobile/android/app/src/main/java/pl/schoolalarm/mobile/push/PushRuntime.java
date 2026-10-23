package pl.schoolalarm.mobile.push;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;

import java.util.LinkedHashMap;
import java.util.Map;

import me.pushy.sdk.Pushy;
import me.pushy.sdk.model.PushyDeviceCredentials;
import pl.schoolalarm.mobile.BuildConfig;
import pl.schoolalarm.mobile.notifications.AlarmNotificationService;
import pl.schoolalarm.mobile.notifications.AlarmPlaybackService;

/** Owns opt-in and installation metadata without storing the account's Pushy Secret API Key. */
public final class PushRuntime {
    private static final String PREFERENCES = "push_registration";
    private static final String ENABLED = "enabled";
    private static final String LAST_REGISTERED_AT = "last_registered_at";
    private static final String LAST_RECEIVED_AT = "last_received_at";
    private static final String LAST_POSTED_AT = "last_notification_posted_at";
    private static final String LAST_RESULT = "last_delivery_result";
    private static final String LAST_EVENT_ID = "last_received_event_id";
    private static final String HISTORY = "received_event_history";

    private PushRuntime() {
    }

    public static void configure(Context context) {
        // These are transport/security choices, not remotely supplied configuration.
        Pushy.toggleForegroundService(false, context);
        Pushy.toggleFCM(false, context);
        Pushy.togglePushPayloadLogging(false, context);
        Pushy.toggleStrictHostnameVerification(true, context);
        if (!isEnabled(context)) {
            Pushy.toggleNotifications(false, context);
        }
    }

    public static void restore(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || !isEnabled(context) || deviceToken(context) == null) {
            return;
        }
        try {
            startService(context);
        } catch (RuntimeException ignored) {
            // A background start may be prohibited. Opening the setup screen allows a user retry.
            // Do not silently revoke a user's opt-in or claim the service is running.
        }
    }

    /** Called on the bridge's serial executor. Registration performs network I/O. */
    public static Map<String, Object> connect(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            throw new SetupException("unsupported", "Ten system nie obsługuje odbiornika powiadomień.");
        }
        if (!new AlarmNotificationService(context).notificationsEnabled()) {
            throw new SetupException("notifications_disabled", "Najpierw włącz powiadomienia aplikacji.");
        }
        boolean previouslyEnabled = isEnabled(context);
        configure(context);
        if (!preferences(context).edit().putBoolean(ENABLED, true).commit()) {
            throw new SetupException("storage_failed", "Nie udało się zapisać ustawień odbiornika.");
        }
        try {
            startService(context);
            Pushy.toggleNotifications(true, context);
            String token = Pushy.register(context);
            if (token == null || token.trim().isEmpty() || !isEnabled(context)) {
                throw new IllegalStateException("The receiver could not be started.");
            }
            if (!preferences(context).edit().putLong(LAST_REGISTERED_AT,
                    System.currentTimeMillis()).commit()) {
                throw new IllegalStateException("Registration state could not be saved.");
            }
            PushEvents.changed();
            return getStatus(context);
        } catch (Exception ignored) {
            if (!previouslyEnabled) {
                synchronized (SchoolAlarmRuntime.class) {
                    SchoolAlarmRuntime.clearPushRegistration(context, null);
                    disable(context);
                }
            }
            throw new SetupException("registration_failed",
                    "Nie udało się połączyć z usługą powiadomień. Sprawdź internet i spróbuj ponownie.");
        }
    }

    /** Keeps SDK credentials private so a later explicit reconnect can reuse the installation. */
    public static Map<String, Object> disconnect(Context context) {
        synchronized (SchoolAlarmRuntime.class) {
            SchoolAlarmRuntime.clearPushRegistration(context, null);
            disable(context);
        }
        return getStatus(context);
    }

    /** Called only while the rejected membership is still protected by its generation lock. */
    static void disableForRevocation(Context context) {
        disable(context);
    }

    private static synchronized void disable(Context context) {
        if (!preferences(context).edit().putBoolean(ENABLED, false).commit()) {
            throw new SetupException("storage_failed", "Nie udało się zapisać wyłączenia odbiornika.");
        }
        AlarmPlaybackService.stopAll(context);
        Pushy.toggleNotifications(false, context);
        context.stopService(new Intent(context, PushConnectionService.class));
        PushEvents.changed();
    }

    public static Map<String, Object> getStatus(Context context) {
        SharedPreferences preferences = preferences(context);
        PowerManager power = context.getSystemService(PowerManager.class);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        String token = deviceToken(context);
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("supported", Build.VERSION.SDK_INT >= Build.VERSION_CODES.O);
        status.put("enabled", preferences.getBoolean(ENABLED, false));
        status.put("registered", token != null);
        status.put("deviceToken", token);
        status.put("connected", Pushy.isConnected());
        status.put("notificationsEnabled", notifications != null
                && new AlarmNotificationService(context).notificationsEnabled());
        status.put("batteryOptimizationIgnored", power != null
                && power.isIgnoringBatteryOptimizations(context.getPackageName()));
        status.put("foregroundServiceEnabled", PushConnectionService.isRunning());
        status.put("lastRegisteredAtMillis", nullableTimestamp(preferences, LAST_REGISTERED_AT));
        status.put("lastReceivedAtMillis", nullableTimestamp(preferences, LAST_RECEIVED_AT));
        status.put("lastNotificationPostedAtMillis", nullableTimestamp(preferences, LAST_POSTED_AT));
        status.put("lastDeliveryResult", preferences.getString(LAST_RESULT, null));
        status.put("lastReceivedEventId", preferences.getString(LAST_EVENT_ID, null));
        synchronized (SchoolAlarmRuntime.class) {
            status.put("schoolAlarmStatus", SchoolAlarmRuntime.stateJson(context));
            status.put("revokedDeviceId", SchoolAlarmRuntime.revokedDeviceId(context));
            status.put("revokedApiBaseUrl", SchoolAlarmRuntime.revokedApiBaseUrl(context));
            status.put("pushRegistrationProof", SchoolAlarmRuntime.pushRegistrationProof(context));
            status.put("lastStateChangeEventId", SchoolAlarmRuntime.lastStateChangeEventId(context));
        }
        return status;
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    static String deviceToken(Context context) {
        PushyDeviceCredentials credentials = Pushy.getDeviceCredentials(context);
        return credentials == null || credentials.token == null || credentials.token.trim().isEmpty()
                ? null : credentials.token;
    }

    static synchronized boolean claim(Context context, PushTestMessage message, long nowMillis) {
        if (!isEnabled(context)) {
            return false;
        }
        SharedPreferences preferences = preferences(context);
        long nowSeconds = nowMillis / 1_000;
        PushDeliveryHistory history = new PushDeliveryHistory(
                preferences.getString(HISTORY, ""), nowSeconds, BuildConfig.PUSH_TEST_HISTORY_LIMIT);
        if (!history.claim(message.eventId(), message.expiresAtSeconds(),
                nowSeconds, BuildConfig.PUSH_TEST_HISTORY_LIMIT)) {
            return false;
        }
        // Commit before signaling: process restarts cannot replay a just-received test.
        return preferences.edit().putString(HISTORY, history.serialize())
                .putString(LAST_EVENT_ID, message.eventId())
                .putLong(LAST_RECEIVED_AT, nowMillis).commit();
    }

    /** Shares the disable lock so a completed disconnect cannot race a new notification post. */
    static synchronized void performDelivery(Context context, PushTestMessage message, long nowMillis) {
        if (!claim(context, message, nowMillis)) {
            return;
        }
        try {
            String delivery = new AlarmNotificationService(context)
                    .showPushTest(message.eventId(), message.message(),
                            message.expiresAtSeconds() * 1_000L - nowMillis);
            boolean posted = "displayed".equals(delivery) || "sound_blocked".equals(delivery);
            recordDelivery(context, delivery, posted);
        } catch (RuntimeException ignored) {
            recordDelivery(context, "failed", false);
        }
    }

    static synchronized void recordDelivery(Context context, String result, boolean notificationPosted) {
        SharedPreferences.Editor editor = preferences(context).edit().putString(LAST_RESULT, result);
        if (notificationPosted) {
            editor.putLong(LAST_POSTED_AT, System.currentTimeMillis());
        }
        editor.commit();
        PushEvents.changed();
    }

    static synchronized void recordSchoolDelivery(Context context, String eventId, String result,
            boolean notificationPosted, long receivedAt) {
        preferences(context).edit().putString(LAST_EVENT_ID, eventId)
                .putLong(LAST_RECEIVED_AT, receivedAt).commit();
        recordDelivery(context, result, notificationPosted);
    }

    private static Long nullableTimestamp(SharedPreferences preferences, String key) {
        long timestamp = preferences.getLong(key, 0);
        return timestamp > 0 ? timestamp : null;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static void startService(Context context) {
        context.startForegroundService(new Intent(context, PushConnectionService.class));
    }

    public static final class SetupException extends RuntimeException {
        private final String code;

        SetupException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
