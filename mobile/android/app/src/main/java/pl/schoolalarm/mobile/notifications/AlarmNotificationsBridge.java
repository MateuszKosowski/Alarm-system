package pl.schoolalarm.mobile.notifications;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;

/** Connects Flutter's setup screen to Android permission and notification APIs. */
public final class AlarmNotificationsBridge implements MethodChannel.MethodCallHandler {
    private static final String METHOD_CHANNEL = "pl.schoolalarm.mobile/alarm_notifications";
    private static final int NOTIFICATIONS_REQUEST = 4107;
    private static final String PERMISSION_REQUESTED = "notifications_permission_requested";

    private final Activity activity;
    private final AlarmNotificationService service;
    private final AndroidAlarmAudioTest audioTest;
    private final MethodChannel channel;
    private final SharedPreferences permissionPreferences;
    private MethodChannel.Result pendingPermissionResult;
    private boolean disposed;

    public AlarmNotificationsBridge(Activity activity, FlutterEngine flutterEngine) {
        this.activity = activity;
        service = new AlarmNotificationService(activity);
        audioTest = new AndroidAlarmAudioTest(activity, service);
        permissionPreferences = activity.getSharedPreferences(
                "notification_permissions", Context.MODE_PRIVATE);
        channel = new MethodChannel(flutterEngine.getDartExecutor().getBinaryMessenger(), METHOD_CHANNEL);
        channel.setMethodCallHandler(this);
    }

    @Override
    public void onMethodCall(MethodCall call, MethodChannel.Result result) {
        if (disposed || activity.isFinishing() || activity.isDestroyed()) {
            result.error("activity_unavailable", "Ekran aplikacji nie jest już dostępny.", null);
            return;
        }
        try {
            switch (call.method) {
                case "getStatus":
                    result.success(service.getStatus());
                    break;
                case "requestPermission":
                    requestPermission(result);
                    break;
                case "openPolicySettings":
                    openSettings(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                            new Intent(Settings.ACTION_SOUND_SETTINGS), new Intent(Settings.ACTION_SETTINGS));
                    result.success(null);
                    break;
                case "openDndExceptionSettings":
                    openDndExceptionSettings();
                    result.success(null);
                    break;
                case "openChannelSettings":
                    openChannelSettings();
                    result.success(null);
                    break;
                case "openAppNotificationSettings":
                    openAppNotificationSettings();
                    result.success(null);
                    break;
                case "openSoundSettings":
                    openSettings(new Intent(Settings.ACTION_SOUND_SETTINGS), new Intent(Settings.ACTION_SETTINGS));
                    result.success(null);
                    break;
                case "showTest":
                    audioTest.stop("notification_test_started", null);
                    result.success(service.showTest());
                    break;
                case "startAlarmAudioTest":
                    service.cancelTest();
                    result.success(audioTest.start());
                    break;
                case "getAlarmAudioTestStatus":
                    result.success(audioTest.getStatus());
                    break;
                case "getRemoteAlarmAudioStatus":
                    result.success(AlarmPlaybackService.getStatus(activity));
                    break;
                case "stopAlarmAudioTest":
                    Object expectedAttempt = call.argument("attemptId");
                    Integer attemptId = expectedAttempt instanceof Number
                            ? ((Number) expectedAttempt).intValue() : null;
                    Object requestedReason = call.argument("reason");
                    String stopReason = "screen_hidden".equals(requestedReason) || "restarted".equals(requestedReason)
                            ? (String) requestedReason : "user_stopped";
                    result.success(audioTest.stop(stopReason, attemptId));
                    break;
                case "stopTestVibration":
                    service.stopTestVibration();
                    result.success(null);
                    break;
                case "cancelTest":
                    service.cancelTest();
                    result.success(service.getStatus());
                    break;
                default:
                    result.notImplemented();
            }
        } catch (ActivityNotFoundException exception) {
            result.error("settings_unavailable", "Telefon nie udostępnia tego ekranu ustawień.", null);
        } catch (AlarmNotificationService.NotReadyException exception) {
            result.error("not_ready", "Włącz powiadomienia aplikacji i kanał alarmów przed próbą.",
                    exception.getStatus());
        } catch (SecurityException exception) {
            finishPermissionRequest(result);
            result.error("permission_denied", "System nie pozwolił wykonać tej operacji. Sprawdź uprawnienia.", null);
        } catch (RuntimeException exception) {
            finishPermissionRequest(result);
            result.error("platform_error", "Nie udało się odczytać lub zmienić ustawień powiadomień.", null);
        }
    }

    private void requestPermission(MethodChannel.Result result) {
        if (pendingPermissionResult != null) {
            result.error("request_in_progress", "System już pyta o uprawnienie do powiadomień.", null);
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            result.success(service.getStatus());
            return;
        }
        boolean runtimeGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        if (runtimeGranted) {
            if (!service.notificationsEnabled()) {
                openAppNotificationSettings();
            }
            result.success(service.getStatus());
            return;
        }

        boolean wasRequested = permissionPreferences.getBoolean(PERMISSION_REQUESTED, false);
        boolean mayExplain = activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS);
        if (wasRequested && !mayExplain) {
            openAppNotificationSettings();
            result.success(service.getStatus());
            return;
        }

        pendingPermissionResult = result;
        permissionPreferences.edit().putBoolean(PERMISSION_REQUESTED, true).apply();
        activity.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS_REQUEST);
    }

    public void onRequestPermissionsResult(int requestCode) {
        if (requestCode != NOTIFICATIONS_REQUEST || pendingPermissionResult == null || disposed) {
            return;
        }
        MethodChannel.Result result = pendingPermissionResult;
        pendingPermissionResult = null;
        try {
            result.success(service.getStatus());
        } catch (RuntimeException exception) {
            result.error("platform_error", "Nie udało się odczytać uprawnień po zamknięciu pytania systemowego.", null);
        }
    }

    private void openChannelSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && service.channelExists()) {
            openSettings(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, AlarmNotificationService.CHANNEL_ID),
                    appNotificationSettingsIntent(), appDetailsIntent(), new Intent(Settings.ACTION_SETTINGS));
        } else {
            openAppNotificationSettings();
        }
    }

    private void openAppNotificationSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            openSettings(appNotificationSettingsIntent(), appDetailsIntent(), new Intent(Settings.ACTION_SETTINGS));
        } else {
            openSettings(appDetailsIntent(), new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void openDndExceptionSettings() {
        // Ask Android for its own exception editor; OEMs can place it in different menus.
        openSettings(new Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS),
                new Intent(Settings.ACTION_SOUND_SETTINGS), new Intent(Settings.ACTION_SETTINGS));
    }

    private void openSettings(Intent... choices) {
        for (Intent choice : choices) {
            try {
                activity.startActivity(choice);
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // OEMs may remove or protect a public settings entry point; try the next one.
            }
        }
        throw new ActivityNotFoundException("No accessible settings activity.");
    }

    private Intent appNotificationSettingsIntent() {
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
    }

    private Intent appDetailsIntent() {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.getPackageName(), null));
    }

    private void finishPermissionRequest(MethodChannel.Result result) {
        if (pendingPermissionResult == result) {
            pendingPermissionResult = null;
        }
    }

    public void dispose() {
        disposed = true;
        audioTest.dispose();
        channel.setMethodCallHandler(null);
        service.stopTestVibration();
        if (pendingPermissionResult != null) {
            MethodChannel.Result result = pendingPermissionResult;
            pendingPermissionResult = null;
            result.error("activity_unavailable", "Ekran aplikacji został zamknięty podczas pytania o uprawnienia.", null);
        }
    }

    public void onStop() {
        audioTest.onStop();
    }

    public void onResume() {
        audioTest.onResume();
    }
}
