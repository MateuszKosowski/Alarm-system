package pl.schoolalarm.mobile.push;

import android.content.Context;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import pl.schoolalarm.mobile.BuildConfig;
import pl.schoolalarm.mobile.notifications.AlarmNotificationService;
import pl.schoolalarm.mobile.session.SecureSessionStore;

/** Persistent state shared by Flutter and the receiver; newer cancellation always wins. */
public final class SchoolAlarmRuntime {
    private static final String MEMBERSHIP = "native_membership";
    private static final String STATES = "school_alarm_states";
    private static final String CLOCK = "school_server_clock";
    private static final String REVOKED = "revoked_membership";
    private static final String PUSH_REGISTRATION = "push_binding_registration";
    private static final String STATE_CHANGE = "native_state_change";

    private SchoolAlarmRuntime() { }

    /** Must be persisted before initiating HTTPS registration: a push may arrive first. */
    public static synchronized void setPushRegistration(Context context, Map<?, ?> values) {
        String request = PushBindingChallenge.uuid(values.get("requestId"));
        Object rawToken = values.get("token");
        JSONObject member = membership(context);
        if (!(rawToken instanceof String) || member == null || !PushRuntime.isEnabled(context)
                || !rawToken.equals(PushRuntime.deviceToken(context))) {
            throw new IllegalArgumentException("Push registration no longer matches this installation");
        }
        MembershipCredential identity = credential(member);
        PushRegistrationState previous = pushRegistration(context);
        if (previous != null && previous.sameRequest(request, (String) rawToken, identity)) return;
        writePushRegistration(context, new PushRegistrationState(request, (String) rawToken, identity));
    }

    /** A response for an earlier request cannot clear a newer pending registration. */
    public static synchronized void clearPushRegistration(Context context, String expectedRequestId) {
        if (expectedRequestId == null) {
            SecureSessionStore.remove(context, PUSH_REGISTRATION);
            PushEvents.changed();
            return;
        }
        PushBindingChallenge.uuid(expectedRequestId);
        PushRegistrationState pending = pushRegistration(context);
        if (pending != null && pending.canClear(expectedRequestId)) {
            SecureSessionStore.remove(context, PUSH_REGISTRATION);
            PushEvents.changed();
        }
    }

    /** This control message never touches alarms, delivery history, haptics or notification receipts. */
    static synchronized void receivePushRegistration(Context context, Map<String, ?> payload, long nowMillis) {
        if (!PushRuntime.isEnabled(context)) return;
        JSONObject member = membership(context);
        PushRegistrationState pending = pushRegistration(context);
        String currentPushToken = PushRuntime.deviceToken(context);
        if (member == null || pending == null || !pending.matches(credential(member), currentPushToken)) return;
        PushBindingChallenge challenge = PushBindingChallenge.parse(payload, nowMillis / 1000,
                BuildConfig.PUSH_BINDING_MAX_TTL_SECONDS, BuildConfig.PUSH_TEST_CLOCK_SKEW_SECONDS);
        PushRegistrationState updated = pending.receive(challenge, credential(member), currentPushToken);
        if (updated != pending) writePushRegistration(context, updated);
    }

    static synchronized Map<String, Object> pushRegistrationProof(Context context) {
        if (!PushRuntime.isEnabled(context)) return null;
        JSONObject member = membership(context);
        PushRegistrationState pending = pushRegistration(context);
        if (member == null || pending == null || !pending.hasCurrentProof(credential(member),
                PushRuntime.deviceToken(context), nowMillis(context) / 1000)) return null;
        Map<String, Object> proof = new LinkedHashMap<>();
        proof.put("requestId", pending.requestId);
        proof.put("nonce", pending.proof.nonce);
        return proof;
    }

    private static PushRegistrationState pushRegistration(Context context) {
        String raw = SecureSessionStore.read(context, PUSH_REGISTRATION);
        if (raw == null) return null;
        try {
            JSONObject saved = new JSONObject(raw);
            MembershipCredential identity = new MembershipCredential(saved.getString("deviceId"),
                    saved.getString("origin"), saved.getString("tokenDigest"), saved.getString("generation"));
            PushRegistrationState state = new PushRegistrationState(saved.getString("requestId"),
                    saved.getString("pushToken"), identity);
            JSONObject proof = saved.optJSONObject("proof");
            if (proof != null) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("type", PushBindingChallenge.TYPE);
                payload.put("request_id", state.requestId);
                payload.put("device_id", identity.deviceId);
                payload.put("nonce", proof.getString("nonce"));
                payload.put("issued_at", proof.getLong("issuedAt"));
                payload.put("expires_at", proof.getLong("expiresAt"));
                PushBindingChallenge challenge = PushBindingChallenge.parse(payload, proof.getLong("issuedAt"),
                        BuildConfig.PUSH_BINDING_MAX_TTL_SECONDS, BuildConfig.PUSH_TEST_CLOCK_SKEW_SECONDS);
                state = state.receive(challenge, identity, state.pushToken);
            }
            return state;
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IllegalStateException("Push registration could not be read");
        }
    }

    private static void writePushRegistration(Context context, PushRegistrationState state) {
        try {
            JSONObject saved = new JSONObject().put("requestId", state.requestId).put("pushToken", state.pushToken)
                    .put("deviceId", state.membership.deviceId).put("origin", state.membership.origin)
                    .put("tokenDigest", state.membership.tokenDigest).put("generation", state.membership.generation);
            if (state.proof != null) saved.put("proof", new JSONObject().put("nonce", state.proof.nonce)
                    .put("issuedAt", state.proof.issuedAt).put("expiresAt", state.proof.expiresAt));
            SecureSessionStore.write(context, PUSH_REGISTRATION, saved.toString());
            PushEvents.changed();
        } catch (JSONException invalid) {
            throw new IllegalStateException("Push registration could not be saved");
        }
    }

    public static synchronized void setMembership(Context context, Map<?, ?> values) {
        try {
            String schoolId = SchoolAlarmMessage.uuid(values.get("schoolId"));
            String deviceId = SchoolAlarmMessage.uuid(values.get("deviceId"));
            Object rawToken = values.get("apiToken");
            if (!(rawToken instanceof String) || !((String) rawToken).matches("[A-Za-z0-9_-]{43}")) {
                throw new IllegalArgumentException("Invalid installation credential");
            }
            String origin = origin(values.get("apiBaseUrl"));
            MembershipCredential incoming = MembershipCredential.authenticated(deviceId, origin, (String) rawToken, "");
            if (incoming.sameCredential(revoked(context))) {
                throw new IllegalStateException("This installation is no longer authorized");
            }
            JSONObject previous = membership(context);
            boolean sameCredential = previous != null && incoming.sameCredential(credential(previous));
            if (previous != null && !sameCredential) clearMembership(context);
            JSONObject membership = new JSONObject();
            membership.put("schoolId", schoolId).put("deviceId", deviceId)
                    .put("apiToken", rawToken).put("apiBaseUrl", origin)
                    .put("generation", sameCredential && !previous.optString("generation").isEmpty()
                            ? previous.getString("generation") : UUID.randomUUID().toString());
            SecureSessionStore.write(context, MEMBERSHIP, membership.toString());
            SecureSessionStore.remove(context, REVOKED);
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

    /** Only a 401 for the still-current authenticated request may revoke local membership. */
    public static synchronized boolean invalidateMembership(Context context, JSONObject expected) {
        if (!isCurrentMembership(context, expected)) return false;
        JSONObject current = membership(context);
        MembershipCredential identity = credential(current);
        try {
            JSONObject marker = new JSONObject().put("deviceId", identity.deviceId)
                    .put("origin", identity.origin).put("tokenDigest", identity.tokenDigest);
            // A durable tombstone prevents an in-flight UI save from restoring a rejected credential.
            SecureSessionStore.write(context, REVOKED, marker.toString());
            String rawSession = SecureSessionStore.read(context, "session");
            if (rawSession != null) {
                JSONObject session = new JSONObject(rawSession);
                if (session.has("apiToken") && identity.sameCredential(sessionCredential(session))) {
                    SecureSessionStore.remove(context, "session");
                }
            }
            // Disable unscoped self-tests as well; any earlier delivery completes before cleanup.
            PushRuntime.disableForRevocation(context);
            clearMembership(context);
            return true;
        } catch (JSONException invalid) {
            throw new IllegalStateException("Membership could not be invalidated");
        }
    }

    static synchronized boolean isCurrentMembership(Context context, JSONObject expected) {
        JSONObject current = membership(context);
        return current != null && credential(expected).sameGeneration(credential(current));
    }

    public static synchronized String revokedDeviceId(Context context) {
        MembershipCredential identity = revoked(context);
        return identity == null ? null : identity.deviceId;
    }

    public static synchronized String revokedApiBaseUrl(Context context) {
        MembershipCredential identity = revoked(context);
        return identity == null ? null : identity.origin;
    }

    public static synchronized void saveSession(Context context, String raw) {
        try {
            JSONObject session = new JSONObject(raw);
            if (session.has("apiToken") && sessionCredential(session).sameCredential(revoked(context))) {
                throw new IllegalStateException("This installation is no longer authorized");
            }
            SecureSessionStore.write(context, "session", raw);
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("Invalid session");
        }
    }

    public static synchronized String loadSession(Context context) {
        String raw = SecureSessionStore.read(context, "session");
        if (raw == null) return null;
        try {
            JSONObject session = new JSONObject(raw);
            if (session.has("apiToken") && sessionCredential(session).sameCredential(revoked(context))) {
                SecureSessionStore.remove(context, "session");
                String rawMembership = SecureSessionStore.read(context, MEMBERSHIP);
                if (rawMembership != null
                        && sessionCredential(session).sameCredential(credential(new JSONObject(rawMembership)))) {
                    clearMembership(context);
                }
                return null;
            }
            return raw;
        } catch (JSONException invalid) {
            throw new IllegalStateException("Session could not be read");
        }
    }

    private static MembershipCredential sessionCredential(JSONObject session) throws JSONException {
        return MembershipCredential.authenticated(session.getString("deviceId"),
                session.getString("origin"), session.getString("apiToken"), "");
    }

    private static MembershipCredential credential(JSONObject membership) {
        return MembershipCredential.authenticated(membership.optString("deviceId"),
                membership.optString("apiBaseUrl"), membership.optString("apiToken"),
                membership.optString("generation"));
    }

    private static MembershipCredential revoked(Context context) {
        String raw = SecureSessionStore.read(context, REVOKED);
        if (raw == null) return null;
        try {
            JSONObject marker = new JSONObject(raw);
            return new MembershipCredential(marker.getString("deviceId"), marker.getString("origin"),
                    marker.getString("tokenDigest"), "");
        } catch (JSONException invalid) {
            throw new IllegalStateException("Revocation state could not be read");
        }
    }

    public static synchronized void clearMembership(Context context) {
        pl.schoolalarm.mobile.notifications.AlarmPlaybackService.stopAll(context);
        SecureSessionStore.remove(context, PUSH_REGISTRATION);
        AlarmNotificationService notifications = new AlarmNotificationService(context);
        notifications.cancelTest();
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        if (vibrator != null) vibrator.cancel();
        JSONArray states = states(context);
        for (int index = 0; index < states.length(); index++) {
            JSONObject state = states.optJSONObject(index);
            if (state != null) notifications.clearSchoolAlarm(state.optString("alarmId"));
        }
        SecureSessionStore.remove(context, MEMBERSHIP);
        SecureSessionStore.remove(context, STATES);
        SecureSessionStore.remove(context, CLOCK);
        SecureSessionStore.remove(context, STATE_CHANGE);
        NotificationReceiptJobService.clear(context);
        PushEvents.changed();
    }

    /** Persist a scoped hint for the next foreground subscription, without changing authorization. */
    static synchronized void receiveStateChange(Context context, Map<String, ?> payload, long nowMillis) {
        if (!PushRuntime.isEnabled(context)) return;
        JSONObject member = membership(context);
        if (member == null) return;
        PushStateChangeMessage message = PushStateChangeMessage.parse(payload, nowMillis / 1000,
                BuildConfig.PUSH_TEST_MAX_TTL_SECONDS, BuildConfig.PUSH_TEST_CLOCK_SKEW_SECONDS);
        if (!message.targets(member.optString("deviceId"), member.optString("schoolId"))) return;
        try {
            JSONObject saved = currentStateChange(context, member);
            PushDeliveryHistory history = new PushDeliveryHistory(saved == null ? "" : saved.optString("history"),
                    nowMillis / 1000, BuildConfig.PUSH_TEST_HISTORY_LIMIT);
            if (!history.claim(message.eventId, message.expiresAt, nowMillis / 1000,
                    BuildConfig.PUSH_TEST_HISTORY_LIMIT)) return;
            MembershipCredential identity = credential(member);
            JSONObject updated = new JSONObject().put("eventId", message.eventId)
                    .put("schoolId", message.schoolId).put("deviceId", identity.deviceId)
                    .put("origin", identity.origin).put("tokenDigest", identity.tokenDigest)
                    .put("generation", identity.generation).put("history", history.serialize());
            SecureSessionStore.write(context, STATE_CHANGE, updated.toString());
            PushEvents.changed();
        } catch (JSONException invalid) {
            throw new IllegalStateException("State change hint could not be saved");
        }
    }

    static synchronized String lastStateChangeEventId(Context context) {
        JSONObject member = membership(context);
        JSONObject saved = member == null ? null : currentStateChange(context, member);
        return saved == null ? null : saved.optString("eventId", null);
    }

    private static JSONObject currentStateChange(Context context, JSONObject member) {
        String raw = SecureSessionStore.read(context, STATE_CHANGE);
        if (raw == null) return null;
        try {
            JSONObject saved = new JSONObject(raw);
            MembershipCredential identity = new MembershipCredential(saved.getString("deviceId"),
                    saved.getString("origin"), saved.getString("tokenDigest"), saved.getString("generation"));
            return identity.sameGeneration(credential(member))
                    && saved.getString("schoolId").equals(member.getString("schoolId")) ? saved : null;
        } catch (JSONException invalid) {
            throw new IllegalStateException("State change hint could not be read");
        }
    }

    public static synchronized JSONObject membership(Context context) {
        String raw = SecureSessionStore.read(context, MEMBERSHIP);
        if (raw == null) return null;
        try {
            JSONObject membership = new JSONObject(raw);
            if (credential(membership).sameCredential(revoked(context))) return null;
            if (membership.optString("generation").isEmpty()) {
                // Upgrade older persisted memberships before any background request captures them.
                membership.put("generation", UUID.randomUUID().toString());
                SecureSessionStore.write(context, MEMBERSHIP, membership.toString());
            }
            return membership;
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
        PushEvents.changed();
        String status = incoming.getString("status");
        boolean posted = false;
        String delivery = "state_updated";
        boolean historicalCancellation = "SYNC".equals(source) && "CANCELLED".equals(status)
                && (existing == null || !"ACTIVE".equals(existing.optString("status"))
                || incoming.isNull("cancelledAt") || Instant.parse(incoming.getString("cancelledAt"))
                .isBefore(Instant.ofEpochMilli(now).minusSeconds(BuildConfig.PUSH_TEST_MAX_TTL_SECONDS)));
        if (historicalCancellation) {
            // A historical cancellation stays silent but must still cancel queued/playing audio.
            new AlarmNotificationService(context).clearSchoolAlarm(incoming.getString("alarmId"));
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
        PushEvents.changed();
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
