package pl.schoolalarm.mobile.push;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

import pl.schoolalarm.mobile.BuildConfig;
import pl.schoolalarm.mobile.notifications.AlarmNotificationService;
import pl.schoolalarm.mobile.session.SecureSessionStore;

/** Persistent state shared by Flutter and the receiver; newer cancellation always wins. */
public final class SchoolAlarmRuntime {
    private static final String MEMBERSHIP = "native_membership";
    private static final String STATES = "school_alarm_states";
    private static final String CLOCK = "school_server_clock";

    private SchoolAlarmRuntime() { }

    public static synchronized void setMembership(Context context, Map<?, ?> values) {
        try {
            String schoolId = SchoolAlarmMessage.uuid(values.get("schoolId"));
            String deviceId = SchoolAlarmMessage.uuid(values.get("deviceId"));
            Object rawToken = values.get("apiToken");
            if (!(rawToken instanceof String) || !((String) rawToken).matches("[A-Za-z0-9_-]{43}")) {
                throw new IllegalArgumentException("Invalid installation credential");
            }
            String origin = origin(values.get("apiBaseUrl"));
            JSONObject previous = membership(context);
            if (previous != null && (!deviceId.equals(previous.optString("deviceId"))
                    || !origin.equals(previous.optString("apiBaseUrl")))) clearMembership(context);
            JSONObject membership = new JSONObject();
            membership.put("schoolId", schoolId).put("deviceId", deviceId)
                    .put("apiToken", rawToken).put("apiBaseUrl", origin);
            SecureSessionStore.write(context, MEMBERSHIP, membership.toString());
            if (values.get("serverTime") instanceof String) {
                JSONObject clock = new JSONObject().put("serverMillis", Instant.parse((String) values.get("serverTime")).toEpochMilli())
                        .put("elapsedMillis", SystemClock.elapsedRealtime()).put("boot", boot(context));
                SecureSessionStore.write(context, CLOCK, clock.toString());
            }
            NotificationReceiptJobService.schedule(context);
        } catch (JSONException failure) {
            throw new IllegalArgumentException("Invalid membership");
        }
    }

    public static synchronized void clearMembership(Context context) {
        JSONArray states = states(context);
        for (int index = 0; index < states.length(); index++) {
            JSONObject state = states.optJSONObject(index);
            if (state != null) new AlarmNotificationService(context).clearSchoolAlarm(state.optString("alarmId"));
        }
        SecureSessionStore.remove(context, MEMBERSHIP);
        SecureSessionStore.remove(context, STATES);
        SecureSessionStore.remove(context, CLOCK);
        NotificationReceiptJobService.clear(context);
    }

    public static synchronized JSONObject membership(Context context) {
        String raw = SecureSessionStore.read(context, MEMBERSHIP);
        if (raw == null) return null;
        try {
            return new JSONObject(raw);
        } catch (JSONException invalid) {
            throw new IllegalStateException("Membership could not be read");
        }
    }

    public static synchronized void receive(Context context, Map<String, ?> payload, long nowMillis) {
        JSONObject membership = membership(context);
        if (membership == null || !PushRuntime.isEnabled(context)) return;
        SchoolAlarmMessage message = SchoolAlarmMessage.parse(payload, membership.optString("schoolId"),
                nowMillis / 1000, BuildConfig.PUSH_TEST_MAX_TTL_SECONDS,
                BuildConfig.SCHOOL_ALARM_MAX_TTL_SECONDS, BuildConfig.PUSH_TEST_CLOCK_SKEW_SECONDS,
                BuildConfig.PUSH_TEST_MAX_MESSAGE_LENGTH);
        try {
            JSONObject state = new JSONObject();
            state.put("alarmId", message.alarmId).put("eventId", message.eventId)
                    .put("schoolId", message.schoolId).put("revision", message.revision)
                    .put("status", message.cancelled ? "CANCELLED" : "ACTIVE")
                    .put("message", message.message)
                    .put("startedAt", Instant.ofEpochSecond(message.issuedAt).toString())
                    .put("expiresAt", Instant.ofEpochSecond(message.alarmExpiresAt).toString())
                    .put("cancelledAt", message.cancelled
                            ? Instant.ofEpochSecond(message.issuedAt).toString() : JSONObject.NULL);
            apply(context, state, "PUSH", nowMillis);
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("Invalid alarm state");
        }
    }

    public static synchronized void applySnapshot(Context context, Map<?, ?> data, String source) {
        if (!"SYNC".equals(source)) throw new IllegalArgumentException("Unsupported synchronization source");
        JSONObject membership = membership(context);
        if (membership == null) return;
        try {
            JSONObject state = new JSONObject(data);
            if (!state.has("schoolId")) state.put("schoolId", membership.getString("schoolId"));
            String school = SchoolAlarmMessage.uuid(state.opt("schoolId"));
            if (!membership.getString("schoolId").equals(school)) throw new IllegalArgumentException("Foreign school");
            SchoolAlarmMessage.uuid(state.opt("alarmId"));
            SchoolAlarmMessage.uuid(state.opt("eventId"));
            String status = state.optString("status");
            if (!"ACTIVE".equals(status) && !"CANCELLED".equals(status) && !"EXPIRED".equals(status)) {
                throw new IllegalArgumentException("Invalid alarm state");
            }
            long revision = SchoolAlarmMessage.integer(state.opt("revision"));
            if (revision != ("CANCELLED".equals(status) ? 2 : 1)) throw new IllegalArgumentException("Invalid revision");
            SchoolAlarmMessage.text(state.opt("message"), BuildConfig.PUSH_TEST_MAX_MESSAGE_LENGTH);
            Instant expiry = Instant.parse(state.getString("expiresAt"));
            long now = nowMillis(context);
            if ("ACTIVE".equals(status) && !expiry.isAfter(Instant.ofEpochMilli(now))) state.put("status", "EXPIRED");
            apply(context, state, source, now);
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("Invalid synchronized alarm");
        }
    }

    public static synchronized String stateJson(Context context) {
        return states(context).toString();
    }

    public static synchronized long nowMillis(Context context) {
        String raw = SecureSessionStore.read(context, CLOCK);
        if (raw == null) return System.currentTimeMillis();
        try {
            JSONObject clock = new JSONObject(raw);
            long elapsed = SystemClock.elapsedRealtime() - clock.getLong("elapsedMillis");
            if (elapsed >= 0 && clock.getInt("boot") == boot(context)) {
                return Math.addExact(clock.getLong("serverMillis"), elapsed);
            }
        } catch (JSONException | ArithmeticException invalid) {
            // A reboot invalidates the monotonic anchor; the next HTTPS sync establishes another.
        }
        return System.currentTimeMillis();
    }

    private static int boot(Context context) {
        try { return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (RuntimeException denied) { return -1; }
    }

    private static void apply(Context context, JSONObject incoming, String source, long now) throws JSONException {
        JSONArray old = states(context);
        JSONObject existing = null;
        for (int index = 0; index < old.length(); index++) {
            JSONObject candidate = old.optJSONObject(index);
            if (candidate != null && candidate.optString("alarmId").equals(incoming.getString("alarmId"))) {
                existing = candidate;
                break;
            }
        }
        receipt(context, incoming.getString("eventId"), source, "RECEIVED");
        boolean pendingPost = existing != null && !existing.optBoolean("notificationPosted", false)
                && !existing.optBoolean("notificationSuppressed", false)
                && existing.optInt("revision") == incoming.getInt("revision")
                && existing.optString("status").equals(incoming.getString("status"))
                && !"EXPIRED".equals(incoming.getString("status"));
        if (existing != null && !pendingPost && !SchoolAlarmMessage.advances(existing.optInt("revision"),
                existing.optString("status"), incoming.getInt("revision"), incoming.getString("status"))) return;
        // Retain tombstones while any older START could still pass the receiver's TTL check.
        JSONArray updated = new JSONArray();
        incoming.put("observedAtMillis", now).put("notificationPosted", false);
        if (existing != null && "CANCELLED".equals(incoming.getString("status"))) {
            incoming.put("startedAt", existing.optString("startedAt", incoming.getString("startedAt")));
        }
        updated.put(incoming);
        for (int index = 0; index < old.length(); index++) {
            JSONObject candidate = old.optJSONObject(index);
            if (candidate == null || candidate.optString("alarmId").equals(incoming.getString("alarmId"))) continue;
            long age = now - candidate.optLong("observedAtMillis", now);
            boolean active = "ACTIVE".equals(candidate.optString("status"))
                    && Instant.parse(candidate.getString("expiresAt")).isAfter(Instant.ofEpochMilli(now));
            if (active || age < (BuildConfig.PUSH_TEST_MAX_TTL_SECONDS
                    + BuildConfig.PUSH_TEST_CLOCK_SKEW_SECONDS) * 1000L) updated.put(candidate);
        }
        SecureSessionStore.write(context, STATES, updated.toString());
        String status = incoming.getString("status");
        boolean posted = false;
        String delivery = "state_updated";
        boolean historicalCancellation = "SYNC".equals(source) && "CANCELLED".equals(status)
                && (existing == null || !"ACTIVE".equals(existing.optString("status"))
                || incoming.isNull("cancelledAt") || Instant.parse(incoming.getString("cancelledAt"))
                .isBefore(Instant.ofEpochMilli(now).minusSeconds(BuildConfig.PUSH_TEST_MAX_TTL_SECONDS)));
        if (historicalCancellation) {
            incoming.put("notificationSuppressed", true);
            SecureSessionStore.write(context, STATES, updated.toString());
        }
        if (PushRuntime.isEnabled(context) && !historicalCancellation) {
            AlarmNotificationService notifications = new AlarmNotificationService(context);
            if ("EXPIRED".equals(status)) {
                notifications.clearSchoolAlarm(incoming.getString("alarmId"));
            } else {
                delivery = notifications.showSchoolAlarm(incoming.getString("alarmId"),
                        incoming.getString("message"), "CANCELLED".equals(status),
                        Instant.parse(incoming.getString("expiresAt")).toEpochMilli() - now);
                posted = "displayed".equals(delivery) || "sound_blocked".equals(delivery);
            }
        }
        PushRuntime.recordSchoolDelivery(context, incoming.getString("eventId"), delivery, posted, now);
        if (posted) {
            // A crash before this write permits a retry; completed notifications are not replayed on each sync.
            incoming.put("notificationPosted", true);
            SecureSessionStore.write(context, STATES, updated.toString());
            receipt(context, incoming.getString("eventId"), source, "POSTED");
        }
    }

    private static void receipt(Context context, String eventId, String source, String stage) {
        try { NotificationReceiptJobService.enqueue(context, eventId, source, stage); }
        catch (RuntimeException unavailable) {
            // Failure of the return path must never prevent local alarm state or signaling.
        }
    }

    private static JSONArray states(Context context) {
        String raw = SecureSessionStore.read(context, STATES);
        if (raw == null) return new JSONArray();
        try {
            return new JSONArray(raw);
        } catch (JSONException invalid) {
            throw new IllegalStateException("Alarm state could not be read");
        }
    }

    private static String origin(Object value) {
        if (!(value instanceof String)) throw new IllegalArgumentException("Missing API origin");
        URI uri = URI.create((String) value);
        boolean localDebug = BuildConfig.DEBUG && "http".equals(uri.getScheme())
                && ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost())
                || "10.0.2.2".equals(uri.getHost()));
        if ((!"https".equals(uri.getScheme()) && !localDebug) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath())) {
            throw new IllegalArgumentException("Invalid API origin");
        }
        String result = uri.toASCIIString();
        return result.endsWith("/") ? result.substring(0, result.length() - 1) : result;
    }
}
