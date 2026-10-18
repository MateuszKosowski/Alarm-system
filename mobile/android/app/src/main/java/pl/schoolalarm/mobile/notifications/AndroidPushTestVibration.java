package pl.schoolalarm.mobile.notifications;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** The hardware receives a complete finite waveform; no Flutter, Activity, or timer stops it. */
final class AndroidPushTestVibration {
    private AndroidPushTestVibration() {
    }

    static void play(Context context) {
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        long[] timings = {0, 1_400, 250, 1_400, 250, 1_400};
        VibrationEffect effect = vibrator.hasAmplitudeControl()
                ? VibrationEffect.createWaveform(timings, new int[] {0, 255, 0, 255, 0, 255}, -1)
                : VibrationEffect.createWaveform(timings, -1);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
        } else {
            vibrator.vibrate(effect, new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        }
    }
}
