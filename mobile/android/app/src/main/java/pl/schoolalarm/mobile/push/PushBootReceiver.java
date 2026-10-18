package pl.schoolalarm.mobile.push;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores only a previously enabled receiver, after reboot or an application update. */
public final class PushBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))) {
            return;
        }
        PushRuntime.restore(context);
    }
}
