package pl.schoolalarm.backend.repository;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.model.MobileStatePushJob;

@Repository
public class MobileStatePushRepository {
    private final JdbcTemplate jdbc;

    public MobileStatePushRepository(JdbcTemplate jdbc, PushOutboxProperties properties) {
        this.jdbc = new JdbcTemplate(Objects.requireNonNull(jdbc.getDataSource()));
        this.jdbc.setQueryTimeout(Math.toIntExact(properties.getQueryTimeout().toSeconds()));
    }

    /** The caller holds the school/device locks used by all membership and route mutations. */
    public List<Target> targets(UUID school, UUID device) {
        return jdbc.query("""
                SELECT d.id, d.school_id, e.token FROM devices d
                JOIN platforms platform ON platform.id = d.platform_id
                JOIN push_endpoints e ON e.device_id = d.id AND e.active
                JOIN push_providers p ON p.id = e.provider_id AND p.name = 'PUSHY'
                WHERE d.school_id = ? AND (?::uuid IS NULL OR d.id = ?)
                    AND platform.code = 'ANDROID' AND d.api_token_hash IS NOT NULL
                ORDER BY d.id
                """, (row, index) -> new Target(row.getObject("id", UUID.class),
                        row.getObject("school_id", UUID.class), row.getString("token")), school, device, device);
    }

    public void enqueue(UUID eventId, Target target, String encryptedToken, Instant issuedAt, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO mobile_state_outbox (id, device_id, school_id, encrypted_token, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, eventId, target.deviceId(), target.schoolId(), encryptedToken,
                OffsetDateTime.ofInstant(issuedAt, java.time.ZoneOffset.UTC),
                OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC));
    }

    @Transactional
    public void recover(int maxAttempts) {
        jdbc.update("""
                UPDATE mobile_state_outbox SET status = 'EXPIRED', encrypted_token = NULL,
                    locked_until = NULL, lock_token = NULL, last_error = 'EXPIRED'
                WHERE status IN ('PENDING', 'PROCESSING') AND expires_at <= clock_timestamp()
                """);
        jdbc.update("""
                UPDATE mobile_state_outbox SET
                    status = CASE WHEN attempt_count >= ? THEN 'FAILED' ELSE 'PENDING' END,
                    encrypted_token = CASE WHEN attempt_count >= ? THEN NULL ELSE encrypted_token END,
                    locked_until = NULL, lock_token = NULL, next_attempt_at = clock_timestamp(), last_error = 'LEASE_EXPIRED'
                WHERE status = 'PROCESSING' AND locked_until <= clock_timestamp()
                """, maxAttempts, maxAttempts);
        jdbc.update("""
                UPDATE mobile_state_outbox SET status = 'FAILED', encrypted_token = NULL, last_error = 'ATTEMPT_LIMIT'
                WHERE status = 'PENDING' AND attempt_count >= ?
                """, maxAttempts);
    }

    @Transactional
    public Optional<MobileStatePushJob> claimNext(Duration lease, int maxAttempts) {
        return jdbc.query("""
                WITH candidate AS (
                    SELECT id FROM mobile_state_outbox
                    WHERE status = 'PENDING' AND next_attempt_at <= clock_timestamp()
                        AND expires_at > clock_timestamp() AND attempt_count < ?
                    ORDER BY next_attempt_at, created_at, id FOR UPDATE SKIP LOCKED LIMIT 1
                )
                UPDATE mobile_state_outbox o SET status = 'PROCESSING', attempt_count = attempt_count + 1,
                    lock_token = ?, locked_until = clock_timestamp() + (? * INTERVAL '1 millisecond')
                FROM candidate c WHERE o.id = c.id RETURNING o.*
                """, (row, index) -> new MobileStatePushJob(row.getObject("id", UUID.class),
                        row.getObject("device_id", UUID.class), row.getObject("school_id", UUID.class),
                        row.getString("encrypted_token"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                        row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                        row.getObject("lock_token", UUID.class), row.getInt("attempt_count")),
                maxAttempts, UUID.randomUUID(), lease.toMillis()).stream().findFirst();
    }

    public boolean complete(MobileStatePushJob job, String error, boolean retryable, Duration delay, int maxAttempts) {
        return jdbc.update("""
                UPDATE mobile_state_outbox SET
                    status = CASE WHEN expires_at <= clock_timestamp() THEN 'EXPIRED'
                        WHEN ?::varchar IS NULL THEN 'ACCEPTED'
                        WHEN ? AND attempt_count < ? THEN 'PENDING' ELSE 'FAILED' END,
                    encrypted_token = CASE WHEN ?::varchar IS NOT NULL AND ? AND attempt_count < ?
                        AND expires_at > clock_timestamp() THEN encrypted_token ELSE NULL END,
                    next_attempt_at = clock_timestamp() + (? * INTERVAL '1 millisecond'),
                    locked_until = NULL, lock_token = NULL, last_error = ?
                WHERE id = ? AND lock_token = ? AND status = 'PROCESSING' AND locked_until > clock_timestamp()
                """, error, retryable, maxAttempts, error, retryable, maxAttempts, delay.toMillis(), error,
                job.id(), job.lockToken()) == 1;
    }

    public boolean isSendable(MobileStatePushJob job) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM mobile_state_outbox WHERE id = ? AND lock_token = ?
                    AND status = 'PROCESSING' AND locked_until > clock_timestamp() AND expires_at > clock_timestamp())
                """, Boolean.class, job.id(), job.lockToken()));
    }

    public record Target(UUID deviceId, UUID schoolId, String token) {
        @Override public String toString() { return "Target[deviceId=" + deviceId + ", token=REDACTED]"; }
    }
}
