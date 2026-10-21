package pl.schoolalarm.backend.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.dto.AdminDeletionPreview.DeletionCount;

@Repository
public class AdminDeletionRepository {
    private final JdbcTemplate jdbc;

    public AdminDeletionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<String> school(UUID id, boolean lock) {
        return jdbc.query("SELECT name FROM schools WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                (row, index) -> row.getString(1), id).stream().findFirst();
    }

    public Optional<Installation> device(UUID id, boolean lock) {
        return jdbc.query("""
                SELECT d.id, d.school_id, d.person_id, s.name AS school_name
                FROM devices d JOIN schools s ON s.id = d.school_id WHERE d.id = ?
                """ + (lock ? " FOR UPDATE OF d" : ""), (row, index) -> new Installation(
                        row.getObject("id", UUID.class), row.getObject("school_id", UUID.class),
                        row.getObject("person_id", UUID.class), row.getString("school_name")), id)
                .stream().findFirst();
    }

    public Optional<Invitation> joinCode(UUID id, boolean lock) {
        return jdbc.query("""
                SELECT j.id, j.school_id, s.name AS school_name, r.code AS role_code, j.created_at
                FROM school_join_codes j JOIN schools s ON s.id = j.school_id
                JOIN roles r ON r.id = j.role_id WHERE j.id = ?
                """ + (lock ? " FOR UPDATE OF j" : ""), (row, index) -> new Invitation(
                        row.getObject("id", UUID.class), row.getObject("school_id", UUID.class),
                        row.getString("school_name"), row.getString("role_code"),
                        row.getObject("created_at", OffsetDateTime.class).toInstant()), id).stream().findFirst();
    }

    /** Memberships do not depend on the invitation after a completed join. */
    public void deleteJoinCode(UUID id) {
        jdbc.update("DELETE FROM school_join_codes WHERE id = ?", id);
    }

    /** Keep school -> installations -> child rows consistent with school alarm commands. */
    public void lockSchoolDevices(UUID school) {
        jdbc.query("SELECT id FROM devices WHERE school_id = ? ORDER BY id FOR UPDATE",
                (row, index) -> row.getObject(1), school);
    }

    public List<DeletionCount> schoolCounts(UUID school) {
        return List.of(
                count("Urządzenia", "SELECT count(*) FROM devices WHERE school_id = ?", school),
                count("Osoby", "SELECT count(*) FROM persons WHERE school_id = ?", school),
                count("Zaproszenia", "SELECT count(*) FROM school_join_codes WHERE school_id = ?", school),
                count("Weryfikacje powiadomień", "SELECT count(*) FROM push_binding_challenges WHERE device_id IN "
                        + "(SELECT id FROM devices WHERE school_id = ?)", school),
                count("Trasy powiadomień", "SELECT count(*) FROM push_endpoints WHERE device_id IN "
                        + "(SELECT id FROM devices WHERE school_id = ?)", school),
                count("Historia alarmów", "SELECT count(*) FROM alarm_history WHERE school_id = ?", school),
                count("Zlecenia powiadomień", """
                        SELECT count(*) FROM notification_outbox WHERE alarm_history_id IN
                            (SELECT id FROM alarm_history WHERE school_id = ?)
                            OR push_endpoint_id IN (SELECT e.id FROM push_endpoints e JOIN devices d
                                ON d.id = e.device_id WHERE d.school_id = ?)
                        """, school, school),
                count("Polecenia alarmów", """
                        SELECT count(*) FROM school_alarm_commands WHERE device_id IN
                            (SELECT id FROM devices WHERE school_id = ?) OR alarm_id IN
                            (SELECT id FROM alarm_history WHERE school_id = ?)
                        """, school, school),
                count("Potwierdzenia odbioru", """
                        SELECT count(*) FROM notification_receipts WHERE device_id IN
                            (SELECT id FROM devices WHERE school_id = ?) OR event_id IN
                            (SELECT start_event_id FROM alarm_history WHERE school_id = ?
                             UNION SELECT cancel_event_id FROM alarm_history WHERE school_id = ?)
                        """, school, school, school),
                count("Próby dołączenia", "SELECT count(*) FROM membership_join_attempts WHERE device_id IN "
                        + "(SELECT id FROM devices WHERE school_id = ?)", school),
                count("Historia odzyskiwania tras", "SELECT count(*) FROM membership_push_route_releases "
                        + "WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)", school),
                count("Limity poleceń alarmowych", "SELECT count(*) FROM school_alarm_rate_limits "
                        + "WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)", school));
    }

    public List<DeletionCount> deviceCounts(Installation device) {
        return List.of(
                new DeletionCount("Urządzenia", 1),
                count("Osoby bez innych urządzeń", """
                        SELECT count(*) FROM persons p WHERE p.id = ? AND NOT EXISTS
                            (SELECT 1 FROM devices d WHERE d.person_id = p.id AND d.id <> ?)
                        """, device.personId(), device.id()),
                count("Trasy powiadomień", "SELECT count(*) FROM push_endpoints WHERE device_id = ?", device.id()),
                count("Weryfikacje powiadomień", "SELECT count(*) FROM push_binding_challenges WHERE device_id = ?", device.id()),
                count("Zlecenia powiadomień", "SELECT count(*) FROM notification_outbox WHERE push_endpoint_id IN "
                        + "(SELECT id FROM push_endpoints WHERE device_id = ?)", device.id()),
                count("Polecenia alarmów", "SELECT count(*) FROM school_alarm_commands WHERE device_id = ?", device.id()),
                count("Potwierdzenia odbioru", "SELECT count(*) FROM notification_receipts WHERE device_id = ?", device.id()),
                count("Próby dołączenia", "SELECT count(*) FROM membership_join_attempts WHERE device_id = ?", device.id()),
                count("Historia odzyskiwania tras", "SELECT count(*) FROM membership_push_route_releases WHERE device_id = ?", device.id()),
                count("Limity poleceń alarmowych", "SELECT count(*) FROM school_alarm_rate_limits WHERE device_id = ?", device.id()));
    }

    /** Explicit scope prevents a new unrelated table from being silently cascaded later. */
    public void deleteSchool(UUID school) {
        jdbc.update("""
                DELETE FROM notification_receipts WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)
                    OR event_id IN (SELECT start_event_id FROM alarm_history WHERE school_id = ?
                                   UNION SELECT cancel_event_id FROM alarm_history WHERE school_id = ?)
                """, school, school, school);
        jdbc.update("""
                DELETE FROM school_alarm_commands WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)
                    OR alarm_id IN (SELECT id FROM alarm_history WHERE school_id = ?)
                """, school, school);
        jdbc.update("""
                DELETE FROM notification_outbox WHERE alarm_history_id IN
                    (SELECT id FROM alarm_history WHERE school_id = ?) OR push_endpoint_id IN
                    (SELECT e.id FROM push_endpoints e JOIN devices d ON d.id = e.device_id WHERE d.school_id = ?)
                """, school, school);
        jdbc.update("DELETE FROM alarm_history WHERE school_id = ?", school);
        jdbc.update("DELETE FROM school_alarm_rate_limits WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)", school);
        jdbc.update("DELETE FROM membership_join_attempts WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)", school);
        jdbc.update("DELETE FROM membership_push_route_releases WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)", school);
        jdbc.update("DELETE FROM push_endpoints WHERE device_id IN (SELECT id FROM devices WHERE school_id = ?)", school);
        jdbc.update("DELETE FROM devices WHERE school_id = ?", school);
        jdbc.update("DELETE FROM persons WHERE school_id = ?", school);
        jdbc.update("DELETE FROM school_join_codes WHERE school_id = ?", school);
        jdbc.update("DELETE FROM schools WHERE id = ?", school);
    }

    public void deleteDevice(Installation device) {
        UUID id = device.id();
        jdbc.update("DELETE FROM notification_receipts WHERE device_id = ?", id);
        jdbc.update("DELETE FROM school_alarm_commands WHERE device_id = ?", id);
        jdbc.update("DELETE FROM school_alarm_rate_limits WHERE device_id = ?", id);
        jdbc.update("DELETE FROM membership_join_attempts WHERE device_id = ?", id);
        jdbc.update("DELETE FROM membership_push_route_releases WHERE device_id = ?", id);
        jdbc.update("DELETE FROM notification_outbox WHERE push_endpoint_id IN (SELECT id FROM push_endpoints WHERE device_id = ?)", id);
        jdbc.update("DELETE FROM push_endpoints WHERE device_id = ?", id);
        jdbc.update("DELETE FROM devices WHERE id = ?", id);
        if (device.personId() != null) {
            jdbc.update("DELETE FROM persons p WHERE p.id = ? AND NOT EXISTS (SELECT 1 FROM devices d WHERE d.person_id = p.id)",
                    device.personId());
        }
    }

    private DeletionCount count(String label, String sql, Object... arguments) {
        return new DeletionCount(label, jdbc.queryForObject(sql, Long.class, arguments));
    }

    public record Installation(UUID id, UUID schoolId, UUID personId, String schoolName) { }
    public record Invitation(UUID id, UUID schoolId, String schoolName, String roleCode, Instant createdAt) { }
}
