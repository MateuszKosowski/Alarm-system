package pl.schoolalarm.mobile.notifications;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Stops our local test when the user dismisses its notification. */
public final class AlarmTestDismissReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && AlarmNotificationService.ACTION_DISMISS_TEST.equals(intent.getAction())) {
            new AlarmNotificationService(context).cancelTest(
                    intent.getStringExtra(AlarmNotificationService.EXTRA_LOCAL_TEST_KEY));
        }
    }
}
