package pl.schoolalarm.mobile.push;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

/** Process-local notifications; durable state remains in the encrypted runtime stores. */
final class PushEvents {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArraySet<Runnable> LISTENERS = new CopyOnWriteArraySet<>();
    private static final AtomicBoolean QUEUED = new AtomicBoolean();

    private PushEvents() { }

    static void add(Runnable listener) { LISTENERS.add(listener); }

    static void remove(Runnable listener) { LISTENERS.remove(listener); }

    static void changed() {
        if (LISTENERS.isEmpty() || !QUEUED.compareAndSet(false, true)) return;
        MAIN.post(() -> {
            QUEUED.set(false);
            for (Runnable listener : LISTENERS) listener.run();
        });
    }
}
