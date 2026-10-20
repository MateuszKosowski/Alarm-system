package pl.schoolalarm.backend.service;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.dto.DeviceJoinRequest;
import pl.schoolalarm.backend.model.PlatformCode;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class MembershipJoinConcurrencyIntegrationTests {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DeviceService devices;
    @Autowired private DeviceApiTokenService tokens;

    @Test
    void concurrentRetriesCreateOnePersonAndInstallationAndReturnOneCredential() throws Exception {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
        UUID school = jdbc.queryForObject("INSERT INTO schools (name) VALUES ('Concurrent membership test') RETURNING id", UUID.class);
        UUID requestId = UUID.randomUUID();
        String code = tokens.generate();
        jdbc.update("INSERT INTO school_join_codes (school_id,role_id,code,expires_at) VALUES (?,2,?,CURRENT_TIMESTAMP + INTERVAL '1 hour')", school, code);
        DeviceJoinRequest request = new DeviceJoinRequest(code, PlatformCode.ANDROID, "Anna", "Nowak", requestId, tokens.generate());
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> {
                start.await();
                return devices.join(request);
            });
            var second = executor.submit(() -> {
                start.await();
                return devices.join(request);
            });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM devices WHERE school_id = ?", Long.class, school)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM persons WHERE school_id = ?", Long.class, school)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_join_attempts WHERE request_id = ?", Long.class, requestId)).isEqualTo(1);
        } finally {
            // Only fixtures created by this test, in a verified separate PostgreSQL test database.
            jdbc.update("DELETE FROM membership_join_attempts WHERE request_id = ?", requestId);
            jdbc.update("DELETE FROM devices WHERE school_id = ?", school);
            jdbc.update("DELETE FROM persons WHERE school_id = ?", school);
            jdbc.update("DELETE FROM school_join_codes WHERE school_id = ?", school);
            jdbc.update("DELETE FROM schools WHERE id = ?", school);
        }
    }
}
