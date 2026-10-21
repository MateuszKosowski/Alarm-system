package pl.schoolalarm.mobile.push;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.EventChannel;

/** Foreground event subscription; it does not keep a socket, timer or network observer in background. */
public final class PushEventsBridge implements EventChannel.StreamHandler {
    private final EventChannel channel;
    private final ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable pushChanged = () -> emit("push_changed");
    private EventChannel.EventSink sink;
    private ConnectivityManager.NetworkCallback callback;
    private long generation;

    public PushEventsBridge(Context context, FlutterEngine engine) {
        connectivity = context.getApplicationContext().getSystemService(ConnectivityManager.class);
        channel = new EventChannel(engine.getDartExecutor().getBinaryMessenger(),
                "pl.schoolalarm.mobile/push_events");
        channel.setStreamHandler(this);
    }

    @Override
    public void onListen(Object arguments, EventChannel.EventSink events) {
        onCancel(null);
        sink = events;
        PushEvents.add(pushChanged);
        if (connectivity == null) return;
        long listening = generation;
        ValidatedNetworkState<Network> state = new ValidatedNetworkState<>();
        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                main.post(() -> {
                    if (generation == listening) state.available(network);
                });
            }

            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                boolean validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                main.post(() -> {
                    if (generation == listening) emit(state.capabilities(network, validated));
                });
            }

            @Override public void onLost(Network network) {
                main.post(() -> {
                    if (generation == listening) emit(state.lost(network));
                });
            }
        };
        try {
            // API 24 overload delivers the initial default-network capabilities as well as future changes.
            connectivity.registerDefaultNetworkCallback(callback);
            // A one-time local snapshot distinguishes subscription from an actual reconnection.
            Network initial = connectivity.getActiveNetwork();
            NetworkCapabilities capabilities = initial == null ? null : connectivity.getNetworkCapabilities(initial);
            if (initial != null && capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                state.available(initial);
                state.capabilities(initial, true);
                Map<String, Object> event = new LinkedHashMap<>();
                event.put("type", "network_available");
                event.put("initial", true);
                sink.success(event);
            }
        } catch (RuntimeException unavailable) {
            if (callback != null) {
                try { connectivity.unregisterNetworkCallback(callback); }
                catch (RuntimeException alreadyRemoved) { /* Registration itself can have failed. */ }
                callback = null;
            }
            // Startup/resume and explicit retry still reconcile when an OEM denies network observation.
        }
    }

    @Override
    public void onCancel(Object arguments) {
        generation++;
        sink = null;
        PushEvents.remove(pushChanged);
        if (connectivity != null && callback != null) {
            try { connectivity.unregisterNetworkCallback(callback); }
            catch (RuntimeException alreadyRemoved) { /* Activity and stream can finish together. */ }
        }
        callback = null;
    }

    private void emit(String type) {
        if (sink != null && type != null) sink.success(Collections.singletonMap("type", type));
    }

    public void dispose() {
        onCancel(null);
        channel.setStreamHandler(null);
    }
}
