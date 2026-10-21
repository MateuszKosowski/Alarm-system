package pl.schoolalarm.mobile.session;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import pl.schoolalarm.mobile.push.SchoolAlarmRuntime;

/** The UI never writes credentials to ordinary Flutter preferences. */
public final class SessionBridge implements MethodChannel.MethodCallHandler {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Context context;
    private final MethodChannel channel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean disposed;

    public SessionBridge(Context context, FlutterEngine engine) {
        this.context = context.getApplicationContext();
        channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), "pl.schoolalarm.mobile/session");
        channel.setMethodCallHandler(this);
    }

    @Override
    public void onMethodCall(MethodCall call, MethodChannel.Result result) {
        IO.execute(() -> {
            try {
                Object value = null;
                switch (call.method) {
                    case "loadSession": value = SchoolAlarmRuntime.loadSession(context); break;
                    case "saveSession":
                        Object raw = call.argument("value");
                        if (!(raw instanceof String)) throw new IllegalArgumentException("Invalid session");
                        SchoolAlarmRuntime.saveSession(context, (String) raw);
                        break;
                    case "clearSession": SecureSessionStore.remove(context, "session"); break;
                    case "setMembership":
                        if (!(call.arguments instanceof Map)) throw new IllegalArgumentException("Invalid membership");
                        SchoolAlarmRuntime.setMembership(context, (Map<?, ?>) call.arguments);
                        break;
                    case "clearMembership": SchoolAlarmRuntime.clearMembership(context); break;
                    case "setPushRegistration":
                        if (!(call.arguments instanceof Map)) throw new IllegalArgumentException("Invalid push registration");
                        SchoolAlarmRuntime.setPushRegistration(context, (Map<?, ?>) call.arguments);
                        break;
                    case "clearPushRegistration":
                        Object expected = call.argument("requestId");
                        if (expected != null && !(expected instanceof String)) throw new IllegalArgumentException("Invalid push registration");
                        SchoolAlarmRuntime.clearPushRegistration(context, (String) expected);
                        break;
                    case "applyAlarmState":
                        Object alarm = call.argument("alarm");
                        if (!(alarm instanceof Map)) throw new IllegalArgumentException("Invalid alarm");
                        SchoolAlarmRuntime.applySnapshot(context, (Map<?, ?>) alarm, call.argument("source"));
                        break;
                    default:
                        main.post(() -> { if (!disposed) result.notImplemented(); });
                        return;
                }
                Object response = value;
                main.post(() -> { if (!disposed) result.success(response); });
            } catch (RuntimeException failure) {
                main.post(() -> {
                    if (!disposed) result.error("session_storage_failed",
                            "Nie udało się bezpiecznie odczytać lub zapisać danych aplikacji.", null);
                });
            }
        });
    }

    public void dispose() {
        disposed = true;
        channel.setMethodCallHandler(null);
    }
}
