package pl.schoolalarm.backend.repository;

import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.model.MfaRecord;

@Repository
public class MfaRepository {
    private final JdbcTemplate jdbc;

    public MfaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<MfaRecord> find(String username) {
        return jdbc.query("""
                SELECT encrypted_secret, last_used_step
                FROM system_admin_mfa WHERE username = ?
                """, (result, row) -> new MfaRecord(result.getString("encrypted_secret"),
                        result.getLong("last_used_step")), username).stream().findFirst();
    }

    public boolean enroll(String username, String encryptedSecret, long usedStep) {
        return jdbc.update("""
                INSERT INTO system_admin_mfa (username, encrypted_secret, last_used_step)
                VALUES (?, ?, ?)
                ON CONFLICT (username) DO NOTHING
                """, username, encryptedSecret, usedStep) == 1;
    }

    public boolean consumeStep(String username, String encryptedSecret, long step) {
        return jdbc.update("""
                UPDATE system_admin_mfa SET last_used_step = ?
                WHERE username = ? AND encrypted_secret = ? AND last_used_step < ?
                """, step, username, encryptedSecret, step) == 1;
    }
}
