package pl.schoolalarm.mobile.notifications;

import android.app.Activity;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import pl.schoolalarm.mobile.R;

/** Own MediaPlayer experiment, deliberately limited to the visible setup activity. */
final class AndroidAlarmAudioTest {
    private final AlarmAudioTestSession session;
    private boolean resumed;
    private boolean disposed;

    AndroidAlarmAudioTest(Activity activity, AlarmNotificationService notifications) {
        Context context = activity.getApplicationContext();
        Handler handler = new Handler(Looper.getMainLooper());
        session = new AlarmAudioTestSession(new AlarmAudioTestSession.Platform() {
            @Override
            public Map<String, Object> readSettings() {
                return notifications.getStatus();
            }

            @Override
            public boolean isVisible() {
                return resumed && !disposed && !activity.isFinishing()
                        && !activity.isDestroyed() && activity.hasWindowFocus();
            }

            @Override
            public AlarmAudioTestSession.Playback createPlayback(AlarmAudioTestSession.Callbacks callbacks)
                    throws Exception {
                return new AndroidPlayback(context, handler, callbacks);
            }

            @Override
            public Runnable scheduleTimeout(Runnable callback, long delayMs) {
                handler.postDelayed(callback, delayMs);
                return () -> handler.removeCallbacks(callback);
            }

            @Override
            public long elapsedRealtimeMs() {
                return SystemClock.elapsedRealtime();
            }

            @Override
            public String utcNow() {
                SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                return format.format(new Date());
            }
        });
    }

    Map<String, Object> start() {
        return session.start();
    }

    Map<String, Object> getStatus() {
        return session.snapshot();
    }

    Map<String, Object> stop(String reason, Integer attemptId) {
        session.stop(reason, attemptId);
        return session.snapshot();
    }

    void onResume() {
        if (!disposed) resumed = true;
    }

    void onStop() {
        resumed = false;
        session.stop("screen_hidden", null);
    }

    void dispose() {
        disposed = true;
        resumed = false;
        session.stop("activity_destroyed", null);
    }

    private static final class AndroidPlayback implements AlarmAudioTestSession.Playback {
        private final MediaPlayer player;
        private final AudioManager audio;
        private final AudioFocusRequest focusRequest;
        private boolean requestedFocus;
        private boolean released;

        AndroidPlayback(Context context, Handler handler, AlarmAudioTestSession.Callbacks callbacks)
                throws Exception {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                throw new IllegalStateException("Unsupported audio test API");
            }
            audio = context.getSystemService(AudioManager.class);
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change == AudioManager.AUDIOFOCUS_LOSS) callbacks.focusLost("audio_focus_lost");
                        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            callbacks.focusLost("audio_focus_lost_transient");
                        }
                        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            callbacks.focusLost("audio_focus_ducked");
                        }
                    }, handler)
                    .build();
            player = new MediaPlayer();
            try {
                player.setAudioAttributes(attributes);
                player.setLooping(false);
                try (AssetFileDescriptor descriptor = context.getResources()
                        .openRawResourceFd(R.raw.school_alarm_test)) {
                    if (descriptor == null) throw new IllegalStateException("Audio resource unavailable");
                    player.setDataSource(descriptor.getFileDescriptor(), descriptor.getStartOffset(),
                            descriptor.getDeclaredLength());
                }
                player.setOnPreparedListener(unused -> callbacks.prepared());
                player.setOnCompletionListener(unused -> callbacks.completed());
                player.setOnErrorListener((unused, what, extra) -> {
                    callbacks.failed();
                    return true;
                });
            } catch (Exception unavailable) {
                player.release();
                throw unavailable;
            }
        }

        @Override
        public void prepareAsync() {
            player.prepareAsync();
        }

        @Override
        public boolean requestFocus() {
            if (released || audio == null) return false;
            requestedFocus = true;
            return audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }

        @Override
        public void start() {
            player.start();
        }

        @Override
        public void release() {
            if (released) return;
            released = true;
            try {
                player.release();
            } finally {
                if (requestedFocus && audio != null) {
                    try {
                        audio.abandonAudioFocusRequest(focusRequest);
                    } catch (RuntimeException unavailable) {
                        // Cleanup must not restart playback or escape through a late listener.
                    }
                }
            }
        }
    }
}
