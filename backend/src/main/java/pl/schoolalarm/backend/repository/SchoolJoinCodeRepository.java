package pl.schoolalarm.backend.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.dto.SchoolOption;
import pl.schoolalarm.backend.model.RoleRecord;
import pl.schoolalarm.backend.model.SchoolJoinCodeRecord;

@Repository
public class SchoolJoinCodeRepository {

    private static final String SELECT_JOIN_CODE = """
            SELECT j.id, j.school_id, s.name AS school_name, j.role_id, r.code AS role_code,
                   j.code, j.created_at, j.expires_at
            FROM school_join_codes j
            JOIN schools s ON s.id = j.school_id
            JOIN roles r ON r.id = j.role_id
            """;

    private final JdbcTemplate jdbc;

    public SchoolJoinCodeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<SchoolOption> schools() {
        return jdbc.query("SELECT id, name FROM schools ORDER BY name, id",
                (result, row) -> new SchoolOption(result.getObject("id", UUID.class), result.getString("name")));
    }

    public List<RoleRecord> roles() {
        return jdbc.query("SELECT id, code FROM roles WHERE code IN ('STUDENT', 'TEACHER') ORDER BY id",
                (result, row) -> new RoleRecord(result.getShort("id"), result.getString("code")));
    }

    public boolean schoolExists(UUID schoolId) {
        // Keep an admin-created invitation and concurrent school deletion in a defined order.
        return !jdbc.query("SELECT id FROM schools WHERE id = ? FOR SHARE",
                (result, row) -> result.getObject(1), schoolId).isEmpty();
    }

    public boolean joiningRoleExists(short roleId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM roles WHERE id = ? AND code IN ('STUDENT', 'TEACHER'))
                """, Boolean.class, roleId));
    }

    public UUID create(UUID schoolId, short roleId, String code, Instant createdAt, Instant expiresAt) {
        return jdbc.queryForObject("""
                INSERT INTO school_join_codes (school_id, role_id, code, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, schoolId, roleId, code, createdAt.atOffset(ZoneOffset.UTC),
                expiresAt.atOffset(ZoneOffset.UTC));
    }

    public long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM school_join_codes", Long.class);
    }

    public List<SchoolJoinCodeRecord> findPage(int size, long offset) {
        return jdbc.query(SELECT_JOIN_CODE + " ORDER BY j.created_at DESC, j.id LIMIT ? OFFSET ?",
                this::map, size, offset);
    }

    public Optional<SchoolJoinCodeRecord> find(UUID id) {
        return jdbc.query(SELECT_JOIN_CODE + " WHERE j.id = ?", this::map, id).stream().findFirst();
    }

    private SchoolJoinCodeRecord map(ResultSet result, int row) throws SQLException {
        OffsetDateTime expiresAt = result.getObject("expires_at", OffsetDateTime.class);
        return new SchoolJoinCodeRecord(result.getObject("id", UUID.class),
                result.getObject("school_id", UUID.class), result.getString("school_name"),
                result.getShort("role_id"), result.getString("role_code"), result.getString("code"),
                result.getObject("created_at", OffsetDateTime.class).toInstant(),
                expiresAt == null ? null : expiresAt.toInstant());
    }

}
