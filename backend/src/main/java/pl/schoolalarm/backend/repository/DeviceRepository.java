package pl.schoolalarm.backend.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.model.DeviceJoinInvitation;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PersonRecord;
import pl.schoolalarm.backend.model.PlatformCode;

@Repository
public class DeviceRepository {

    private static final String SELECT_DEVICE = """
            SELECT d.id, d.school_id, s.name AS school_name, d.platform_id,
                   p.code AS platform_code, d.role_id, r.code AS role_code, d.created_at,
                   person.id AS person_id, person.first_name, person.last_name,
                   person.created_at AS person_created_at
            FROM devices d
            JOIN schools s ON s.id = d.school_id
            JOIN platforms p ON p.id = d.platform_id
            JOIN roles r ON r.id = d.role_id
            LEFT JOIN persons person ON person.id = d.person_id AND person.school_id = d.school_id
            """;

    private final JdbcTemplate jdbc;

    public DeviceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<DeviceJoinInvitation> findJoinInvitation(String code) {
        // Acquire the school before any invitation lock, matching deletion and alarm commands.
        // A join racing a school removal either completes first or sees an invalid invitation.
        if (jdbc.query("""
                SELECT s.id FROM schools s JOIN school_join_codes j ON j.school_id = s.id
                WHERE j.code = ? FOR SHARE OF s
                """, (result, row) -> result.getObject(1), code).isEmpty()) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT j.school_id, j.role_id, r.code AS role_code, j.expires_at
                FROM school_join_codes j
                JOIN schools s ON s.id = j.school_id
                JOIN roles r ON r.id = j.role_id
                WHERE j.code = ?
                FOR SHARE OF j, r
                """, (result, row) -> {
            OffsetDateTime expiresAt = result.getObject("expires_at", OffsetDateTime.class);
            return new DeviceJoinInvitation(result.getObject("school_id", UUID.class),
                    result.getShort("role_id"), result.getString("role_code"),
                    expiresAt == null ? null : expiresAt.toInstant());
        }, code).stream().findFirst();
    }

    public Optional<Short> findPlatformId(PlatformCode platform) {
        return jdbc.query("SELECT id FROM platforms WHERE code = ?",
                (result, row) -> result.getShort("id"), platform.name()).stream().findFirst();
    }

    public Optional<String> findSchoolName(UUID schoolId) {
        return jdbc.query("SELECT name FROM schools WHERE id = ?",
                (result, row) -> result.getString("name"), schoolId).stream().findFirst();
    }

    public boolean lockActiveDevice(UUID deviceId) {
        return !jdbc.query("SELECT id FROM devices WHERE id = ? AND api_token_hash IS NOT NULL FOR UPDATE",
                (result, row) -> result.getObject("id", UUID.class), deviceId).isEmpty();
    }

    public void revoke(UUID deviceId) {
        jdbc.update("UPDATE devices SET api_token_hash = NULL WHERE id = ?", deviceId);
        jdbc.update("UPDATE push_endpoints SET active = FALSE, binding_version = gen_random_uuid() WHERE device_id = ? AND active", deviceId);
        jdbc.update("""
                UPDATE push_binding_challenges SET status='REJECTED',encrypted_nonce=NULL,
                    locked_until=NULL,lock_token=NULL,delivery_finished=TRUE
                WHERE device_id=? AND status='PENDING'
                """, deviceId);
        // In-flight HTTP cannot be recalled, but its obsolete lease must no longer commit success.
        jdbc.update("""
                UPDATE notification_outbox o SET status = 'SKIPPED', locked_until = NULL,
                    lock_token = NULL, last_error = 'MEMBERSHIP_LEFT'
                FROM push_endpoints e
                WHERE e.id = o.push_endpoint_id AND e.device_id = ?
                    AND o.status IN ('PENDING', 'PROCESSING')
                """, deviceId);
    }

    public DeviceRecord create(UUID schoolId, short platformId, short roleId, String tokenHash, UUID personId) {
        UUID id = jdbc.queryForObject("""
                INSERT INTO devices (school_id, platform_id, role_id, api_token_hash, person_id)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, schoolId, platformId, roleId, tokenHash, personId);
        return jdbc.query(SELECT_DEVICE + " WHERE d.id = ?", this::map, id).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Created installation could not be read"));
    }

    public Optional<DeviceRecord> findByTokenHash(String tokenHash) {
        return jdbc.query(SELECT_DEVICE + """
                WHERE d.api_token_hash = ?
                  AND p.code IN ('ANDROID', 'IOS')
                  AND r.code IN ('STUDENT', 'TEACHER')
                  AND (r.code <> 'TEACHER' OR person.id IS NOT NULL)
                """, this::map, tokenHash).stream().findFirst();
    }

    private DeviceRecord map(ResultSet result, int row) throws SQLException {
        UUID schoolId = result.getObject("school_id", UUID.class);
        UUID personId = result.getObject("person_id", UUID.class);
        PersonRecord person = personId == null ? null
                : new PersonRecord(personId, schoolId, result.getString("first_name"),
                        result.getString("last_name"),
                        result.getObject("person_created_at", OffsetDateTime.class).toInstant());
        return new DeviceRecord(result.getObject("id", UUID.class),
                schoolId, result.getString("school_name"),
                result.getShort("platform_id"), result.getString("platform_code"),
                result.getShort("role_id"), result.getString("role_code"),
                result.getObject("created_at", OffsetDateTime.class).toInstant(), person);
    }
}
