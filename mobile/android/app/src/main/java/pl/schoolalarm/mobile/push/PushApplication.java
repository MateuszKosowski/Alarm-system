package pl.schoolalarm.mobile.push;

import android.app.Application;

/** Configures the SDK before any boot, maintenance, or notification receiver is instantiated. */
public final class PushApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        PushRuntime.configure(this);
        PushRuntime.restore(this);
    }
}
