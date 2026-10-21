package pl.schoolalarm.mobile.push;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.util.LinkedHashMap;
import java.util.Map;

import pl.schoolalarm.mobile.BuildConfig;

/** Receives SDK-local broadcasts without starting Flutter or requiring an Activity. */
public final class PushMessageReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"pushy.me".equals(intent.getAction())
                || !PushRuntime.isEnabled(context)) {
            return;
        }
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) {
                return;
            }
            if (PushStateChangeMessage.TYPE.equals(extras.get("type"))) {
                try {
                    Map<String, Object> control = new LinkedHashMap<>();
                    for (String name : PushStateChangeMessage.FIELDS) control.put(name, extras.get(name));
                    SchoolAlarmRuntime.receiveStateChange(context, control, SchoolAlarmRuntime.nowMillis(context));
                } catch (RuntimeException ignored) {
                    // Invalidation hints cannot enter the alarm path, including its error fallback.
                }
                return;
            }
            if (PushBindingChallenge.TYPE.equals(extras.get("type"))) {
                // Keep control messages outside the alarm path, including its failure diagnostics.
                try {
                    Map<String, Object> control = new LinkedHashMap<>();
                    for (String name : PushBindingChallenge.FIELDS) control.put(name, extras.get(name));
                    SchoolAlarmRuntime.receivePushRegistration(context, control, SchoolAlarmRuntime.nowMillis(context));
                } catch (RuntimeException ignored) {
                    // Malformed/stale control messages are silent and can never trigger an alarm fallback.
                }
                return;
            }
            Map<String, Object> data = new LinkedHashMap<>();
            // Read only the supported schema. Extra transport metadata cannot change behavior.
            for (String name : new String[] {"type", "event_id", "issued_at", "expires_at", "message",
                    "alarm_id", "school_id", "revision", "alarm_expires_at"}) {
                data.put(name, extras.get(name));
            }
            long nowMillis = SchoolAlarmRuntime.nowMillis(context);
            if ("alarm_start".equals(data.get("type")) || "alarm_cancel".equals(data.get("type"))) {
                SchoolAlarmRuntime.receive(context, data, nowMillis);
                return;
            }
            PushTestMessage message = PushTestMessage.parse(data, nowMillis / 1_000,
                    BuildConfig.PUSH_TEST_MAX_TTL_SECONDS, BuildConfig.PUSH_TEST_CLOCK_SKEW_SECONDS,
                    BuildConfig.PUSH_TEST_MAX_MESSAGE_LENGTH);
            PushRuntime.performDelivery(context, message, nowMillis);
        } catch (IllegalArgumentException ignored) {
            // Unknown, expired, or malformed payloads never become alarms or user-visible errors.
        } catch (RuntimeException ignored) {
            PushRuntime.recordDelivery(context, "failed", false);
        }
    }
}
