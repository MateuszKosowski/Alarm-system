package pl.schoolalarm.backend.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MembershipPushRecoveryRepository {
    private final JdbcTemplate jdbc;

    public MembershipPushRecoveryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean lockDevice(UUID id) {
        return !jdbc.query("SELECT id FROM devices WHERE id = ? FOR UPDATE",
                (row, index) -> row.getObject("id", UUID.class), id).isEmpty();
    }

    public Optional<Installation> find(UUID id) {
        return jdbc.query("""
                SELECT d.id, s.name AS school_name, r.code AS role, person.first_name, person.last_name,
                    d.api_token_hash IS NOT NULL AS access_active,
                    (SELECT count(*) FROM push_endpoints e JOIN push_providers p ON p.id = e.provider_id
                        WHERE e.device_id = d.id AND p.name = 'PUSHY'
                            AND NOT e.released_for_reassignment) AS releasable_routes
                FROM devices d JOIN schools s ON s.id = d.school_id JOIN roles r ON r.id = d.role_id
                LEFT JOIN persons person ON person.id = d.person_id AND person.school_id = d.school_id
                WHERE d.id = ?
                """, (row, index) -> new Installation(row.getObject("id", UUID.class),
                row.getString("school_name"), row.getString("role"), row.getString("first_name"),
                row.getString("last_name"), row.getBoolean("access_active"),
                row.getLong("releasable_routes")), id).stream().findFirst();
    }

    public void release(UUID deviceId, String username) {
        jdbc.update("""
                UPDATE push_endpoints e SET released_for_reassignment = TRUE
                FROM push_providers p
                WHERE e.provider_id = p.id AND p.name = 'PUSHY' AND e.device_id = ? AND NOT e.active
                    AND NOT e.released_for_reassignment
                """, deviceId);
        jdbc.update("""
                INSERT INTO membership_push_route_releases (device_id, administrator_username) VALUES (?, ?)
                """, deviceId, username);
    }

    public record Installation(UUID id, String schoolName, String role, String firstName, String lastName,
                               boolean accessActive, long releasableRoutes) { }
}
