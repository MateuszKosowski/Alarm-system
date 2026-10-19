package pl.schoolalarm.backend.service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushTestRecord;
import pl.schoolalarm.backend.model.PushySendResult;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Real commits, PostgreSQL and task schedulers; the provider is always a test double. */
@SpringBootTest(properties = {
        "alarm.pushy.secret-api-key=test-only-pushy-secret",
        "alarm.push-outbox.enabled=true"
})
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PushOutboxDispatchIntegrationTests {
    private static final String PROVIDER_MESSAGE_ID = "test-only-provider-acceptance";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DevicePushService service;
    @Autowired private PushOutboxDispatcher dispatcher;
    @Autowired private DeviceApiTokenService apiTokens;
    @Autowired private PlatformTransactionManager transactions;

    @MockitoBean private PushyClient client;

    private UUID schoolId;
    private UUID deviceId;
    private UUID endpointId;
    private DeviceRecord device;
    private String routingToken;
    private CountDownLatch sent;
    private AtomicReference<Thread> senderThread;

    @BeforeEach
    void createOnlyIsolatedFixturesAndStubTheProvider() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .matches("(?i).*([_-]test($|[_-])).*");
        schoolId = jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "Push dispatch test school " + UUID.randomUUID());
        deviceId = jdbc.queryForObject("""
                INSERT INTO devices (school_id, platform_id, role_id, api_token_hash)
                VALUES (?, 1, 1, ?) RETURNING id
                """, UUID.class, schoolId, apiTokens.hash(apiTokens.generate()));
        routingToken = UUID.randomUUID().toString().replace("-", "");
        endpointId = jdbc.queryForObject("""
                INSERT INTO push_endpoints (device_id, provider_id, token)
                VALUES (?, (SELECT id FROM push_providers WHERE name = 'PUSHY'), ?) RETURNING id
                """, UUID.class, deviceId, routingToken);
        device = new DeviceRecord(deviceId, schoolId, "Push dispatch test school", (short) 1,
                "ANDROID", (short) 1, "STUDENT", Instant.now(), null);
        sent = new CountDownLatch(1);
        senderThread = new AtomicReference<>();
        when(client.isConfigured()).thenReturn(true);
        when(client.sendTest(anyString(), any(), anyString(), any(), any())).thenAnswer(invocation -> {
            senderThread.set(Thread.currentThread());
            sent.countDown();
            return new PushySendResult(PROVIDER_MESSAGE_ID);
        });
    }

    @AfterEach
    void removeOnlyThisTestsCommittedFixtures() throws Exception {
        if (endpointId != null) {
            // Let an already accepted asynchronous send finish its final queue scan before cleanup.
            awaitIdle();
            jdbc.update("DELETE FROM notification_outbox WHERE push_endpoint_id = ?", endpointId);
            jdbc.update("DELETE FROM push_endpoints WHERE id = ?", endpointId);
        }
        if (deviceId != null) jdbc.update("DELETE FROM devices WHERE id = ?", deviceId);
        if (schoolId != null) jdbc.update("DELETE FROM schools WHERE id = ?", schoolId);
    }

    @Test
    void commitStartsAnAsynchronousSendAndPersistsProviderAcceptance() throws Exception {
        PushTestRecord queued = new TransactionTemplate(transactions).execute(status -> {
            PushTestRecord record = service.enqueueTest(device, UUID.randomUUID());
            verify(client, never()).sendTest(anyString(), any(), anyString(), any(), any());
            assertThat(record.status()).isEqualTo("PENDING");
            return record;
        });

        assertThat(queued).isNotNull();
        assertThat(sent.await(5, TimeUnit.SECONDS)).isTrue();
        awaitStatus(queued.eventId(), "ACCEPTED");
        assertThat(senderThread.get()).isNotEqualTo(Thread.currentThread());
        verify(client).sendTest(routingToken, queued.eventId(), "Alarm testowy — to tylko próba.",
                queued.createdAt(), queued.expiresAt());
        assertThat(Duration.between(queued.createdAt(), queued.expiresAt())).isEqualTo(Duration.ofSeconds(120));
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM notification_outbox WHERE id = ?",
                Integer.class, queued.eventId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT provider_message_id FROM notification_outbox WHERE id = ?",
                String.class, queued.eventId())).isEqualTo(PROVIDER_MESSAGE_ID);
    }

    @Test
    void rollbackCreatesNeitherAProviderCallNorADurableJob() throws Exception {
        PushTestRecord rolledBack = new TransactionTemplate(transactions).execute(status -> {
            PushTestRecord record = service.enqueueTest(device, UUID.randomUUID());
            verify(client, never()).sendTest(anyString(), any(), anyString(), any(), any());
            status.setRollbackOnly();
            return record;
        });

        assertThat(rolledBack).isNotNull();
        assertThat(sent.await(250, TimeUnit.MILLISECONDS)).isFalse();
        verify(client, never()).sendTest(anyString(), any(), anyString(), any(), any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox WHERE id = ?",
                Integer.class, rolledBack.eventId())).isZero();
    }

    private void awaitStatus(UUID eventId, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        String actual;
        do {
            actual = jdbc.queryForObject("SELECT status FROM notification_outbox WHERE id = ?", String.class, eventId);
            if (expected.equals(actual)) return;
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        assertThat(actual).isEqualTo(expected);
    }

    private void awaitIdle() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        Object state;
        do {
            state = dispatcher.health().getDetails().get("state");
            if ("IDLE".equals(state)) return;
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        assertThat(state).isEqualTo("IDLE");
    }
}
