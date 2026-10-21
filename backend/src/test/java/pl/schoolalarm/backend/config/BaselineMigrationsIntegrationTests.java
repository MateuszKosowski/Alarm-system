package pl.schoolalarm.backend.config;

import java.sql.Connection;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checks a fresh database and a subsequent startup, using independent disposable schemas. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class BaselineMigrationsIntegrationTests {
    @Autowired DataSource dataSource;

    @Test
    void freshDatabaseHasTheCurrentSchemaAndDictionariesAndRestartPreservesData() throws Exception {
        inIsolatedSchema((jdbc, flyway, schema) -> {
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(3);
            assertThat(jdbc.queryForList("""
                    SELECT tablename FROM pg_tables WHERE schemaname = ? AND tablename <> 'flyway_schema_history'
                    """, String.class, schema)).containsExactlyInAnyOrder(
                    "schools", "platforms", "roles", "school_join_codes", "persons", "devices",
                    "push_providers", "push_endpoints", "alarm_categories", "alarm_history",
                    "notification_outbox", "system_admin_mfa", "membership_join_attempts",
                    "membership_push_route_releases", "school_alarm_commands", "school_alarm_rate_limits",
                    "notification_receipts", "push_binding_challenges", "push_binding_rate_limits", "mobile_state_outbox");
            assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank",
                    String.class)).containsExactly("1", "2", "3");
            assertThat(jdbc.queryForList("SELECT code FROM platforms ORDER BY id", String.class))
                    .containsExactly("ANDROID", "IOS");
            assertThat(jdbc.queryForList("SELECT code FROM roles ORDER BY id", String.class))
                    .containsExactly("STUDENT", "TEACHER");
            assertThat(jdbc.queryForList("SELECT name FROM push_providers", String.class)).containsExactly("PUSHY");
            assertThat(jdbc.queryForObject("SELECT message FROM alarm_categories WHERE system_code='SCHOOL_TEST'", String.class))
                    .isEqualTo("Alarm testowy — to tylko próba.");
            assertThat(jdbc.queryForObject("SELECT threat_level FROM alarm_categories WHERE system_code='SCHOOL_TEST'", Integer.class))
                    .isZero();

            UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES ('Existing school') RETURNING id", UUID.class);
            UUID device = jdbc.queryForObject("""
                    INSERT INTO devices(school_id,platform_id,api_token_hash) VALUES (?,1,?) RETURNING id
                    """, UUID.class, school, "a".repeat(64));
            jdbc.update("INSERT INTO school_join_codes(school_id,code) VALUES (?, 'existing-invite')", school);
            jdbc.update("INSERT INTO system_admin_mfa(username,encrypted_secret,last_used_step) VALUES ('existing-admin','existing-ciphertext',7)");
            jdbc.update("UPDATE alarm_categories SET message='Configured school message' WHERE system_code='SCHOOL_TEST'");

            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id=?", String.class, device))
                    .isEqualTo("a".repeat(64));
            assertThat(jdbc.queryForObject("SELECT code FROM school_join_codes WHERE school_id=?", String.class, school))
                    .isEqualTo("existing-invite");
            assertThat(jdbc.queryForObject("SELECT encrypted_secret FROM system_admin_mfa WHERE username='existing-admin'", String.class))
                    .isEqualTo("existing-ciphertext");
            assertThat(jdbc.queryForObject("SELECT message FROM alarm_categories WHERE system_code='SCHOOL_TEST'", String.class))
                    .isEqualTo("Configured school message");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM alarm_categories", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class)).isEqualTo(3);
        });
    }

    @Test
    void existingV2DatabaseUpgradesWithoutRewritingSchoolsDevicesOrCredentials() throws Exception {
        inIsolatedSchema((jdbc, flyway, schema) -> {
            Flyway baseline = Flyway.configure().dataSource(flyway.getConfiguration().getDataSource())
                    .schemas(schema).defaultSchema(schema).target("2").load();
            assertThat(baseline.migrate().migrationsExecuted).isEqualTo(2);
            UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES ('Deployed school') RETURNING id", UUID.class);
            UUID device = jdbc.queryForObject("""
                    INSERT INTO devices(school_id,platform_id,role_id,api_token_hash) VALUES (?,1,1,?) RETURNING id
                    """, UUID.class, school, "d".repeat(64));
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id=? AND school_id=?",
                    String.class, device, school)).isEqualTo("d".repeat(64));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM mobile_state_outbox", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conrelid = ?::regclass AND contype='f'",
                    Integer.class, schema + ".mobile_state_outbox")).isZero();
        });
    }

    @Test
    void freshSchemaProtectsPushOwnershipAndRetainsAlarmHistoryWhenAnActorIsDeleted() throws Exception {
        inIsolatedSchema((jdbc, flyway, schema) -> {
            flyway.migrate();
            UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES ('School') RETURNING id", UUID.class);
            UUID teacher = jdbc.queryForObject("""
                    INSERT INTO persons(school_id,first_name,last_name) VALUES (?, 'Anna', 'Kowalska') RETURNING id
                    """, UUID.class, school);
            UUID actor = jdbc.queryForObject("""
                    INSERT INTO devices(school_id,platform_id,role_id,person_id) VALUES (?,1,2,?) RETURNING id
                    """, UUID.class, school, teacher);
            UUID recipient = jdbc.queryForObject("INSERT INTO devices(school_id,platform_id) VALUES (?,1) RETURNING id", UUID.class, school);
            UUID endpoint = jdbc.queryForObject("""
                    INSERT INTO push_endpoints(device_id,provider_id,token)
                    SELECT ?,id,'route-under-test' FROM push_providers WHERE name='PUSHY' RETURNING id
                    """, UUID.class, recipient);
            assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE id=?", Boolean.class, endpoint)).isTrue();
            assertThat(jdbc.queryForObject("SELECT released_for_reassignment FROM push_endpoints WHERE id=?", Boolean.class, endpoint)).isFalse();
            assertThat(jdbc.queryForObject("SELECT binding_version FROM push_endpoints WHERE id=?", UUID.class, endpoint)).isNotNull();
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO push_endpoints(device_id,provider_id,token)
                    SELECT ?,id,'route-under-test' FROM push_providers WHERE name='PUSHY'
                    """, actor)).isInstanceOf(DataIntegrityViolationException.class);
            jdbc.update("UPDATE push_endpoints SET active=FALSE WHERE id=?", endpoint);
            jdbc.update("""
                    INSERT INTO push_endpoints(device_id,provider_id,token)
                    SELECT ?,id,'route-under-test' FROM push_providers WHERE name='PUSHY'
                    """, actor);

            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO push_binding_challenges(device_id,request_id,token,token_hash,nonce_hash,created_at,expires_at)
                    VALUES (?,?,'route-under-test',?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '2 minutes')
                    """, recipient, UUID.randomUUID(), "b".repeat(64), "c".repeat(64)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            UUID challenge = jdbc.queryForObject("""
                    INSERT INTO push_binding_challenges(device_id,request_id,token,token_hash,nonce_hash,encrypted_nonce,created_at,expires_at)
                    VALUES (?,?,'route-under-test',?,?,'ciphertext',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '2 minutes') RETURNING id
                    """, UUID.class, recipient, UUID.randomUUID(), "b".repeat(64), "c".repeat(64));
            assertThat(jdbc.queryForObject("SELECT status FROM push_binding_challenges WHERE id=?", String.class, challenge)).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("SELECT next_attempt_at IS NOT NULL AND attempt_count=0 AND NOT delivery_finished FROM push_binding_challenges WHERE id=?",
                    Boolean.class, challenge)).isTrue();

            UUID alarm = jdbc.queryForObject("""
                    INSERT INTO alarm_history(school_id,alarm_category_id,message,triggered_by_device_id,triggered_by_name,expires_at)
                    SELECT ?,id,message,?,'Anna Kowalska',CURRENT_TIMESTAMP+INTERVAL '10 minutes'
                    FROM alarm_categories WHERE system_code='SCHOOL_TEST' RETURNING id
                    """, UUID.class, school, actor);
            UUID event = jdbc.queryForObject("SELECT start_event_id FROM alarm_history WHERE id=?", UUID.class, alarm);
            UUID queued = jdbc.queryForObject("""
                    INSERT INTO notification_outbox(alarm_history_id,push_endpoint_id,event_type,message,event_id,alarm_revision,expires_at)
                    VALUES (?,?,'START','Test message',?,1,CURRENT_TIMESTAMP+INTERVAL '2 minutes') RETURNING id
                    """, UUID.class, alarm, endpoint, event);
            jdbc.update("""
                    UPDATE alarm_history SET cancelled_at=CURRENT_TIMESTAMP,cancelled_by_device_id=?,cancel_event_id=gen_random_uuid(),revision=2 WHERE id=?
                    """, actor, alarm);
            jdbc.update("DELETE FROM push_endpoints WHERE device_id=?", actor);
            jdbc.update("DELETE FROM devices WHERE id=?", actor);

            assertThat(jdbc.queryForObject("SELECT triggered_by_device_id IS NULL AND cancelled_by_device_id IS NULL AND revision=2 AND cancelled_at IS NOT NULL FROM alarm_history WHERE id=?",
                    Boolean.class, alarm)).isTrue();
            assertThat(jdbc.queryForObject("SELECT triggered_by_name FROM alarm_history WHERE id=?", String.class, alarm))
                    .isEqualTo("Anna Kowalska");
            assertThat(jdbc.queryForObject("SELECT event_id FROM notification_outbox WHERE id=?", UUID.class, queued)).isEqualTo(event);
        });
    }

    private void inIsolatedSchema(SchemaCheck check) throws Exception {
        String schema = "baseline_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = dataSource.getConnection()) {
            SingleConnectionDataSource isolated = new SingleConnectionDataSource(connection, true);
            JdbcTemplate jdbc = new JdbcTemplate(isolated);
            assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
            try {
                jdbc.execute("CREATE SCHEMA " + schema);
                jdbc.execute("SET search_path TO " + schema);
                Flyway flyway = Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).load();
                check.run(jdbc, flyway, schema);
            } finally {
                jdbc.execute("SET search_path TO public");
                jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @FunctionalInterface
    private interface SchemaCheck {
        void run(JdbcTemplate jdbc, Flyway flyway, String schema) throws Exception;
    }
}
