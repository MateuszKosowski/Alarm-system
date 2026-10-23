package pl.schoolalarm.mobile.notifications;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

import pl.schoolalarm.mobile.MainActivity;
import pl.schoolalarm.mobile.R;
import pl.schoolalarm.mobile.push.PushRuntime;

/** One finite alarm clip per request; never changes volume, ringer or DND policy. */
public final class AlarmPlaybackService extends Service {
    private static final String CHANNEL_ID = "alarm_playback_v1";
    private static final int NOTIFICATION_ID = 9_110;
    private static final String ACTION_START = "pl.schoolalarm.mobile.PLAY_REMOTE_ALARM";
    private static final String ACTION_STOP = "pl.schoolalarm.mobile.STOP_REMOTE_ALARM";
    private static final String EXTRA_KEY = "key";
    private static final String EXTRA_TOKEN = "token";
    private static final String EXTRA_REQUESTED_AT = "requestedAt";
    private static final String EXTRA_OWNER = "owner";
    private static final String OWNER = UUID.randomUUID().toString();
    private static final String PREFERENCES = "remote_alarm_audio";
    private static final String SNAPSHOT = "last_snapshot";
    private static final Object LOCK = new Object();
    private static final AlarmPlaybackRequests REQUESTS = new AlarmPlaybackRequests();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Map<String, Object> lastSnapshot;
    private static volatile AlarmPlaybackService instance;

    private AlarmPlaybackSession session;
    private boolean foregroundStarted;
    private boolean destroying;
    private int latestStartId;

    /** A successful submission is not proof that preparation, focus or audible playback succeeded. */
    public static String start(Context context, String key) {
        return start(context, key, AlarmPlaybackSession.TIMEOUT_MS);
    }

    public static String start(Context context, String key, long maxDurationMillis) {
        AlarmPlaybackRequests.Source source = key != null && key.startsWith("school_alarm_cancel_")
                ? AlarmPlaybackRequests.Source.SCHOOL_ALARM_CANCEL
                : key != null && key.startsWith("remote_test_")
                ? AlarmPlaybackRequests.Source.PUSH_TEST : AlarmPlaybackRequests.Source.SCHOOL_ALARM;
        return start(context, key, maxDurationMillis, source);
    }

    /** The same alarm engine is available before the user enables reception from school. */
    public static String startLocal(Context context, String key) {
        return start(context, key, AlarmPlaybackSession.TIMEOUT_MS,
                AlarmPlaybackRequests.Source.LOCAL_TEST);
    }

    private static String start(Context context, String key, long maxDurationMillis,
                                AlarmPlaybackRequests.Source source) {
        Context app = context.getApplicationContext();
        if (key == null || key.isEmpty() || key.length() > 256) return "status_unavailable";
        if (maxDurationMillis <= 0) return "expired";
        long deadline = SystemClock.elapsedRealtime()
                + Math.min(AlarmPlaybackSession.TIMEOUT_MS, maxDurationMillis);
        String block;
        try {
            if (source.remote && !PushRuntime.isEnabled(app)) return "playback_disabled";
            block = AlarmPlaybackSession.blockingReason(new AlarmNotificationService(app).getStatus());
        } catch (RuntimeException unavailable) {
            return "status_unavailable";
        }
        synchronized (LOCK) {
            AlarmPlaybackRequests.Request existing = REQUESTS.find(key);
            if (existing != null) return existing.retryFallback ? existing.fallbackResult : "duplicate";
            if (SystemClock.elapsedRealtime() >= deadline) return "expired";
            AlarmPlaybackRequests.Request request = REQUESTS.accept(key, deadline, source);
            if (request == null) return "foreground_start_rejected";
            String requestedAt = utcNow();
            Map<String, Object> submitted = initialSnapshot(request.token, requestedAt, source);
            if (REQUESTS.cancellationBlockedByAnotherAlarm(request)) {
                REQUESTS.cancel(key);
                submitted.put("status", "blocked");
                submitted.put("stopReason", "another_alarm_active");
                submitted.put("finishedAt", utcNow());
                save(app, request.token, submitted);
                return "another_alarm_active";
            }
            if (block != null) {
                REQUESTS.reject(key, "playback_disabled");
                submitted.put("status", "blocked");
                submitted.put("stopReason", block);
                submitted.put("finishedAt", utcNow());
                save(app, request.token, submitted);
                return "playback_disabled";
            }
            save(app, request.token, submitted);
            try {
                Intent intent = new Intent(app, AlarmPlaybackService.class).setAction(ACTION_START)
                        .putExtra(EXTRA_KEY, key).putExtra(EXTRA_TOKEN, request.token)
                        .putExtra(EXTRA_REQUESTED_AT, requestedAt);
                // Pushy MQTT does not imply the high-priority FCM exemption. Android may reject this.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(intent);
                else app.startService(intent);
                return "accepted";
            } catch (RuntimeException rejected) {
                REQUESTS.reject(key, "foreground_start_rejected");
                submitted.put("status", "failed");
                submitted.put("stopReason", "foreground_start_rejected");
                submitted.put("finishedAt", utcNow());
                save(app, request.token, submitted);
                return "foreground_start_rejected";
            }
        }
    }

    /** Stops only the matching alarm; an older CANCEL cannot silence a newer alarm. */
    public static void stop(Context context, String key) {
        AlarmPlaybackRequests.Request cancelled;
        synchronized (LOCK) {
            cancelled = REQUESTS.cancel(key);
            markQueuedCancellation(context, cancelled, "cancelled");
        }
        if (cancelled == null) return;
        MAIN.post(() -> {
            AlarmPlaybackService service = instance;
            if (service != null && service.session != null) {
                service.session.stop(key, cancelled.token, "cancelled");
            }
        });
    }

    /** Notification posting failed: cancel this player but permit a later visual retry's legacy cue. */
    public static void abort(Context context, String key) {
        AlarmPlaybackRequests.Request aborted;
        synchronized (LOCK) {
            aborted = REQUESTS.abort(key);
            markQueuedCancellation(context, aborted, "notification_post_failed");
        }
        if (aborted == null) return;
        MAIN.post(() -> {
            AlarmPlaybackService service = instance;
            if (service != null && service.session != null) {
                service.session.stop(key, aborted.token, "notification_post_failed");
            }
        });
    }

    /** Called when remote reception is disabled, including a START still queued for delivery. */
    public static void stopAll(Context context) {
        AlarmPlaybackRequests.Request cancelled;
        synchronized (LOCK) {
            cancelled = REQUESTS.cancelRemote();
            markQueuedCancellation(context, cancelled, "remote_disabled");
        }
        AlarmNotificationService.stopRemoteHaptics(context, null);
        if (cancelled == null) return;
        MAIN.post(() -> {
            AlarmPlaybackService service = instance;
            if (service != null && service.session != null) {
                service.session.stopRemoteThrough(cancelled.token, "remote_disabled");
            }
        });
    }

    public static Map<String, Object> getStatus(Context context) {
        synchronized (LOCK) {
            if (lastSnapshot == null) {
                lastSnapshot = readSaved(context.getApplicationContext());
                // A killed process must not continue reporting that its old MediaPlayer is playing.
                if (Arrays.asList("accepted", "preparing", "playing").contains(lastSnapshot.get("status"))) {
                    lastSnapshot.put("status", "stopped");
                    lastSnapshot.put("stopReason", "process_restarted");
                    lastSnapshot.put("finishedAt", utcNow());
                    persist(context.getApplicationContext(), lastSnapshot);
                }
            }
            return new LinkedHashMap<>(lastSnapshot);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        final Handler handler = MAIN;
        final AlarmNotificationService notifications = new AlarmNotificationService(this);
        session = new AlarmPlaybackSession(new AlarmPlaybackSession.Platform() {
            public Map<String, Object> readSettings() { return notifications.getStatus(); }
            public boolean requestAllowed(AlarmPlaybackRequests.Request request) {
                return !destroying && REQUESTS.isAllowed(request,
                        !request.source.remote || PushRuntime.isEnabled(AlarmPlaybackService.this));
            }
            public AlarmPlaybackSession.Playback createPlayback(AlarmPlaybackSession.Callbacks callbacks)
                    throws Exception {
                return new AndroidPlayback(AlarmPlaybackService.this, handler, callbacks);
            }
            public Runnable scheduleTimeout(Runnable callback, long delayMs) {
                handler.postDelayed(callback, delayMs);
                return () -> handler.removeCallbacks(callback);
            }
            public long elapsedRealtimeMs() { return SystemClock.elapsedRealtime(); }
            public String utcNow() { return AlarmPlaybackService.utcNow(); }
            public void changed(int token, Map<String, Object> snapshot) {
                synchronized (LOCK) {
                    if (!Arrays.asList("accepted", "preparing", "playing").contains(snapshot.get("status"))) {
                        REQUESTS.finished(token);
                    }
                    save(AlarmPlaybackService.this, token, snapshot);
                }
            }
            public void idle() {
                if (!destroying && !session.isActive()) stopSelfResult(latestStartId);
            }
        });
        // Promotion precedes preparation and requestAudioFocus, including on Android 15+.
        foregroundStarted = promote(null, 0);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        latestStartId = startId;
        if (intent == null) {
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        String key = intent.getStringExtra(EXTRA_KEY);
        int token = intent.getIntExtra(EXTRA_TOKEN, 0);
        if (ACTION_STOP.equals(intent.getAction())) {
            AlarmPlaybackRequests.Request cancelled;
            synchronized (LOCK) {
                cancelled = OWNER.equals(intent.getStringExtra(EXTRA_OWNER)) ? REQUESTS.cancel(key, token) : null;
            }
            if (cancelled != null) {
                AlarmNotificationService.stopCueHaptics(this, key);
                session.stop(key, token, "user_stopped");
            }
            if (!session.isActive()) stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        AlarmPlaybackRequests.Request request;
        synchronized (LOCK) { request = REQUESTS.claim(key, token); }
        if (!ACTION_START.equals(intent.getAction()) || request == null) {
            if (!session.isActive()) stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        if (!foregroundStarted || !promote(key, token)) {
            reject(request, intent.getStringExtra(EXTRA_REQUESTED_AT), "foreground_promotion_failed");
            if (!session.isActive()) stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        session.start(request, intent.getStringExtra(EXTRA_REQUESTED_AT));
        return START_NOT_STICKY;
    }

    private boolean promote(String key, int token) {
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        "Odtwarzanie alarmu", NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("Krótka informacja widoczna podczas odtwarzania dźwięku alarmu.");
                channel.setSound(null, null);
                channel.enableVibration(false);
                manager.createNotificationChannel(channel);
            }
            PendingIntent open = PendingIntent.getActivity(this, NOTIFICATION_ID,
                    new Intent(this, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_alarm_notification)
                    .setContentTitle("AlarmSystem — dźwięk alarmu")
                    .setContentText("Alarm zakończy się automatycznie za kilka sekund.")
                    .setContentIntent(open)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false);
            if (key != null) {
                // Unique intent data prevents an old Stop action from adopting a newer alarm's key.
                Intent stop = new Intent(this, AlarmPlaybackService.class).setAction(ACTION_STOP)
                        .setData(android.net.Uri.parse("alarmsystem://stop-audio/" + token))
                        .putExtra(EXTRA_KEY, key).putExtra(EXTRA_TOKEN, token)
                        .putExtra(EXTRA_OWNER, OWNER);
                PendingIntent stopAction = PendingIntent.getService(this, token, stop,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                builder.addAction(new Notification.Action.Builder(null, "Zatrzymaj dźwięk", stopAction).build());
            }
            Notification notification = builder.build();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else startForeground(NOTIFICATION_ID, notification);
            return true;
        } catch (RuntimeException rejected) {
            return false;
        }
    }

    private void reject(AlarmPlaybackRequests.Request request, String requestedAt, String reason) {
        synchronized (LOCK) {
            REQUESTS.cancel(request.key);
            Map<String, Object> result = initialSnapshot(request.token, requestedAt, request.source);
            result.put("status", "failed");
            result.put("stopReason", reason);
            result.put("finishedAt", utcNow());
            save(this, request.token, result);
        }
    }

    private static void markQueuedCancellation(Context context, AlarmPlaybackRequests.Request request,
                                                String reason) {
        if (request == null || !REQUESTS.isLatest(request.token) || lastSnapshot == null
                || !"accepted".equals(lastSnapshot.get("status"))) return;
        Map<String, Object> result = new LinkedHashMap<>(lastSnapshot);
        result.put("status", "stopped");
        result.put("stopReason", reason);
        result.put("finishedAt", utcNow());
        save(context.getApplicationContext(), request.token, result);
    }

    @Override
    public void onDestroy() {
        destroying = true;
        if (session != null) session.stop(null, "service_destroyed");
        if (instance == this) instance = null;
        if (foregroundStarted) stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static Map<String, Object> initialSnapshot(int token, String requestedAt,
                                                       AlarmPlaybackRequests.Source source) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attemptId", token);
        result.put("source", source == null ? null : source.diagnosticName);
        result.put("requestedAt", requestedAt);
        result.put("startedAt", null);
        result.put("finishedAt", null);
        result.put("status", token == 0 ? "not_run" : "accepted");
        result.put("focusResult", "not_requested");
        result.put("stopReason", null);
        result.put("foregroundServiceStarted", false);
        return result;
    }

    private static void save(Context context, int token, Map<String, Object> snapshot) {
        if (!REQUESTS.isLatest(token)) return;
        lastSnapshot = new LinkedHashMap<>(snapshot);
        persist(context, lastSnapshot);
    }

    private static void persist(Context context, Map<String, Object> snapshot) {
        try {
            context.getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putString(SNAPSHOT, new JSONObject(snapshot).toString()).apply();
        } catch (RuntimeException unavailable) {
            // Playback remains finite if diagnostic storage is unavailable.
        }
    }

    private static Map<String, Object> readSaved(Context context) {
        Map<String, Object> result = initialSnapshot(0, null, null);
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFERENCES, MODE_PRIVATE);
            String json = prefs.getString(SNAPSHOT, null);
            if (json == null) return result;
            JSONObject stored = new JSONObject(json);
            for (String field : result.keySet()) {
                if (!stored.isNull(field)) result.put(field, stored.get(field));
            }
        } catch (Exception unavailable) {
            // The exporter also type-checks this small allowlisted map.
        }
        return result;
    }

    private static String utcNow() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    private static final class AndroidPlayback implements AlarmPlaybackSession.Playback {
        private final MediaPlayer player;
        private final AudioManager audio;
        private final AudioFocusRequest focusRequest;
        private PowerManager.WakeLock wakeLock;
        private boolean requestedFocus;
        private boolean released;

        AndroidPlayback(Context context, Handler handler, AlarmPlaybackSession.Callbacks callbacks)
                throws Exception {
            audio = context.getSystemService(AudioManager.class);
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change == AudioManager.AUDIOFOCUS_LOSS) callbacks.focusLost("audio_focus_lost");
                        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            callbacks.focusLost("audio_focus_lost_transient");
                        }
                        if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            callbacks.focusLost("audio_focus_ducked");
                        }
                    }, handler).build();
            player = new MediaPlayer();
            try {
                PowerManager power = context.getSystemService(PowerManager.class);
                if (power != null) {
                    wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AlarmSystem:remoteAudio");
                    wakeLock.setReferenceCounted(false);
                    wakeLock.acquire(8_000);
                }
                player.setAudioAttributes(attributes);
                player.setLooping(false);
                try (AssetFileDescriptor descriptor = context.getResources().openRawResourceFd(R.raw.school_alarm_test)) {
                    if (descriptor == null) throw new IllegalStateException("Audio resource unavailable");
                    player.setDataSource(descriptor.getFileDescriptor(), descriptor.getStartOffset(),
                            descriptor.getDeclaredLength());
                }
                player.setOnPreparedListener(unused -> callbacks.prepared());
                player.setOnCompletionListener(unused -> callbacks.completed());
                player.setOnErrorListener((unused, what, extra) -> { callbacks.failed(); return true; });
            } catch (Exception unavailable) {
                release();
                throw unavailable;
            }
        }

        public void prepareAsync() { player.prepareAsync(); }
        public boolean requestFocus() {
            if (released || audio == null) return false;
            requestedFocus = true;
            return audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
        public void start() { player.start(); }
        public void release() {
            if (released) return;
            released = true;
            try { player.release(); }
            finally {
                if (requestedFocus && audio != null) {
                    try { audio.abandonAudioFocusRequest(focusRequest); } catch (RuntimeException ignored) { }
                }
                if (wakeLock != null) {
                    try { if (wakeLock.isHeld()) wakeLock.release(); } catch (RuntimeException ignored) { }
                    wakeLock = null;
                }
            }
        }
    }
}
