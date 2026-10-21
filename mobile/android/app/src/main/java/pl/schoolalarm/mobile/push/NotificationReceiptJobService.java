package pl.schoolalarm.mobile.push;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pl.schoolalarm.mobile.BuildConfig;
import pl.schoolalarm.mobile.session.SecureSessionStore;

/** Durable return-path receipts. They never delay the notification or require Flutter. */
public final class NotificationReceiptJobService extends JobService {
    private static final int JOB_ID = 9120;
    private static final String STORAGE = "notification_receipts";
    private static final String COMPLETED = "notification_receipt_history";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private volatile long generation;

    public static void enqueue(Context context, String eventId, String source, String stage) {
        synchronized (SchoolAlarmRuntime.class) {
            enqueueLocked(context, eventId, source, stage);
        }
    }

    private static void enqueueLocked(Context context, String eventId, String source, String stage) {
        try {
            JSONObject membership = SchoolAlarmRuntime.membership(context);
            if (membership == null) return;
            JSONArray pending = pending(context);
            String key = membership.getString("deviceId") + ":" + eventId + ":" + source + ":" + stage;
            JSONArray completed = completed(context);
            for (int index = 0; index < completed.length(); index++) {
                if (key.equals(completed.optString(index))) return;
            }
            for (int index = 0; index < pending.length(); index++) {
                if (key.equals(pending.getJSONObject(index).optString("key"))) return;
            }
            JSONObject receipt = new JSONObject().put("key", key).put("eventId", eventId)
                    .put("deviceId", membership.getString("deviceId"))
                    .put("source", source).put("stage", stage)
                    .put("queuedAt", System.currentTimeMillis());
            JSONArray updated = new JSONArray();
            int start = Math.max(0, pending.length() - BuildConfig.NATIVE_RECEIPT_MAX_PENDING + 1);
            for (int index = start; index < pending.length(); index++) updated.put(pending.getJSONObject(index));
            updated.put(receipt);
            SecureSessionStore.write(context, STORAGE, updated.toString());
            // Always enqueue a fresh scheduler request: an existing run may be finishing concurrently.
            schedule(context, true);
        } catch (JSONException failure) {
            throw new IllegalStateException("Receipt could not be saved");
        }
    }

    public static void schedule(Context context) {
        schedule(context, false);
    }

    private static void schedule(Context context, boolean replace) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try { if (first(context) == null) return; }
        catch (JSONException invalid) { return; }
        // New receipts replace an existing request; ordinary membership refreshes do not.
        if (replace || scheduler.getPendingJob(JOB_ID) == null) {
            scheduler.schedule(new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, NotificationReceiptJobService.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(BuildConfig.NATIVE_RECEIPT_RETRY_SECONDS * 1000L,
                            JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .setPersisted(true)
                    .build());
        }
    }

    public static void clear(Context context) {
        synchronized (SchoolAlarmRuntime.class) {
            SecureSessionStore.remove(context, STORAGE);
            SecureSessionStore.remove(context, COMPLETED);
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler != null) scheduler.cancel(JOB_ID);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        long run = ++generation;
        IO.execute(() -> {
            boolean retry = false;
            try {
                for (int index = 0; index < BuildConfig.NATIVE_RECEIPT_MAX_PENDING && generation == run; index++) {
                    JSONObject receipt;
                    JSONObject membership;
                    synchronized (SchoolAlarmRuntime.class) {
                        receipt = first(this);
                        if (receipt == null) break;
                        membership = SchoolAlarmRuntime.membership(this);
                        long age = System.currentTimeMillis() - receipt.getLong("queuedAt");
                        if (membership == null || !membership.getString("deviceId").equals(receipt.getString("deviceId"))
                                || age > BuildConfig.NATIVE_RECEIPT_MAX_AGE_SECONDS * 1000L) {
                            remove(this, receipt.getString("key"));
                            continue;
                        }
                    }
                    int status = send(membership, receipt);
                    synchronized (SchoolAlarmRuntime.class) {
                        // Any old HTTP completion must leave a newer membership and its receipts untouched.
                        if (!SchoolAlarmRuntime.isCurrentMembership(this, membership)) break;
                        if (status == 401 && SchoolAlarmRuntime.invalidateMembership(this, membership)) break;
                        if (status >= 200 && status < 300 || status == 400 || status == 401
                                || status == 403 || status == 404 || status == 409 || status == 410) {
                            remove(this, receipt.getString("key"));
                        } else {
                            retry = true;
                            break;
                        }
                    }
                }
                retry |= first(this) != null;
            } catch (Exception failure) {
                // Network and parser diagnostics can include credentials. Persist only the task itself.
                retry = true;
            }
            if (generation == run) jobFinished(params, retry);
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        generation++;
        return true;
    }

    private int send(JSONObject membership, JSONObject receipt) throws Exception {
        URL url = new URL(membership.getString("apiBaseUrl") + "/api/devices/me/notification-receipts");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(BuildConfig.NATIVE_API_CONNECT_TIMEOUT_SECONDS * 1000);
            connection.setReadTimeout(BuildConfig.NATIVE_API_READ_TIMEOUT_SECONDS * 1000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + membership.getString("apiToken"));
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setDoOutput(true);
            byte[] bytes = new JSONObject().put("eventId", receipt.getString("eventId"))
                    .put("source", receipt.getString("source")).put("stage", receipt.getString("stage"))
                    .toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (var output = connection.getOutputStream()) { output.write(bytes); }
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject first(Context context) throws JSONException {
        synchronized (SchoolAlarmRuntime.class) {
            JSONArray rows = pending(context);
            return rows.length() == 0 ? null : rows.getJSONObject(0);
        }
    }

    private static void remove(Context context, String key) throws JSONException {
        synchronized (SchoolAlarmRuntime.class) {
            removeLocked(context, key);
        }
    }

    private static void removeLocked(Context context, String key) throws JSONException {
        JSONArray rows = pending(context);
        JSONArray kept = new JSONArray();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject item = rows.getJSONObject(index);
            if (!key.equals(item.getString("key"))) kept.put(item);
        }
        SecureSessionStore.write(context, STORAGE, kept.toString());
        JSONArray previous = completed(context);
        JSONArray history = new JSONArray();
        int start = Math.max(0, previous.length() - BuildConfig.NATIVE_RECEIPT_MAX_PENDING * 4 + 1);
        for (int index = start; index < previous.length(); index++) history.put(previous.getString(index));
        history.put(key);
        SecureSessionStore.write(context, COMPLETED, history.toString());
    }

    private static JSONArray completed(Context context) throws JSONException {
        String raw = SecureSessionStore.read(context, COMPLETED);
        return raw == null ? new JSONArray() : new JSONArray(raw);
    }

    private static JSONArray pending(Context context) throws JSONException {
        String raw = SecureSessionStore.read(context, STORAGE);
        return raw == null ? new JSONArray() : new JSONArray(raw);
    }
}
