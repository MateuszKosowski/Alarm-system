package pl.schoolalarm.mobile.push;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import me.pushy.sdk.Pushy;
import pl.schoolalarm.mobile.MainActivity;
import pl.schoolalarm.mobile.R;

/** Keeps our receiver process visible to Android while the user explicitly enables remote tests. */
public final class PushConnectionService extends Service {
    private static final String CHANNEL_ID = "push_connection_v1";
    private static final int NOTIFICATION_ID = 9_108;
    private static volatile boolean running;

    public static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null || !PushRuntime.isEnabled(this)) {
            stopSelf();
            return;
        }
        try {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        "Odbieranie powiadomień", NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("Stała informacja o włączonym odbiorniku powiadomień.");
                channel.setSound(null, null);
                channel.enableVibration(false);
                manager.createNotificationChannel(channel);
            }
            PendingIntent openApp = PendingIntent.getActivity(this, NOTIFICATION_ID,
                    new Intent(this, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification notification = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_alarm_notification)
                    .setContentTitle("Odbieranie powiadomień")
                    .setContentText("AlarmSystem — odbiornik zdalnych powiadomień jest włączony.")
                    .setContentIntent(openApp)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .build();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            running = true;
            PushEvents.changed();
        } catch (RuntimeException ignored) {
            running = false;
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!running || !PushRuntime.isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            // Our own specialUse FGS owns Android's foreground state. The SDK uses its JobService.
            Pushy.toggleForegroundService(false, this);
            Pushy.toggleNotifications(true, this);
            Pushy.listen(this);
            return START_STICKY;
        } catch (RuntimeException ignored) {
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        PushEvents.changed();
        Pushy.toggleNotifications(false, this);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
