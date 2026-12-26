package pl.schoolalarm.backend.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.model.PushTestRecord;
import pl.schoolalarm.backend.config.PushOutboxProperties;

@Repository
public class PushOutboxRepository implements PushQueueSchedule {
    private static final String TEST_MESSAGE = "Alarm testowy — to tylko próba.";
    private static final String TEST_COLUMNS = "o.id, o.status, o.created_at, o.expires_at, o.attempt_count, o.last_error ";
    private final JdbcTemplate jdbc;

    public PushOutboxRepository(JdbcTemplate jdbc, PushOutboxProperties properties) {
        // Keep the shared data source/transactions, but bound this worker's statements independently.
        this.jdbc = new JdbcTemplate(Objects.requireNonNull(jdbc.getDataSource()));
        this.jdbc.setQueryTimeout(Math.toIntExact(properties.getQueryTimeout().toSeconds()));
    }

    public PushTestRecord enqueueTest(UUID endpointId, UUID requestId, Duration ttl) {
        jdbc.update("""
                WITH timing AS (SELECT date_trunc('second', clock_timestamp()) AS issued)
                INSERT INTO notification_outbox
                    (push_endpoint_id, event_type, message, request_id, created_at, expires_at)
                SELECT ?, 'TEST', ?, ?, issued, issued + (? * INTERVAL '1 millisecond') FROM timing
                ON CONFLICT (push_endpoint_id, request_id) WHERE event_type = 'TEST' DO NOTHING
                """, endpointId, TEST_MESSAGE, requestId, ttl.toMillis());
        return findExistingTest(endpointId, requestId)
                .orElseThrow(() -> new IllegalStateException("Queued push test could not be read"));
    }

    public Optional<PushTestRecord> findExistingTest(UUID endpointId, UUID requestId) {
        return jdbc.query("SELECT " + TEST_COLUMNS + """
                FROM notification_outbox o
                WHERE o.push_endpoint_id = ? AND o.request_id = ? AND o.event_type = 'TEST'
                """, this::mapTest, endpointId, requestId).stream().findFirst();
    }

    public Optional<PushTestRecord> findExistingDeviceTest(UUID deviceId, UUID requestId) {
        return jdbc.query("SELECT " + TEST_COLUMNS + """
                FROM notification_outbox o JOIN push_endpoints e ON e.id = o.push_endpoint_id
                WHERE e.device_id = ? AND o.request_id = ? AND o.event_type = 'TEST'
                ORDER BY o.created_at, o.id LIMIT 1
                """, this::mapTest, deviceId, requestId).stream().findFirst();
    }

    public Optional<PushTestRecord> findTest(UUID deviceId, UUID eventId) {
        return jdbc.query("SELECT " + TEST_COLUMNS + """
                FROM notification_outbox o JOIN push_endpoints e ON e.id = o.push_endpoint_id
                WHERE e.device_id = ? AND o.id = ? AND o.event_type = 'TEST'
                """, this::mapTest, deviceId, eventId).stream().findFirst();
    }

    public void skipPendingForEndpoint(UUID endpointId) {
        jdbc.update("""
                UPDATE notification_outbox SET status = 'SKIPPED', locked_until = NULL,
                    lock_token = NULL, last_error = 'ENDPOINT_DISABLED'
                WHERE push_endpoint_id = ?
                    AND (status = 'PENDING' OR (status = 'PROCESSING' AND locked_until <= clock_timestamp()))
                """, endpointId);
    }

    @Override
    public Optional<Duration> nextWakeDelay() {
        return jdbc.query("""
                WITH next_wake AS (
                    SELECT min(least(
                        CASE WHEN status = 'PENDING' THEN next_attempt_at ELSE locked_until END,
                        expires_at
                    )) AS due_at
                    FROM (
                        SELECT status, next_attempt_at, locked_until, expires_at FROM notification_outbox
                            WHERE status IN ('PENDING', 'PROCESSING')
                        UNION ALL
                        SELECT status, next_attempt_at, locked_until, expires_at FROM mobile_state_outbox
                            WHERE status IN ('PENDING', 'PROCESSING')
                    ) jobs
                    WHERE status IN ('PENDING', 'PROCESSING')
                ), timing AS MATERIALIZED (
                    SELECT clock_timestamp() AS now
                )
                SELECT greatest(0, ceil(extract(epoch FROM (next_wake.due_at - timing.now)) * 1000000))
                    ::bigint AS delay_micros
                FROM next_wake CROSS JOIN timing
                WHERE next_wake.due_at IS NOT NULL
                """, (row, index) -> Duration.of(row.getLong("delay_micros"), ChronoUnit.MICROS))
                .stream().findFirst();
    }

    @Transactional
    public void recoverExpiredJobs(int maxAttempts) {
        jdbc.update("""
                UPDATE notification_outbox SET status = 'EXPIRED', locked_until = NULL,
                    lock_token = NULL, last_error = 'EXPIRED'
                WHERE status IN ('PENDING', 'PROCESSING')
                    AND expires_at <= clock_timestamp()
                """);
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SKIPPED', locked_until = NULL,
                    lock_token = NULL, last_error = 'ENDPOINT_DISABLED'
                WHERE (o.status = 'PENDING' OR (o.status = 'PROCESSING' AND o.locked_until <= clock_timestamp()))
                    AND NOT EXISTS (
                        SELECT 1 FROM push_endpoints e
                        JOIN push_providers p ON p.id = e.provider_id
                        JOIN devices d ON d.id = e.device_id
                        JOIN platforms platform ON platform.id = d.platform_id
                        JOIN roles r ON r.id = d.role_id
                        LEFT JOIN persons person ON person.id = d.person_id AND person.school_id = d.school_id
                        LEFT JOIN alarm_history h ON h.id = o.alarm_history_id
                        WHERE e.id = o.push_endpoint_id AND e.active AND p.name = 'PUSHY'
                            AND d.api_token_hash IS NOT NULL AND platform.code = 'ANDROID'
                            AND r.code IN ('STUDENT', 'TEACHER')
                            AND (r.code <> 'TEACHER' OR person.id IS NOT NULL)
                            AND (o.event_type = 'TEST' OR (h.school_id = d.school_id
                                AND ((o.event_type = 'START' AND h.cancelled_at IS NULL
                                    AND h.expires_at > clock_timestamp() AND h.revision = 1)
                                    OR (o.event_type = 'CANCEL' AND h.cancelled_at IS NOT NULL AND h.revision = 2))))
                    )
                """);
        jdbc.update("""
                UPDATE notification_outbox SET
                    status = CASE WHEN attempt_count >= ? THEN 'FAILED' ELSE 'PENDING' END,
                    locked_until = NULL, lock_token = NULL, next_attempt_at = clock_timestamp(),
                    last_error = 'LEASE_EXPIRED'
                WHERE status = 'PROCESSING' AND locked_until <= clock_timestamp()
                """, maxAttempts);
        jdbc.update("""
                UPDATE notification_outbox SET status = 'FAILED', last_error = 'ATTEMPT_LIMIT'
                WHERE status = 'PENDING' AND attempt_count >= ?
                """, maxAttempts);
    }

    @Transactional
    public Optional<PushOutboxJob> claimNext(Duration lease, int maxAttempts) {
        UUID lockToken = UUID.randomUUID();
        return jdbc.query("""
                WITH candidate AS (
                    SELECT o.id FROM notification_outbox o
                    JOIN push_endpoints e ON e.id = o.push_endpoint_id
                    JOIN push_providers p ON p.id = e.provider_id
                    JOIN devices d ON d.id = e.device_id
                    JOIN platforms platform ON platform.id = d.platform_id
                    JOIN roles r ON r.id = d.role_id
                    LEFT JOIN persons person ON person.id = d.person_id AND person.school_id = d.school_id
                    LEFT JOIN alarm_history h ON h.id = o.alarm_history_id
                    WHERE o.status = 'PENDING'
                        AND o.next_attempt_at <= clock_timestamp() AND o.expires_at > clock_timestamp()
                        AND o.attempt_count < ? AND e.active AND p.name = 'PUSHY'
                        AND d.api_token_hash IS NOT NULL AND platform.code = 'ANDROID'
                        AND r.code IN ('STUDENT', 'TEACHER')
                        AND (r.code <> 'TEACHER' OR person.id IS NOT NULL)
                        AND (o.event_type = 'TEST' OR (h.school_id = d.school_id
                            AND ((o.event_type = 'START' AND h.cancelled_at IS NULL
                                AND h.expires_at > clock_timestamp() AND h.revision = 1)
                                OR (o.event_type = 'CANCEL' AND h.cancelled_at IS NOT NULL AND h.revision = 2))))
                    ORDER BY (o.event_type = 'CANCEL') DESC, o.next_attempt_at, o.created_at, o.id
                    FOR UPDATE OF o SKIP LOCKED LIMIT 1
                )
                UPDATE notification_outbox o
                SET status = 'PROCESSING', attempt_count = attempt_count + 1, lock_token = ?,
                    locked_until = clock_timestamp() + (? * INTERVAL '1 millisecond')
                FROM candidate c, push_endpoints e
                WHERE o.id = c.id AND e.id = o.push_endpoint_id
                RETURNING o.id, o.push_endpoint_id, e.token, o.message, o.created_at,
                    o.expires_at, o.lock_token, o.attempt_count, o.event_type,
                    coalesce(o.event_id, o.id) AS event_id, o.alarm_history_id, o.alarm_revision,
                    (SELECT h.school_id FROM alarm_history h WHERE h.id = o.alarm_history_id) AS school_id,
                    (SELECT h.expires_at FROM alarm_history h WHERE h.id = o.alarm_history_id) AS alarm_expires_at
                """, this::mapJob, maxAttempts, lockToken, lease.toMillis()).stream().findFirst();
    }

    public boolean isSendable(PushOutboxJob job) {
        Boolean valid = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM notification_outbox o
                    JOIN push_endpoints e ON e.id = o.push_endpoint_id
                    JOIN push_providers p ON p.id = e.provider_id
                    JOIN devices d ON d.id = e.device_id
                    JOIN platforms platform ON platform.id = d.platform_id
                    JOIN roles r ON r.id = d.role_id
                    LEFT JOIN persons person ON person.id = d.person_id AND person.school_id = d.school_id
                    LEFT JOIN alarm_history h ON h.id = o.alarm_history_id
                    WHERE o.id = ? AND o.lock_token = ? AND o.status = 'PROCESSING'
                        AND o.locked_until > clock_timestamp() AND o.expires_at > clock_timestamp()
                        AND e.active AND e.token = ? AND p.name = 'PUSHY' AND d.api_token_hash IS NOT NULL
                        AND platform.code = 'ANDROID'
                        AND r.code IN ('STUDENT', 'TEACHER')
                        AND (r.code <> 'TEACHER' OR person.id IS NOT NULL)
                        AND (o.event_type = 'TEST' OR (h.school_id = d.school_id
                            AND ((o.event_type = 'START' AND h.cancelled_at IS NULL
                                AND h.expires_at > clock_timestamp() AND h.revision = 1)
                                OR (o.event_type = 'CANCEL' AND h.cancelled_at IS NOT NULL AND h.revision = 2))))
                )
                """, Boolean.class, job.id(), job.lockToken(), job.token());
        return Boolean.TRUE.equals(valid);
    }

    public boolean accept(PushOutboxJob job, String providerMessageId) {
        return jdbc.update("""
                UPDATE notification_outbox SET status = 'ACCEPTED', accepted_at = clock_timestamp(),
                    provider_message_id = ?, locked_until = NULL, lock_token = NULL, last_error = NULL
                WHERE id = ? AND lock_token = ? AND status = 'PROCESSING' AND locked_until > clock_timestamp()
                """, providerMessageId, job.id(), job.lockToken()) == 1;
    }

    public boolean fail(PushOutboxJob job, String code, boolean retryable, Duration delay, int maxAttempts) {
        return jdbc.update("""
                UPDATE notification_outbox SET
                    status = CASE WHEN expires_at <= clock_timestamp() THEN 'EXPIRED'
                                  WHEN ? AND attempt_count < ? THEN 'PENDING' ELSE 'FAILED' END,
                    next_attempt_at = clock_timestamp() + (? * INTERVAL '1 millisecond'),
                    locked_until = NULL, lock_token = NULL, last_error = ?
                WHERE id = ? AND lock_token = ? AND status = 'PROCESSING' AND locked_until > clock_timestamp()
                """, retryable, maxAttempts, delay.toMillis(), code, job.id(), job.lockToken()) == 1;
    }

    public void skip(PushOutboxJob job) {
        jdbc.update("""
                UPDATE notification_outbox SET
                    status = CASE WHEN expires_at <= clock_timestamp() THEN 'EXPIRED' ELSE 'SKIPPED' END,
                    locked_until = NULL, lock_token = NULL,
                    last_error = CASE WHEN expires_at <= clock_timestamp() THEN 'EXPIRED' ELSE 'ENDPOINT_DISABLED' END
                WHERE id = ? AND lock_token = ? AND status = 'PROCESSING' AND locked_until > clock_timestamp()
                """, job.id(), job.lockToken());
    }

    private PushTestRecord mapTest(ResultSet row, int index) throws SQLException {
        return new PushTestRecord(row.getObject("id", UUID.class), row.getString("status"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getInt("attempt_count"), row.getString("last_error"));
    }

    private PushOutboxJob mapJob(ResultSet row, int index) throws SQLException {
        return new PushOutboxJob(row.getObject("id", UUID.class), row.getObject("push_endpoint_id", UUID.class),
                row.getString("token"), row.getString("message"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getObject("lock_token", UUID.class), row.getInt("attempt_count"), row.getString("event_type"),
                row.getObject("event_id", UUID.class), row.getObject("alarm_history_id", UUID.class),
                row.getObject("school_id", UUID.class), row.getInt("alarm_revision"),
                row.getObject("alarm_expires_at", OffsetDateTime.class) == null ? null
                        : row.getObject("alarm_expires_at", OffsetDateTime.class).toInstant());
    }
}
