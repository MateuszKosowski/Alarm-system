package pl.schoolalarm.mobile;

import android.content.Intent;
import android.os.Bundle;

import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import pl.schoolalarm.mobile.notifications.AlarmNotificationService;
import pl.schoolalarm.mobile.notifications.AlarmNotificationsBridge;
import pl.schoolalarm.mobile.push.PushNotificationsBridge;
import pl.schoolalarm.mobile.push.PushEventsBridge;
import pl.schoolalarm.mobile.session.SessionBridge;

public class MainActivity extends FlutterActivity {
    private AlarmNotificationsBridge alarmNotifications;
    private PushNotificationsBridge pushNotifications;
    private PushEventsBridge pushEvents;
    private SessionBridge session;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        stopTestIfOpened(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        stopTestIfOpened(intent);
    }

    private void stopTestIfOpened(Intent intent) {
        if (intent != null && AlarmNotificationService.ACTION_OPEN_TEST.equals(intent.getAction())) {
            new AlarmNotificationService(this).stopTestVibration();
        }
    }

    @Override
    public void configureFlutterEngine(FlutterEngine flutterEngine) {
        super.configureFlutterEngine(flutterEngine);
        alarmNotifications = new AlarmNotificationsBridge(this, flutterEngine);
        pushNotifications = new PushNotificationsBridge(this, flutterEngine);
        pushEvents = new PushEventsBridge(this, flutterEngine);
        session = new SessionBridge(this, flutterEngine);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (alarmNotifications != null) {
            alarmNotifications.onRequestPermissionsResult(requestCode);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (alarmNotifications != null) {
            alarmNotifications.onResume();
        }
    }

    @Override
    protected void onStop() {
        if (alarmNotifications != null) {
            alarmNotifications.onStop();
        }
        super.onStop();
    }

    @Override
    public void onDestroy() {
        if (pushEvents != null) {
            pushEvents.dispose();
            pushEvents = null;
        }
        if (session != null) {
            session.dispose();
            session = null;
        }
        if (pushNotifications != null) {
            pushNotifications.dispose();
            pushNotifications = null;
        }
        if (alarmNotifications != null) {
            alarmNotifications.dispose();
            alarmNotifications = null;
        }
        super.onDestroy();
    }
}
