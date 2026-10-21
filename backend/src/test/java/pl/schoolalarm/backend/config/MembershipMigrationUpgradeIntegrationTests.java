package pl.schoolalarm.backend.config;

import java.sql.Connection;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the deployed V11 -> current schema upgrade against retained installation data. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class MembershipMigrationUpgradeIntegrationTests {
    @Autowired DataSource dataSource;

    @Test
    void upgradingADeployedSchemaPreservesSchoolCredentialsMfaRoutesAndHistory() throws Exception {
        String schema = "upgrade_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = dataSource.getConnection()) {
            SingleConnectionDataSource isolated = new SingleConnectionDataSource(connection, true);
            JdbcTemplate jdbc = new JdbcTemplate(isolated);
            assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
            try {
                Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema)
                        .target("11").load().migrate();
                jdbc.execute("SET search_path TO " + schema);
                UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES ('Retained school') RETURNING id", UUID.class);
                UUID person = jdbc.queryForObject("INSERT INTO persons(school_id,first_name,last_name) VALUES (?, 'Anna', 'Kowalska') RETURNING id",
                        UUID.class, school);
                UUID device = jdbc.queryForObject("""
                        INSERT INTO devices(school_id,platform_id,role_id,api_token_hash,person_id)
                        VALUES (?,1,2,?,?) RETURNING id
                        """, UUID.class, school, "a".repeat(64), person);
                UUID endpoint = jdbc.queryForObject("""
                        INSERT INTO push_endpoints(device_id,provider_id,token)
                        SELECT ?,id,'retained-test-routing-token' FROM push_providers WHERE name='PUSHY' RETURNING id
                        """, UUID.class, device);
                jdbc.update("INSERT INTO school_join_codes(school_id,role_id,code) VALUES (?,1,'retained-invite')", school);
                jdbc.update("INSERT INTO system_admin_mfa(username,encrypted_secret,last_used_step) VALUES ('retained-admin','retained-ciphertext',7)");
                jdbc.update("INSERT INTO alarm_categories(id,name,message,threat_level) VALUES (1,'Retained category','Retained message',2)");
                UUID alarm = jdbc.queryForObject("""
                        INSERT INTO alarm_history(school_id,alarm_category_id,message,triggered_by_device_id,expires_at)
                        VALUES (?,1,'Retained message',?,CURRENT_TIMESTAMP+INTERVAL '10 minutes') RETURNING id
                        """, UUID.class, school, device);
                UUID queued = jdbc.queryForObject("""
                        INSERT INTO notification_outbox(alarm_history_id,push_endpoint_id,event_type,message,expires_at)
                        VALUES (?,?,'START','Retained message',CURRENT_TIMESTAMP+INTERVAL '2 minutes') RETURNING id
                        """, UUID.class, alarm, endpoint);

                Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).load().migrate();
                jdbc.execute("SET search_path TO " + schema);
                assertThat(jdbc.queryForObject("SELECT name FROM schools WHERE id=?", String.class, school)).isEqualTo("Retained school");
                assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id=?", String.class, device)).isEqualTo("a".repeat(64));
                assertThat(jdbc.queryForObject("SELECT last_name FROM persons WHERE id=?", String.class, person)).isEqualTo("Kowalska");
                assertThat(jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE id=?", UUID.class, endpoint)).isEqualTo(device);
                assertThat(jdbc.queryForObject("SELECT token FROM push_endpoints WHERE id=?", String.class, endpoint)).isEqualTo("retained-test-routing-token");
                assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE id=?", Boolean.class, endpoint)).isTrue();
                assertThat(jdbc.queryForObject("SELECT binding_version FROM push_endpoints WHERE id=?", UUID.class, endpoint)).isNotNull();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges", Integer.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT code FROM school_join_codes WHERE school_id=?", String.class, school)).isEqualTo("retained-invite");
                assertThat(jdbc.queryForObject("SELECT encrypted_secret FROM system_admin_mfa WHERE username='retained-admin'", String.class)).isEqualTo("retained-ciphertext");
                assertThat(jdbc.queryForObject("SELECT name FROM alarm_categories WHERE id=1", String.class)).isEqualTo("Retained category");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM alarm_categories WHERE system_code='SCHOOL_TEST'", Integer.class)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT alarm_history_id FROM notification_outbox WHERE id=?", UUID.class, queued)).isEqualTo(alarm);
                assertThat(jdbc.queryForObject("SELECT event_id FROM notification_outbox WHERE id=?", UUID.class, queued)).isNotNull();
            } finally {
                jdbc.execute("SET search_path TO public");
                jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }
}
