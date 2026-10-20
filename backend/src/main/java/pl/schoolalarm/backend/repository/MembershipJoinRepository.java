package pl.schoolalarm.backend.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MembershipJoinRepository {
    private final JdbcTemplate jdbc;

    public MembershipJoinRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockAttempt(UUID requestId) {
        // Transaction-scoped: the losing concurrent request observes the committed attempt, never a second device.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", requestId.toString());
    }

    public Optional<Attempt> find(UUID requestId) {
        return jdbc.query("""
                SELECT recovery_token_hash, request_hash, device_id
                FROM membership_join_attempts WHERE request_id = ?
                """, (row, index) -> new Attempt(row.getString("recovery_token_hash"),
                row.getString("request_hash"), row.getObject("device_id", UUID.class)), requestId)
                .stream().findFirst();
    }

    public void save(UUID requestId, String recoveryHash, String requestHash, UUID deviceId) {
        jdbc.update("""
                INSERT INTO membership_join_attempts (request_id, recovery_token_hash, request_hash, device_id)
                VALUES (?, ?, ?, ?)
                """, requestId, recoveryHash, requestHash, deviceId);
    }

    public record Attempt(String recoveryHash, String requestHash, UUID deviceId) { }
}
