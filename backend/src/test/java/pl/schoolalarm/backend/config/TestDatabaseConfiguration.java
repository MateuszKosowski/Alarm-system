package pl.schoolalarm.backend.config;

import java.util.regex.Pattern;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

@TestConfiguration(proxyBeanMethods = false)
public class TestDatabaseConfiguration {
    private static final Pattern TEST_DATABASE = Pattern.compile("(^|[_-])test($|[_-])", Pattern.CASE_INSENSITIVE);

    @Bean
    FlywayMigrationStrategy testDatabaseMigrationStrategy() {
        return flyway -> {
            JdbcTemplate jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
            String database = jdbc.queryForObject("SELECT current_database()", String.class);
            if (database == null || !TEST_DATABASE.matcher(database).find()) {
                throw new IllegalStateException("Integration tests require a separate database with a 'test' segment, such as alarm_test");
            }
            flyway.migrate();
        };
    }
}
