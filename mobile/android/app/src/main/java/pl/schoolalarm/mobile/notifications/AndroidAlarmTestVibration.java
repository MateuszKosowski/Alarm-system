package pl.schoolalarm.mobile.notifications;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Uses alarm haptics; hardware and the user's system settings still decide the actual strength. */
final class AndroidAlarmTestVibration {
    private static AlarmTestVibration instance;

    private AndroidAlarmTestVibration() {
    }

    static synchronized AlarmTestVibration get(Context context) {
        if (instance == null) {
            Vibrator vibrator = context.getApplicationContext().getSystemService(Vibrator.class);
            Handler handler = new Handler(Looper.getMainLooper());
            instance = new AlarmTestVibration(new AlarmTestVibration.Device() {
                @Override
                public void start() {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                            || vibrator == null || !vibrator.hasVibrator()) {
                        throw new IllegalStateException("Alarm vibration is unavailable.");
                    }
                    // Play three 1.4-second pulses with two 0.25-second pauses (4.7 seconds).
                    // A repeating alarm effect also survives the notification's shorter haptic cue.
                    VibrationEffect effect = vibrator.hasAmplitudeControl()
                            ? VibrationEffect.createWaveform(new long[] {1_400, 250},
                                    new int[] {255, 0}, 0)
                            : VibrationEffect.createWaveform(new long[] {0, 1_400, 250}, 0);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        vibrator.vibrate(effect,
                                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
                    } else {
                        vibrator.vibrate(effect, new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                    }
                }

                @Override
                public void cancel() {
                    if (vibrator != null) {
                        vibrator.cancel();
                    }
                }
            }, (action, delayMillis) -> {
                if (!handler.postDelayed(action, delayMillis)) {
                    throw new IllegalStateException("Alarm vibration deadline is unavailable.");
                }
                return () -> handler.removeCallbacks(action);
            });
        }
        return instance;
    }
}
