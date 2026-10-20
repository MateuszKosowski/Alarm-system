package pl.schoolalarm.backend.repository;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.model.PushTestRecord;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "alarm.pushy.secret-api-key=test-only-pushy-secret",
        "alarm.push-outbox.enabled=false"
})
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
class PushOutboxRepositoryIntegrationTests {

    private static final Duration LEASE = Duration.ofSeconds(30);
    private static final Duration TTL = Duration.ofSeconds(120);
    private static final int MAX_ATTEMPTS = 3;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PushOutboxRepository outbox;

    @Autowired
    private DeviceApiTokenService apiTokens;

    @Autowired
    private PlatformTransactionManager transactions;

    private UUID device;
    private UUID endpoint;
    private UUID school;

    @BeforeEach
    void requireAnIsolatedDatabaseBeforeCreatingFixtures() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .containsIgnoringCase("test");
        school = jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "Push outbox test school " + UUID.randomUUID());
        device = jdbc.queryForObject("""
                INSERT INTO devices (school_id, platform_id, role_id, api_token_hash)
                VALUES (?, 1, 1, ?) RETURNING id
                """, UUID.class, school, apiTokens.hash(apiTokens.generate()));
        endpoint = jdbc.queryForObject("""
                INSERT INTO push_endpoints (device_id, provider_id, token)
                VALUES (?, (SELECT id FROM push_providers WHERE name = 'PUSHY'), ?) RETURNING id
                """, UUID.class, device, UUID.randomUUID().toString().replace("-", ""));
    }

    @AfterEach
    void removeOnlyThisTestsFixturesIncludingTheCommittedConcurrencyTest() {
        if (endpoint != null) {
            jdbc.update("DELETE FROM notification_outbox WHERE push_endpoint_id = ?", endpoint);
            jdbc.update("DELETE FROM push_endpoints WHERE id = ?", endpoint);
        }
        if (device != null) {
            jdbc.update("DELETE FROM alarm_history WHERE triggered_by_device_id = ?", device);
            jdbc.update("DELETE FROM devices WHERE id = ?", device);
        }
        if (school != null) {
            jdbc.update("DELETE FROM schools WHERE id = ?", school);
        }
    }

    @Test
    void aClaimIncrementsTheAttemptCountAndCannotBeClaimedTwice() {
        PushTestRecord queued = enqueue();

        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();

        assertThat(claim.id()).isEqualTo(queued.eventId());
        assertThat(claim.endpointId()).isEqualTo(endpoint);
        assertThat(claim.attemptCount()).isEqualTo(1);
        assertThat(claim.lockToken()).isNotNull();
        assertThat(claim.createdAt()).isEqualTo(queued.createdAt());
        assertThat(claim.expiresAt()).isEqualTo(queued.expiresAt());
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
        assertThat(outbox.isSendable(claim)).isTrue();
        assertThat(current(queued).status()).isEqualTo("PROCESSING");
    }

    @Test
    void noWakeIsNeededWhenTheQueueIsEmptyOrItsOnlyTestHasCompleted() {
        assertThat(outbox.nextWakeDelay()).isEmpty();

        enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        outbox.accept(claim, "test-only-provider-message-id");

        assertThat(outbox.nextWakeDelay()).isEmpty();
    }

    @Test
    void aFutureRetrySchedulesAWakeRelativeToTheDatabaseClock() {
        PushTestRecord queued = enqueue();
        jdbc.update("""
                UPDATE notification_outbox
                SET next_attempt_at = clock_timestamp() + INTERVAL '10 seconds 750 milliseconds'
                WHERE id = ?
                """, queued.eventId());

        Duration delay = outbox.nextWakeDelay().orElseThrow();

        assertThat(delay).isBetween(Duration.ofSeconds(9), Duration.ofMillis(10_750));
        assertThat(delay.getNano()).isNotZero();
    }

    @Test
    void anUnfinishedClaimSchedulesItsLeaseExpiryWithoutReclaimingItEarly() {
        PushTestRecord queued = enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();

        Duration delay = outbox.nextWakeDelay().orElseThrow();

        assertThat(delay).isBetween(Duration.ofSeconds(20), LEASE);
        assertThat(current(queued).status()).isEqualTo("PROCESSING");
        assertThat(outbox.isSendable(claim)).isTrue();
    }

    @Test
    void expiryWakesTheWorkerBeforeARetryScheduledAfterTheMessageLifetime() {
        PushTestRecord queued = enqueue();
        jdbc.update("""
                UPDATE notification_outbox
                SET next_attempt_at = clock_timestamp() + INTERVAL '1 minute',
                    expires_at = clock_timestamp() + INTERVAL '10 seconds'
                WHERE id = ?
                """, queued.eventId());

        assertThat(outbox.nextWakeDelay().orElseThrow())
                .isBetween(Duration.ofSeconds(8), Duration.ofSeconds(10));
    }

    @Test
    void alreadyDuePendingJobsAndExpiredLeasesWakeImmediately() {
        PushTestRecord queued = enqueue();

        assertThat(outbox.nextWakeDelay()).contains(Duration.ZERO);

        outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        jdbc.update("""
                UPDATE notification_outbox SET locked_until = clock_timestamp() - INTERVAL '1 second'
                WHERE id = ?
                """, queued.eventId());

        assertThat(outbox.nextWakeDelay()).contains(Duration.ZERO);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void parallelWorkersSkipEachOthersLockedRowsInsteadOfClaimingTheSameEvent() throws Exception {
        PushTestRecord firstEvent = enqueue();
        PushTestRecord secondEvent = enqueue();
        CountDownLatch firstClaimed = new CountDownLatch(1);
        CountDownLatch releaseFirstTransaction = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstWorker = workers.submit(() -> transaction.execute(ignored -> {
                PushOutboxJob job = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
                firstClaimed.countDown();
                try {
                    if (!releaseFirstTransaction.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("The test did not release the first claim transaction");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("The claim test was interrupted", exception);
                }
                return job;
            }));
            try {
                assertThat(firstClaimed.await(5, TimeUnit.SECONDS)).isTrue();
                var secondWorker = workers.submit(() -> outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow());
                PushOutboxJob secondClaim = secondWorker.get(5, TimeUnit.SECONDS);
                assertThat(secondClaim.id()).isIn(firstEvent.eventId(), secondEvent.eventId());
                releaseFirstTransaction.countDown();
                PushOutboxJob firstClaim = firstWorker.get(5, TimeUnit.SECONDS);
                assertThat(firstClaim.id()).isIn(firstEvent.eventId(), secondEvent.eventId());
                assertThat(firstClaim.id()).isNotEqualTo(secondClaim.id());
            } finally {
                releaseFirstTransaction.countDown();
            }
        }
    }

    @Test
    void retriesPreserveTheRemoteEventIdentityAndOriginalExpiration() {
        PushTestRecord queued = enqueue();
        PushOutboxJob first = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();

        outbox.fail(first, "PROVIDER_UNAVAILABLE", true, Duration.ofSeconds(10), MAX_ATTEMPTS);
        assertThat(current(queued).status()).isEqualTo("PENDING");
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
        jdbc.update("UPDATE notification_outbox SET next_attempt_at = CURRENT_TIMESTAMP WHERE id = ?",
                queued.eventId());

        PushOutboxJob second = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.createdAt()).isEqualTo(first.createdAt());
        assertThat(second.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(second.attemptCount()).isEqualTo(2);
        assertThat(second.lockToken()).isNotEqualTo(first.lockToken());
        outbox.accept(second, "test-only-provider-message-id");

        assertThat(current(queued).status()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("SELECT provider_message_id FROM notification_outbox WHERE id = ?",
                String.class, queued.eventId())).isEqualTo("test-only-provider-message-id");
        assertThat(jdbc.queryForObject("SELECT lock_token FROM notification_outbox WHERE id = ?",
                UUID.class, queued.eventId())).isNull();
    }

    @Test
    void anExpiredLeaseIsRecoveredAndItsPreviousWorkerCannotAcknowledgeTheNewClaim() {
        PushTestRecord queued = enqueue();
        PushOutboxJob oldClaim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        jdbc.update("""
                UPDATE notification_outbox SET locked_until = CURRENT_TIMESTAMP - INTERVAL '1 second'
                WHERE id = ?
                """, queued.eventId());

        outbox.recoverExpiredJobs(MAX_ATTEMPTS);
        PushOutboxJob newClaim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(newClaim.lockToken()).isNotEqualTo(oldClaim.lockToken());
        outbox.accept(oldClaim, "stale-worker-must-not-win");

        assertThat(current(queued).status()).isEqualTo("PROCESSING");
        assertThat(jdbc.queryForObject("SELECT provider_message_id FROM notification_outbox WHERE id = ?",
                String.class, queued.eventId())).isNull();
        outbox.accept(newClaim, "current-worker-accepted");
        assertThat(current(queued).status()).isEqualTo("ACCEPTED");
    }

    @Test
    void anExpiredWorkerCannotSkipAnEventThatShouldBeRecoveredForAnotherAttempt() {
        PushTestRecord queued = enqueue();
        PushOutboxJob expiredClaim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        jdbc.update("""
                UPDATE notification_outbox SET locked_until = CURRENT_TIMESTAMP - INTERVAL '1 second'
                WHERE id = ?
                """, queued.eventId());
        assertThat(outbox.isSendable(expiredClaim)).isFalse();

        outbox.skip(expiredClaim);

        assertThat(current(queued).status()).isEqualTo("PROCESSING");
        outbox.recoverExpiredJobs(MAX_ATTEMPTS);
        PushOutboxJob recovered = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(recovered.id()).isEqualTo(expiredClaim.id());
        assertThat(recovered.lockToken()).isNotEqualTo(expiredClaim.lockToken());
        assertThat(recovered.attemptCount()).isEqualTo(2);
    }

    @Test
    void aClaimCannotBeSentIfItsCapturedRoutingTokenHasChanged() {
        PushTestRecord queued = enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(outbox.isSendable(claim)).isTrue();

        jdbc.update("UPDATE push_endpoints SET token = ? WHERE id = ?",
                UUID.randomUUID().toString().replace("-", ""), endpoint);

        assertThat(outbox.isSendable(claim)).isFalse();
        assertThat(current(queued).status()).isEqualTo("PROCESSING");
        assertThat(claim.id()).isEqualTo(queued.eventId());
    }

    @Test
    void permanentProviderFailuresAreNeverRetried() {
        PushTestRecord queued = enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();

        outbox.fail(claim, "INVALID_PUSH_TOKEN", false, Duration.ofSeconds(1), MAX_ATTEMPTS);

        assertThat(current(queued).status()).isEqualTo("FAILED");
        assertThat(current(queued).errorCode()).isEqualTo("INVALID_PUSH_TOKEN");
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
    }

    @Test
    void reachingTheAttemptLimitStopsRetriesEvenForTemporaryFailures() {
        PushTestRecord queued = enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, 1).orElseThrow();

        outbox.fail(claim, "PROVIDER_UNAVAILABLE", true, Duration.ofSeconds(1), 1);

        assertThat(current(queued).status()).isEqualTo("FAILED");
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
    }

    @Test
    void expiredMessagesAreNotClaimedForDelivery() {
        PushTestRecord queued = enqueue();
        jdbc.update("""
                UPDATE notification_outbox
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '3 minutes',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 minute'
                WHERE id = ?
                """, queued.eventId());

        outbox.recoverExpiredJobs(MAX_ATTEMPTS);

        assertThat(current(queued).status()).isEqualTo("EXPIRED");
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
    }

    @Test
    void aDisabledEndpointAndARevokedDeviceCredentialMakeExistingClaimsUnsendable() {
        PushTestRecord queued = enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(outbox.isSendable(claim)).isTrue();

        jdbc.update("UPDATE push_endpoints SET active = FALSE WHERE id = ?", endpoint);
        assertThat(outbox.isSendable(claim)).isFalse();
        jdbc.update("UPDATE push_endpoints SET active = TRUE WHERE id = ?", endpoint);
        assertThat(outbox.isSendable(claim)).isTrue();
        jdbc.update("UPDATE devices SET api_token_hash = NULL WHERE id = ?", device);
        assertThat(outbox.isSendable(claim)).isFalse();
        assertThat(current(queued).eventId()).isEqualTo(claim.id());
    }

    @Test
    void anInstallationThatNoLongerHasASupportedRoleCannotBeDeliveredOrRecoveredForRetry() {
        PushTestRecord queued = enqueue();
        PushOutboxJob claim = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(outbox.isSendable(claim)).isTrue();
        Short otherRole = jdbc.queryForObject("""
                INSERT INTO roles (id, code) SELECT max(id) + 1, 'OUTBOX_INTEGRATION_ONLY' FROM roles RETURNING id
                """, Short.class);
        jdbc.update("UPDATE devices SET role_id = ? WHERE id = ?", otherRole, device);
        assertThat(outbox.isSendable(claim)).isFalse();
        jdbc.update("UPDATE notification_outbox SET locked_until = clock_timestamp() - INTERVAL '1 second' WHERE id = ?",
                queued.eventId());

        outbox.recoverExpiredJobs(MAX_ATTEMPTS);

        assertThat(current(queued).status()).isEqualTo("SKIPPED");
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
    }

    @Test
    void disablingAnEndpointSkipsPendingJobsWithoutRemovingTheirAuditHistory() {
        PushTestRecord queued = enqueue();
        jdbc.update("UPDATE push_endpoints SET active = FALSE WHERE id = ?", endpoint);

        outbox.skipPendingForEndpoint(endpoint);

        assertThat(current(queued).status()).isEqualTo("SKIPPED");
        assertThat(outbox.claimNext(LEASE, MAX_ATTEMPTS)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE id = ?", Long.class,
                queued.eventId())).isEqualTo(1);
    }

    @Test
    void schoolEventsShareALogicalIdentityAndAreNowEligibleForTheWorker() {
        Short category = jdbc.queryForObject("""
                INSERT INTO alarm_categories (id, name, message, threat_level)
                SELECT coalesce(max(id), 0) + 1, 'Outbox integration category', 'Test fixture only', 0
                FROM alarm_categories RETURNING id
                """, Short.class);
        UUID alarm = jdbc.queryForObject("""
                INSERT INTO alarm_history (school_id, alarm_category_id, message,
                    triggered_by_device_id, expires_at)
                VALUES (?, ?, 'Test fixture only', ?, CURRENT_TIMESTAMP + INTERVAL '2 minutes') RETURNING id
                """, UUID.class, school, category, device);
        UUID realEvent = jdbc.queryForObject("""
                INSERT INTO notification_outbox (alarm_history_id, push_endpoint_id, event_type, message, expires_at,
                    event_id, alarm_revision)
                SELECT ?, ?, 'START', 'Test fixture only', CURRENT_TIMESTAMP + INTERVAL '2 minutes', start_event_id, 1
                FROM alarm_history WHERE id = ? RETURNING id
                """, UUID.class, alarm, endpoint, alarm);

        outbox.recoverExpiredJobs(MAX_ATTEMPTS);

        PushOutboxJob claimed = outbox.claimNext(LEASE, MAX_ATTEMPTS).orElseThrow();
        assertThat(claimed.id()).isEqualTo(realEvent);
        assertThat(claimed.eventType()).isEqualTo("START");
        assertThat(claimed.eventId()).isEqualTo(jdbc.queryForObject(
                "SELECT start_event_id FROM alarm_history WHERE id = ?", UUID.class, alarm));
        assertThat(claimed.alarmId()).isEqualTo(alarm);
        assertThat(claimed.schoolId()).isEqualTo(school);
        assertThat(claimed.revision()).isEqualTo(1);
        assertThat(outbox.isSendable(claimed)).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM notification_outbox WHERE id = ?", String.class,
                realEvent)).isEqualTo("PROCESSING");
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM notification_outbox WHERE id = ?", Integer.class,
                realEvent)).isEqualTo(1);
        assertThat(outbox.nextWakeDelay()).isPresent();
    }

    private PushTestRecord enqueue() {
        return outbox.enqueueTest(endpoint, UUID.randomUUID(), TTL);
    }

    private PushTestRecord current(PushTestRecord queued) {
        return outbox.findTest(device, queued.eventId()).orElseThrow();
    }
}
