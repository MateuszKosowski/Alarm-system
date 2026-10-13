package pl.schoolalarm.backend.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

class TestDatabaseConfigurationTest {
    @ParameterizedTest
    @ValueSource(strings = {"alarm", "latest", "contest", "production_testdata"})
    void rejectsNonTestDatabaseBeforeRunningAnyMigrations(String database) throws Exception {
        Flyway flyway = flywayFor(database);
        FlywayMigrationStrategy strategy = new TestDatabaseConfiguration().testDatabaseMigrationStrategy();

        assertThatThrownBy(() -> strategy.migrate(flyway)).isInstanceOf(IllegalStateException.class);

        verify(flyway, never()).migrate();
    }

    @ParameterizedTest
    @ValueSource(strings = {"alarm_test", "alarm-test", "test", "alarm_test_review"})
    void permitsExplicitTestDatabaseSegments(String database) throws Exception {
        Flyway flyway = flywayFor(database);

        new TestDatabaseConfiguration().testDatabaseMigrationStrategy().migrate(flyway);

        verify(flyway).migrate();
    }

    private Flyway flywayFor(String database) throws Exception {
        Flyway flyway = mock(Flyway.class);
        Configuration configuration = mock(Configuration.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet result = mock(ResultSet.class);
        ResultSetMetaData metadata = mock(ResultSetMetaData.class);
        when(flyway.getConfiguration()).thenReturn(configuration);
        when(configuration.getDataSource()).thenReturn(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SELECT current_database()")).thenReturn(result);
        when(result.next()).thenReturn(true, false);
        when(result.getMetaData()).thenReturn(metadata);
        when(metadata.getColumnCount()).thenReturn(1);
        when(result.getString(1)).thenReturn(database);
        return flyway;
    }
}
