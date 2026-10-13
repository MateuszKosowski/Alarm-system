package pl.schoolalarm.backend.repository;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import pl.schoolalarm.backend.model.PersonRecord;

@Repository
public class PersonRepository {

    private final JdbcTemplate jdbc;

    public PersonRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PersonRecord create(UUID schoolId, String firstName, String lastName) {
        return jdbc.queryForObject("""
                INSERT INTO persons (school_id, first_name, last_name)
                VALUES (?, ?, ?)
                RETURNING id, school_id, first_name, last_name, created_at
                """, (result, row) -> new PersonRecord(result.getObject("id", UUID.class),
                result.getObject("school_id", UUID.class), result.getString("first_name"),
                result.getString("last_name"), result.getObject("created_at", OffsetDateTime.class).toInstant()),
                schoolId, firstName, lastName);
    }
}
