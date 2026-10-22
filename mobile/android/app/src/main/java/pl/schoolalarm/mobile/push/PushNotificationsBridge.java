package pl.schoolalarm.mobile.push;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;

/** Exposes registration controls without exposing SDK authentication credentials or account secrets. */
public final class PushNotificationsBridge implements MethodChannel.MethodCallHandler {
    private static final String CHANNEL = "pl.schoolalarm.mobile/push_notifications";
    private static final ExecutorService OPERATIONS = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private final Context context;
    private final MethodChannel channel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean disposed;

    public PushNotificationsBridge(Activity activity, FlutterEngine engine) {
        this.activity = activity;
        context = activity.getApplicationContext();
        channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), CHANNEL);
        channel.setMethodCallHandler(this);
    }

    @Override
    public void onMethodCall(MethodCall call, MethodChannel.Result result) {
        if (disposed || activity.isFinishing() || activity.isDestroyed()) {
            result.error("activity_unavailable", "Ekran aplikacji nie jest już dostępny.", null);
            return;
        }
        switch (call.method) {
            case "getStatus":
                try {
                    result.success(PushRuntime.getStatus(context));
                } catch (RuntimeException ignored) {
                    result.error("status_failed", "Nie udało się odczytać stanu odbiornika.", null);
                }
                break;
            case "connect":
                runOperation(result, true);
                break;
            case "disconnect":
                runOperation(result, false);
                break;
            case "openBatterySettings":
                openBatterySettings(result);
                break;
            default:
                result.notImplemented();
        }
    }

    private void runOperation(MethodChannel.Result result, boolean connect) {
        OPERATIONS.execute(() -> {
            try {
                Map<String, Object> status = connect
                        ? PushRuntime.connect(context) : PushRuntime.disconnect(context);
                main.post(() -> {
                    if (!disposed) {
                        result.success(status);
                    }
                });
            } catch (PushRuntime.SetupException exception) {
                main.post(() -> {
                    if (!disposed) {
                        result.error(exception.code(), exception.getMessage(), null);
                    }
                });
            } catch (RuntimeException ignored) {
                main.post(() -> {
                    if (!disposed) {
                        result.error("operation_failed", "Nie udało się zmienić ustawień odbiornika.", null);
                    }
                });
            }
        });
    }

    private void openBatterySettings(MethodChannel.Result result) {
        Intent[] choices = {
                new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.fromParts("package", activity.getPackageName(), null)),
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", activity.getPackageName(), null)),
                new Intent(Settings.ACTION_SETTINGS)
        };
        for (Intent choice : choices) {
            try {
                activity.startActivity(choice);
                result.success(null);
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // Continue to a broader public settings screen on this device.
            }
        }
        result.error("settings_unavailable", "Telefon nie udostępnia ustawień pracy w tle.", null);
    }

    public void dispose() {
        disposed = true;
        channel.setMethodCallHandler(null);
        // Registration and the foreground service belong to the installation, not this Activity.
    }
}
