package pl.schoolalarm.backend.repository;

import java.nio.ByteBuffer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pl.schoolalarm.backend.config.PushBindingProperties;
import pl.schoolalarm.backend.config.PushOutboxProperties;

@Repository
public class PushBindingRepository implements PushQueueSchedule {
    private final JdbcTemplate jdbc;
    private final PushBindingProperties properties;

    public PushBindingRepository(JdbcTemplate jdbc, PushBindingProperties properties, PushOutboxProperties outbox) {
        this.jdbc = new JdbcTemplate(java.util.Objects.requireNonNull(jdbc.getDataSource()));
        this.jdbc.setQueryTimeout(Math.toIntExact(outbox.getQueryTimeout().toSeconds()));
        this.properties = properties;
    }

    /** This lock precedes schools/devices. Its only users are initiation and confirmation. */
    public void lockToken(String hash) {
        long key = ByteBuffer.wrap(HexFormat.of().parseHex(hash.substring(0, 16))).getLong();
        jdbc.query("SELECT pg_advisory_xact_lock(?)", (row, index) -> 0, key);
    }

    public boolean lockMembers(UUID device, UUID previous) {
        UUID other = previous == null ? device : previous;
        jdbc.query("""
                SELECT s.id FROM schools s WHERE s.id IN
                    (SELECT school_id FROM devices WHERE id IN (?, ?))
                ORDER BY s.id FOR SHARE
                """, (row, index) -> row.getObject(1), device, other);
        jdbc.query("SELECT id FROM devices WHERE id IN (?, ?) ORDER BY id FOR UPDATE",
                (row, index) -> row.getObject(1), device, other);
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM devices WHERE id = ? AND api_token_hash IS NOT NULL)",
                Boolean.class, device));
    }

    public Instant now() {
        return jdbc.queryForObject("SELECT date_trunc('second', clock_timestamp())", OffsetDateTime.class).toInstant();
    }

    public Optional<Challenge> find(UUID device, UUID request, boolean lock) {
        return jdbc.query("SELECT * FROM push_binding_challenges WHERE device_id = ? AND request_id = ?"
                + (lock ? " FOR UPDATE" : ""), this::map, device, request).stream().findFirst();
    }

    /** Caller holds the token lock. Each complete interval adds one token, preserving the remaining interval. */
    public long reserveToken(String hash) {
        jdbc.update("""
                INSERT INTO push_binding_rate_limits(token_hash,available_tokens,refilled_at)
                VALUES (?, ?, clock_timestamp()) ON CONFLICT DO NOTHING
                """, hash, properties.getTokenCapacity());
        var bucket=jdbc.queryForMap("""
                WITH refill AS (SELECT token_hash, available_tokens, refilled_at, clock_timestamp() AS current_time,
                    floor(greatest(0,extract(epoch FROM clock_timestamp()-refilled_at)) / ?) AS added
                    FROM push_binding_rate_limits WHERE token_hash=? FOR UPDATE)
                UPDATE push_binding_rate_limits b SET available_tokens=least(?,refill.available_tokens+refill.added),
                    refilled_at=CASE WHEN refill.available_tokens+refill.added>=? THEN refill.current_time
                        ELSE refill.refilled_at+(refill.added * ? * interval '1 second') END
                FROM refill WHERE b.token_hash=refill.token_hash RETURNING b.available_tokens,
                    greatest(1,ceil(?-extract(epoch FROM clock_timestamp()-b.refilled_at))) AS retry_seconds
                """, properties.getTokenRefill().toSeconds(),hash,properties.getTokenCapacity(),
                properties.getTokenCapacity(),properties.getTokenRefill().toSeconds(),properties.getTokenRefill().toSeconds());
        int available=((Number)bucket.get("available_tokens")).intValue();
        if (available < 1) return ((Number)bucket.get("retry_seconds")).longValue();
        jdbc.update("""
                UPDATE push_binding_rate_limits SET available_tokens = ?,
                    updated_at = clock_timestamp() WHERE token_hash = ?
                """, available - 1, hash);
        return 0;
    }

    public Challenge create(UUID device, UUID request, String token, String tokenHash,
            PushEndpointRepository.Endpoint previous, String nonceHash, String encrypted, Instant created, Instant expires) {
        return jdbc.query("""
                INSERT INTO push_binding_challenges(device_id,request_id,token,token_hash,expected_endpoint_id,
                    expected_endpoint_version,expected_owner_id,nonce_hash,encrypted_nonce,created_at,expires_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING *
                """, this::map, device, request, token, tokenHash, previous == null ? null : previous.id(),
                previous == null ? null : previous.bindingVersion(), previous == null ? null : previous.deviceId(),
                nonceHash, encrypted, OffsetDateTime.ofInstant(created, java.time.ZoneOffset.UTC),
                OffsetDateTime.ofInstant(expires, java.time.ZoneOffset.UTC)).getFirst();
    }

    public void confirmed(Challenge challenge, UUID endpoint) {
        jdbc.update("""
                UPDATE push_binding_challenges SET status='CONFIRMED', encrypted_nonce=NULL,
                    confirmed_endpoint_id=?, locked_until=NULL, lock_token=NULL, delivery_finished=TRUE WHERE id=?
                """, endpoint, challenge.id());
    }

    public void rejectOtherAttempts(String tokenHash, UUID keep) {
        jdbc.update("""
                UPDATE push_binding_challenges SET status='REJECTED',encrypted_nonce=NULL,
                    locked_until=NULL,lock_token=NULL,delivery_finished=TRUE
                WHERE token_hash=? AND status='PENDING' AND id<>?
                """, tokenHash, keep);
    }

    public void cancelForDevice(UUID device) {
        jdbc.update("""
                UPDATE push_binding_challenges SET status='REJECTED',encrypted_nonce=NULL,
                    locked_until=NULL,lock_token=NULL,delivery_finished=TRUE WHERE device_id=? AND status='PENDING'
                """, device);
    }

    public void recoverExpiredJobs(int cleanupBatchSize) {
        recoverExpiredJobs(cleanupBatchSize,()->{});
    }

    public void recoverExpiredJobs(int cleanupBatchSize,Runnable progress) {
        jdbc.update("""
                UPDATE push_binding_challenges SET status='EXPIRED',encrypted_nonce=NULL,
                    locked_until=NULL,lock_token=NULL,delivery_finished=TRUE
                WHERE status='PENDING' AND expires_at<=clock_timestamp()
                """);
        progress.run();
        jdbc.update("""
                UPDATE push_binding_challenges c SET status='REJECTED',encrypted_nonce=NULL,
                    locked_until=NULL,lock_token=NULL,delivery_finished=TRUE
                WHERE c.status='PENDING' AND NOT EXISTS
                    (SELECT 1 FROM devices d WHERE d.id=c.device_id AND d.api_token_hash IS NOT NULL)
                """);
        progress.run();
        jdbc.update("""
                UPDATE push_binding_challenges SET locked_until=NULL,lock_token=NULL
                WHERE status='PENDING' AND locked_until<=clock_timestamp()
                """);
        progress.run();
        jdbc.update("""
                DELETE FROM push_binding_challenges WHERE id IN
                    (SELECT id FROM push_binding_challenges WHERE status<>'PENDING'
                        AND created_at<clock_timestamp()-(? * interval '1 second') ORDER BY created_at LIMIT ?)
                """,properties.getRetention().toSeconds(),cleanupBatchSize);
        progress.run();
        jdbc.update("""
                DELETE FROM push_binding_rate_limits WHERE token_hash IN
                    (SELECT token_hash FROM push_binding_rate_limits WHERE
                        updated_at<clock_timestamp()-(? * interval '1 second') ORDER BY updated_at LIMIT ?)
                """,Math.max(properties.getRetention().toSeconds(),
                        properties.getTokenRefill().toSeconds()*properties.getTokenCapacity()),cleanupBatchSize);
        progress.run();
    }

    public Optional<Challenge> claimNext(Duration lease) {
        return jdbc.query("""
                WITH candidate AS (
                    SELECT c.id FROM push_binding_challenges c JOIN devices d ON d.id=c.device_id
                    WHERE c.status='PENDING' AND NOT c.delivery_finished AND c.lock_token IS NULL
                        AND c.attempt_count<? AND c.next_attempt_at<=clock_timestamp()
                        AND c.expires_at>clock_timestamp() AND d.api_token_hash IS NOT NULL
                    ORDER BY c.next_attempt_at,c.id FOR UPDATE OF c SKIP LOCKED LIMIT 1
                ) UPDATE push_binding_challenges c SET attempt_count=c.attempt_count+1,
                    locked_until=clock_timestamp()+(? * interval '1 millisecond'),lock_token=gen_random_uuid()
                FROM candidate WHERE c.id=candidate.id RETURNING c.*
                """, this::map, properties.getMaxAttempts(), lease.toMillis()).stream().findFirst();
    }

    public void deliveryFinished(Challenge job, String error, boolean retryable) {
        jdbc.update("""
                UPDATE push_binding_challenges SET locked_until=NULL,lock_token=NULL,
                    next_attempt_at=clock_timestamp()+(? * interval '1 millisecond'),last_error=?,
                    delivery_finished=(NOT ? OR attempt_count>=?)
                WHERE id=? AND lock_token=? AND status='PENDING'
                """, properties.getRetryDelay().toMillis(), error, retryable, properties.getMaxAttempts(),
                job.id(), job.lockToken());
    }

    @Override
    public Optional<Duration> nextWakeDelay() {
        return jdbc.query("""
                SELECT greatest(0,extract(epoch FROM min(deadline)-clock_timestamp())) AS seconds FROM (
                    SELECT least(expires_at,CASE
                        WHEN locked_until IS NOT NULL THEN locked_until
                        WHEN NOT delivery_finished AND attempt_count<? THEN next_attempt_at
                        ELSE expires_at END) AS deadline FROM push_binding_challenges WHERE status='PENDING'
                ) pending HAVING count(*)>0
                """, (row, index) -> row.getObject("seconds") == null ? null
                : Duration.ofMillis(Math.max(0, (long)Math.ceil(row.getDouble("seconds")*1000))),
                properties.getMaxAttempts()).stream().filter(java.util.Objects::nonNull).findFirst();
    }

    private Challenge map(ResultSet row, int index) throws SQLException {
        return new Challenge(row.getObject("id", UUID.class),row.getObject("device_id", UUID.class),
                row.getObject("request_id", UUID.class),row.getString("token"),row.getString("token_hash"),
                row.getObject("expected_endpoint_id", UUID.class),row.getObject("expected_endpoint_version", UUID.class),
                row.getObject("expected_owner_id", UUID.class),row.getString("nonce_hash"),row.getString("encrypted_nonce"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getString("status"),row.getObject("confirmed_endpoint_id", UUID.class),row.getInt("attempt_count"),
                row.getObject("lock_token", UUID.class));
    }

    public record Challenge(UUID id, UUID deviceId, UUID requestId, String token, String tokenHash,
            UUID expectedEndpointId, UUID expectedEndpointVersion, UUID expectedOwnerId, String nonceHash,
            String encryptedNonce, Instant createdAt, Instant expiresAt, String status, UUID confirmedEndpointId,
            int attemptCount, UUID lockToken) {
        @Override public String toString() { return "PushBindingChallenge[id="+id+", status="+status+", secrets=REDACTED]"; }
    }
}
