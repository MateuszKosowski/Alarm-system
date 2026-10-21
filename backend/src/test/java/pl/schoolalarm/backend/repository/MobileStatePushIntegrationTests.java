package pl.schoolalarm.backend.repository;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.model.MobileStatePushJob;
import pl.schoolalarm.backend.security.PushBindingSecrets;
import pl.schoolalarm.backend.service.AdminDeletionService;
import pl.schoolalarm.backend.service.PushOutboxDispatcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
class MobileStatePushIntegrationTests {
    private static final Duration LEASE = Duration.ofSeconds(30);
    @Autowired JdbcTemplate jdbc;
    @Autowired MobileStatePushRepository outbox;
    @Autowired PushOutboxRepository alarms;
    @Autowired AdminDeletionService deletion;
    @Autowired PushBindingSecrets secrets;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean PushOutboxDispatcher dispatcher;

    @BeforeEach
    void isolatePendingJobsInsideTheTestTransaction() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
        jdbc.update("DELETE FROM mobile_state_outbox");
        clearInvocations(dispatcher);
    }

    @Test
    void schoolDeletionPersistsEncryptedHintsForAllActiveAndroidRoutesThatSurviveHardDeletion() {
        Fixture fixture = fixture();
        UUID second = device(fixture.school(), 1);
        route(second, "second-active-route", true);
        UUID inactive = device(fixture.school(), 1);
        route(inactive, "inactive-route", false);
        UUID ios = device(fixture.school(), 2);
        route(ios, "ios-route", true);

        deletion.deleteSchool(fixture.school(), fixture.name(), "test-admin");

        assertThat(count("schools", fixture.school())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM devices WHERE school_id=?", Integer.class, fixture.school())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM mobile_state_outbox", Integer.class)).isEqualTo(2);
        assertThat(alarms.nextWakeDelay()).contains(Duration.ZERO);
        MobileStatePushJob first = outbox.claimNext(LEASE, 5).orElseThrow();
        MobileStatePushJob next = outbox.claimNext(LEASE, 5).orElseThrow();
        assertThat(java.util.Set.of(first.deviceId(), next.deviceId())).containsExactlyInAnyOrder(fixture.device(), second);
        for (MobileStatePushJob job : java.util.List.of(first, next)) {
            String token = job.deviceId().equals(fixture.device()) ? fixture.token() : "second-active-route";
            assertThat(job.encryptedToken()).startsWith("v1:").doesNotContain(token);
            assertThat(job.toString()).doesNotContain(job.encryptedToken(), token);
            assertThat(secrets.decrypt(job.deviceId(), job.id(), context(job.schoolId()), job.encryptedToken())).isEqualTo(token);
            assertThatThrownBy(() -> secrets.decrypt(job.deviceId(), UUID.randomUUID(), context(job.schoolId()), job.encryptedToken()))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(outbox.complete(job, null, false, Duration.ZERO, 5)).isTrue();
            assertThat(jdbc.queryForObject("SELECT encrypted_token IS NULL AND status='ACCEPTED' FROM mobile_state_outbox WHERE id=?",
                    Boolean.class, job.id())).isTrue();
        }
        assertThat(alarms.nextWakeDelay()).isEmpty();
        verify(dispatcher, never()).wakeUp(); // Uncommitted changes must not wake the external sender.
    }

    @Test
    void deviceDeletionNotifiesOnlyTheRemovedMembershipAndKeepsSchoolAndOtherDevice() {
        Fixture fixture = fixture();
        UUID other = device(fixture.school(), 1);
        route(other, "other-route", true);
        deletion.deleteDevice(fixture.device(), fixture.device().toString(), "test-admin");
        assertThat(count("devices", fixture.device())).isZero();
        assertThat(count("devices", other)).isEqualTo(1);
        assertThat(count("schools", fixture.school())).isEqualTo(1);
        MobileStatePushJob job = outbox.claimNext(LEASE, 5).orElseThrow();
        assertThat(job.deviceId()).isEqualTo(fixture.device());
        assertThat(outbox.claimNext(LEASE, 5)).isEmpty();
    }

    @Test
    void failedDeletionRollsBackHintAndOnlyACommittedDeletionWakesTheDispatcher() {
        Fixture fixture = fixture();
        assertThatThrownBy(() -> deletion.deleteSchool(fixture.school(), "wrong", "test-admin"))
                .isInstanceOf(AdminDeletionService.ConfirmationMismatch.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM mobile_state_outbox", Integer.class)).isZero();
        assertThat(count("schools", fixture.school())).isEqualTo(1);
        verify(dispatcher, never()).wakeUp();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void transactionRollbackRestoresDeletedMembershipAndCommitAloneTriggersSending() {
        Fixture fixture = fixture();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                deletion.deleteSchool(fixture.school(), fixture.name(), "test-admin");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM mobile_state_outbox WHERE school_id=?",
                        Integer.class, fixture.school())).isEqualTo(1);
                transaction.setRollbackOnly();
            });
            assertThat(count("schools", fixture.school())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM mobile_state_outbox WHERE school_id=?", Integer.class, fixture.school())).isZero();
            verify(dispatcher, never()).wakeUp();

            deletion.deleteSchool(fixture.school(), fixture.name(), "test-admin");

            assertThat(count("schools", fixture.school())).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM mobile_state_outbox WHERE school_id=?", Integer.class, fixture.school())).isEqualTo(1);
            verify(dispatcher, org.mockito.Mockito.atLeastOnce()).wakeUp();
        } finally {
            jdbc.update("DELETE FROM mobile_state_outbox WHERE school_id=?", fixture.school());
            jdbc.update("DELETE FROM push_endpoints WHERE device_id=?", fixture.device());
            jdbc.update("DELETE FROM devices WHERE school_id=?", fixture.school());
            jdbc.update("DELETE FROM schools WHERE id=?", fixture.school());
        }
    }

    @Test
    void retriesAndRestartRecoveryKeepEventAndExpiryAndOldClaimsCannotCompleteNewAttempts() {
        Fixture fixture = fixture();
        deletion.deleteDevice(fixture.device(), fixture.device().toString(), "test-admin");
        MobileStatePushJob first = outbox.claimNext(LEASE, 5).orElseThrow();
        assertThat(outbox.claimNext(LEASE, 5)).isEmpty();
        assertThat(outbox.complete(first, "TRANSPORT_ERROR", true, Duration.ofSeconds(2), 5)).isTrue();
        assertThat(outbox.claimNext(LEASE, 5)).isEmpty();
        assertThat(alarms.nextWakeDelay()).hasValueSatisfying(delay -> assertThat(delay).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(2)));
        jdbc.update("UPDATE mobile_state_outbox SET next_attempt_at=clock_timestamp()-INTERVAL '1 second' WHERE id=?", first.id());
        MobileStatePushJob retry = outbox.claimNext(LEASE, 5).orElseThrow();
        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(retry.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(retry.attemptCount()).isEqualTo(2);
        assertThat(outbox.complete(first, null, false, Duration.ZERO, 5)).isFalse();

        jdbc.update("UPDATE mobile_state_outbox SET locked_until=clock_timestamp()-INTERVAL '1 second' WHERE id=?", retry.id());
        outbox.recover(5); // The same recovery runs once at backend startup and for expired leases.
        MobileStatePushJob recovered = outbox.claimNext(LEASE, 5).orElseThrow();
        assertThat(recovered.id()).isEqualTo(first.id());
        assertThat(recovered.attemptCount()).isEqualTo(3);
        assertThat(outbox.complete(retry, null, false, Duration.ZERO, 5)).isFalse();
        assertThat(outbox.complete(recovered, "INVALID_RECIPIENT", false, Duration.ZERO, 5)).isTrue();
        assertThat(jdbc.queryForObject("SELECT encrypted_token IS NULL AND status='FAILED' FROM mobile_state_outbox WHERE id=?",
                Boolean.class, first.id())).isTrue();
        assertThat(alarms.nextWakeDelay()).isEmpty();
    }

    @Test
    void expiredOrExhaustedJobsEraseRoutingCiphertextAndAreNeverSentAgain() {
        Fixture fixture = fixture();
        deletion.deleteDevice(fixture.device(), fixture.device().toString(), "test-admin");
        jdbc.update("UPDATE mobile_state_outbox SET created_at=clock_timestamp()-INTERVAL '10 minutes', expires_at=clock_timestamp()-INTERVAL '1 second'");
        outbox.recover(5);
        assertThat(outbox.claimNext(LEASE, 5)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT encrypted_token IS NULL AND status='EXPIRED' FROM mobile_state_outbox", Boolean.class)).isTrue();

        Fixture second = fixture();
        deletion.deleteDevice(second.device(), second.device().toString(), "test-admin");
        MobileStatePushJob claim = outbox.claimNext(LEASE, 1).orElseThrow();
        jdbc.update("UPDATE mobile_state_outbox SET locked_until=clock_timestamp()-INTERVAL '1 second' WHERE id=?", claim.id());
        outbox.recover(1);
        assertThat(outbox.claimNext(LEASE, 1)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT encrypted_token IS NULL AND status='FAILED' FROM mobile_state_outbox WHERE id=?", Boolean.class, claim.id())).isTrue();
    }

    private Fixture fixture() {
        String name = "Mobile state test " + UUID.randomUUID();
        UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES (?) RETURNING id", UUID.class, name);
        UUID device = device(school, 1);
        String token = "test-route-" + UUID.randomUUID();
        route(device, token, true);
        return new Fixture(school, device, name, token);
    }

    private UUID device(UUID school, int platform) {
        return jdbc.queryForObject("INSERT INTO devices(school_id,platform_id,role_id,api_token_hash) VALUES (?,?,1,?) RETURNING id",
                UUID.class, school, platform, PushBindingSecrets.hash(UUID.randomUUID().toString()));
    }

    private void route(UUID device, String token, boolean active) {
        jdbc.update("INSERT INTO push_endpoints(device_id,provider_id,token,active) VALUES (?,1,?,?)", device, token, active);
    }

    private int count(String table, UUID id) { return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id=?", Integer.class, id); }
    private static String context(UUID school) { return "state_changed:v1:" + school; }
    private record Fixture(UUID school, UUID device, String name, String token) { }
}
