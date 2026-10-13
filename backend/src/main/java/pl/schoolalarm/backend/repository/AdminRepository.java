package pl.schoolalarm.backend.repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.model.AdminTableDefinition;

@Repository
public class AdminRepository {

    private final JdbcTemplate jdbc;

    public AdminRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long count(AdminTableDefinition table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table.slug(), Long.class);
    }

    public List<Map<String, Object>> findPage(AdminTableDefinition table, int size, long offset) {
        String selectedColumns = table.columns().stream().map(column -> column.sensitive()
                ? "CASE WHEN " + column.name() + " IS NULL THEN NULL ELSE 'Ukryte' END AS " + column.name()
                : column.name()).collect(Collectors.joining(", "));
        String source = "devices".equals(table.slug()) ? """
                (SELECT d.*, p.first_name, p.last_name FROM devices d
                 LEFT JOIN persons p ON p.id = d.person_id AND p.school_id = d.school_id) device_details
                """ : table.slug();
        return jdbc.queryForList("SELECT " + selectedColumns + " FROM " + source
                + " ORDER BY " + table.orderBy() + " LIMIT ? OFFSET ?", size, offset);
    }

    public UUID createSchool(String name) {
        return jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    public long countActiveAlarms() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM alarm_history h JOIN alarm_categories c ON c.id = h.alarm_category_id"
                + " WHERE h.cancelled_at IS NULL AND h.expires_at > CURRENT_TIMESTAMP AND c.threat_level > 0", Long.class);
    }

    public long countPendingNotifications() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE status IN ('PENDING', 'PROCESSING')", Long.class);
    }
}
