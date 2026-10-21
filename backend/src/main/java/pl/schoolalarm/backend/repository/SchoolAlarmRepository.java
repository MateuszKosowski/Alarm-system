package pl.schoolalarm.backend.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.dto.SchoolAlarmCommandResponse;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.SchoolAlarmRecord;
import pl.schoolalarm.backend.service.PushApiException;

@Repository
public class SchoolAlarmRepository {
    private final JdbcTemplate jdbc;
    private static final String COLUMNS = """
            h.id, h.school_id, h.start_event_id, h.cancel_event_id, h.revision, h.message,
            h.started_at, h.expires_at, h.cancelled_at, h.triggered_by_name,
            CASE WHEN h.cancelled_at IS NOT NULL THEN 'CANCELLED'
                 WHEN h.expires_at <= ? THEN 'EXPIRED' ELSE 'ACTIVE' END AS alarm_status
            """;

    public SchoolAlarmRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Instant now() {
        return jdbc.queryForObject("SELECT date_trunc('second', clock_timestamp())", OffsetDateTime.class).toInstant();
    }

    /** Locking the installation serializes commands with leave and routing-token changes. */
    public void lockTeacher(DeviceRecord device) {
        List<String> roles = jdbc.query("""
                SELECT r.code FROM devices d JOIN roles r ON r.id = d.role_id
                WHERE d.id = ? AND d.school_id = ? AND d.api_token_hash IS NOT NULL FOR UPDATE OF d
                """, (row, index) -> row.getString("code"), device.id(), device.schoolId());
        if (roles.isEmpty()) throw new PushApiException(401, "UNAUTHORIZED", "Wymagany jest poprawny token urządzenia.");
        if (!"TEACHER".equals(roles.getFirst())) {
            throw new PushApiException(403, "ALARM_PERMISSION_REQUIRED", "Tylko nauczyciel może zarządzać alarmem.");
        }
    }

    public void lockMember(UUID deviceId) {
        if (jdbc.query("SELECT id FROM devices WHERE id = ? AND api_token_hash IS NOT NULL FOR UPDATE",
                (row, index) -> row.getObject(1), deviceId).isEmpty()) {
            throw new PushApiException(401, "UNAUTHORIZED", "Dostęp tej instalacji został zakończony.");
        }
    }

    public void lockSchool(UUID schoolId) {
        if (jdbc.query("SELECT id FROM schools WHERE id = ? FOR UPDATE", (row, index) -> row.getObject(1), schoolId).isEmpty()) {
            throw new PushApiException(401, "UNAUTHORIZED", "Dostęp tej instalacji został zakończony.");
        }
    }

    public Optional<ExistingCommand> command(UUID deviceId, UUID requestId) {
        return jdbc.query("""
                SELECT action, alarm_id, event_id, status, revision, queued_recipients, expires_at
                FROM school_alarm_commands WHERE device_id = ? AND request_id = ?
                """, (row, index) -> new ExistingCommand(row.getString("action"),
                new SchoolAlarmCommandResponse(row.getObject("alarm_id", UUID.class),
                        row.getObject("event_id", UUID.class), row.getString("status"), row.getInt("revision"),
                        row.getInt("queued_recipients"), instant(row, "expires_at"))), deviceId, requestId)
                .stream().findFirst();
    }

    public void saveCommand(UUID deviceId, UUID requestId, String action, SchoolAlarmCommandResponse response) {
        jdbc.update("""
                INSERT INTO school_alarm_commands
                    (device_id, request_id, action, alarm_id, event_id, status, revision, queued_recipients, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, deviceId, requestId, action, response.alarmId(), response.eventId(), response.status(),
                response.revision(), response.queuedRecipients(), timestamp(response.expiresAt()));
    }

    /** A durable token bucket refills one token per configured interval, rather than resetting a window. */
    public void consume(UUID deviceId, String action, int capacity, Duration refill) {
        jdbc.update("""
                INSERT INTO school_alarm_rate_limits (device_id, action, tokens, refilled_at)
                VALUES (?, ?, ?, clock_timestamp()) ON CONFLICT DO NOTHING
                """, deviceId, action, capacity);
        double available = jdbc.queryForObject("""
                SELECT least(?, tokens + greatest(0, extract(epoch FROM (clock_timestamp() - refilled_at))) / ?)
                FROM school_alarm_rate_limits WHERE device_id = ? AND action = ? FOR UPDATE
                """, Double.class, capacity, refill.toSeconds(), deviceId, action);
        if (available < 1) {
            throw new PushApiException(429, "ALARM_RATE_LIMITED", "Poczekaj przed kolejną zmianą alarmu.",
                    Math.max(1, (long) Math.ceil((1 - available) * refill.toSeconds())));
        }
        jdbc.update("""
                UPDATE school_alarm_rate_limits SET tokens = ?, refilled_at = clock_timestamp()
                WHERE device_id = ? AND action = ?
                """, available - 1, deviceId, action);
    }

    public boolean hasActiveTest(UUID schoolId, Instant now) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM alarm_history h JOIN alarm_categories c ON c.id = h.alarm_category_id
                WHERE h.school_id = ? AND c.system_code = 'SCHOOL_TEST'
                    AND h.cancelled_at IS NULL AND h.expires_at > ?)
                """, Boolean.class, schoolId, timestamp(now)));
    }

    public UUID createTest(DeviceRecord device, UUID eventId, Instant started, Instant expiry) {
        return jdbc.queryForObject("""
                INSERT INTO alarm_history
                    (school_id, alarm_category_id, message, triggered_by_device_id, started_at, expires_at,
                     start_event_id, triggered_by_name)
                SELECT ?, c.id, c.message, ?, ?, ?, ?, p.first_name || ' ' || p.last_name
                FROM alarm_categories c JOIN devices d ON d.id = ?
                JOIN persons p ON p.id = d.person_id AND p.school_id = d.school_id
                WHERE c.system_code = 'SCHOOL_TEST'
                RETURNING id
                """, UUID.class, device.schoolId(), device.id(), timestamp(started), timestamp(expiry), eventId,
                device.id());
    }

    public Optional<SchoolAlarmRecord> lockAlarm(UUID schoolId, UUID alarmId, Instant now) {
        return jdbc.query("SELECT " + COLUMNS + " FROM alarm_history h WHERE h.school_id = ? AND h.id = ? FOR UPDATE",
                this::map, timestamp(now), schoolId, alarmId).stream().findFirst();
    }

    public void cancel(UUID alarmId, UUID eventId, UUID deviceId, Instant time) {
        jdbc.update("""
                UPDATE alarm_history SET cancelled_at = ?, cancelled_by_device_id = ?, cancel_event_id = ?, revision = 2
                WHERE id = ? AND cancelled_at IS NULL
                """, timestamp(time), deviceId, eventId, alarmId);
        // Clearing even an active lease prevents an obsolete HTTP completion from committing acceptance.
        jdbc.update("""
                UPDATE notification_outbox SET status = 'SKIPPED', locked_until = NULL, lock_token = NULL,
                    last_error = 'ALARM_CANCELLED'
                WHERE alarm_history_id = ? AND event_type = 'START' AND status IN ('PENDING', 'PROCESSING')
                """, alarmId);
    }

    public int enqueue(UUID schoolId, UUID alarmId, UUID eventId, String eventType, int revision,
            String message, Instant issuedAt, Instant expiresAt) {
        return jdbc.update("""
                INSERT INTO notification_outbox
                    (alarm_history_id, push_endpoint_id, event_type, event_id, alarm_revision, message,
                     created_at, expires_at)
                SELECT ?, e.id, ?, ?, ?, ?, ?, ?
                FROM push_endpoints e JOIN push_providers p ON p.id = e.provider_id
                JOIN devices d ON d.id = e.device_id JOIN platforms platform ON platform.id = d.platform_id
                JOIN roles r ON r.id = d.role_id
                LEFT JOIN persons person ON person.id = d.person_id AND person.school_id = d.school_id
                WHERE e.active AND p.name = 'PUSHY' AND d.school_id = ? AND d.api_token_hash IS NOT NULL
                    AND platform.code = 'ANDROID' AND r.code IN ('STUDENT', 'TEACHER')
                    AND (r.code <> 'TEACHER' OR person.id IS NOT NULL)
                ON CONFLICT (alarm_history_id, push_endpoint_id, event_type) DO NOTHING
                """, alarmId, eventType, eventId, revision, message, timestamp(issuedAt), timestamp(expiresAt), schoolId);
    }

    public int recipientCount(UUID alarmId, String type) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM notification_outbox WHERE alarm_history_id = ? AND event_type = ?
                """, Integer.class, alarmId, type);
    }

    public List<SchoolAlarmRecord> status(UUID schoolId, Instant now, Instant tombstonesSince, int recentLimit) {
        return jdbc.query("""
                WITH selected AS (
                    SELECT id FROM alarm_history WHERE school_id = ? AND cancelled_at IS NULL AND expires_at > ?
                    UNION
                    SELECT id FROM alarm_history WHERE school_id = ? AND (cancelled_at IS NOT NULL OR expires_at <= ?)
                        AND coalesce(cancelled_at, expires_at) >= ?
                    UNION
                    (SELECT id FROM alarm_history WHERE school_id = ? AND (cancelled_at IS NOT NULL OR expires_at <= ?)
                     ORDER BY coalesce(cancelled_at, expires_at) DESC, id DESC LIMIT ?)
                )
                """ + "SELECT " + COLUMNS + """
                 FROM alarm_history h JOIN selected s ON s.id = h.id
                ORDER BY (h.cancelled_at IS NULL AND h.expires_at > ?) DESC, h.started_at DESC, h.id DESC
                """, this::map, schoolId, timestamp(now), schoolId, timestamp(now), timestamp(tombstonesSince),
                schoolId, timestamp(now), recentLimit, timestamp(now), timestamp(now));
    }

    public boolean canAcknowledge(DeviceRecord device, UUID eventId, String source) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM notification_outbox o JOIN push_endpoints e ON e.id = o.push_endpoint_id
                    WHERE e.device_id = ? AND coalesce(o.event_id, o.id) = ?
                ) OR (? = 'SYNC' AND EXISTS (
                    SELECT 1 FROM alarm_history h WHERE h.school_id = ? AND (h.start_event_id = ? OR h.cancel_event_id = ?)
                ))
                """, Boolean.class, device.id(), eventId, source, device.schoolId(), eventId, eventId));
    }

    public void receipt(UUID deviceId, UUID eventId, String source, String stage) {
        jdbc.update("""
                INSERT INTO notification_receipts (device_id, event_id, source, stage) VALUES (?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, deviceId, eventId, source, stage);
    }

    private SchoolAlarmRecord map(ResultSet row, int index) throws SQLException {
        Instant cancelled = instant(row, "cancelled_at");
        return new SchoolAlarmRecord(row.getObject("id", UUID.class),
                row.getObject(cancelled == null ? "start_event_id" : "cancel_event_id", UUID.class),
                row.getObject("school_id", UUID.class), row.getString("alarm_status"), row.getInt("revision"),
                row.getString("message"), instant(row, "started_at"), instant(row, "expires_at"), cancelled,
                row.getString("triggered_by_name"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) { return value.atOffset(java.time.ZoneOffset.UTC); }

    public record ExistingCommand(String action, SchoolAlarmCommandResponse response) { }
}
