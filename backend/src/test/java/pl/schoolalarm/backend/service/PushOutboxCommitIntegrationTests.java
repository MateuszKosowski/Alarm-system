package pl.schoolalarm.backend.service;

import java.sql.Connection;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.model.PushTestRecord;
import pl.schoolalarm.backend.repository.PushEndpointRepository;
import pl.schoolalarm.backend.repository.PushEndpointRepository.Endpoint;
import pl.schoolalarm.backend.repository.PushOutboxRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Uses real Spring transaction synchronization; the database connection and provider are test doubles. */
@SpringJUnitConfig(PushOutboxCommitIntegrationTests.Config.class)
class PushOutboxCommitIntegrationTests {
    private static final short PROVIDER_ID = 3;
    private static final String TOKEN = "test-only-routing-token";

    @Autowired private DevicePushService service;
    @Autowired private PushEndpointRepository endpoints;
    @Autowired private PushOutboxRepository outbox;
    @Autowired private PushyClient client;
    @Autowired private PushOutboxDispatcher dispatcher;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private Connection connection;
    @Autowired private ApplicationEventPublisher events;

    private DeviceRecord device;
    private Endpoint endpoint;
    private UUID requestId;
    private PushTestRecord queued;

    @BeforeEach
    void prepareIsolatedFixtures() throws Exception {
        reset(endpoints, outbox, client, dispatcher, connection);
        when(connection.getAutoCommit()).thenReturn(true);
        device = new DeviceRecord(UUID.randomUUID(), UUID.randomUUID(), "Test school",
                (short) 1, "ANDROID", (short) 1, "STUDENT", Instant.now(), null);
        endpoint = new Endpoint(UUID.randomUUID(), device.id(), true);
        requestId = UUID.randomUUID();
        queued = testRecord("PENDING");
        when(endpoints.lockDevice(device.id())).thenReturn(true);
        when(endpoints.pushyProviderId()).thenReturn(PROVIDER_ID);
        when(endpoints.findActive(device.id())).thenReturn(Optional.of(endpoint));
        when(endpoints.findByToken(PROVIDER_ID, TOKEN)).thenReturn(Optional.empty());
        when(outbox.findExistingDeviceTest(device.id(), requestId)).thenReturn(Optional.empty());
        when(outbox.enqueueTest(eq(endpoint.id()), eq(requestId), any())).thenReturn(queued);
        when(client.isConfigured()).thenReturn(true);
    }

    @Test
    void newlyQueuedTestWakesOnlyAfterTheOuterTransactionCommits() throws Exception {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            assertThat(service.enqueueTest(device, requestId)).isSameAs(queued);
            verifyNoInteractions(dispatcher);
        });

        var order = inOrder(outbox, connection, dispatcher);
        order.verify(outbox).enqueueTest(eq(endpoint.id()), eq(requestId), any());
        order.verify(connection).commit();
        order.verify(dispatcher).wakeUp();
    }

    @Test
    void explicitRollbackDoesNotWakeTheDispatcher() throws Exception {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            service.enqueueTest(device, requestId);
            status.setRollbackOnly();
        });

        verify(connection).rollback();
        verify(connection, never()).commit();
        verifyNoInteractions(dispatcher);
    }

    @Test
    void failedEnqueueRollsBackWithoutWakingTheDispatcher() throws Exception {
        when(outbox.enqueueTest(eq(endpoint.id()), eq(requestId), any()))
                .thenThrow(new DataIntegrityViolationException("test-only constraint failure"));

        assertThatThrownBy(() -> service.enqueueTest(device, requestId))
                .isInstanceOf(DataIntegrityViolationException.class);

        verify(connection).rollback();
        verifyNoInteractions(dispatcher);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "PROCESSING"})
    void replayOfUnfinishedTestWakesAfterCommitWithoutAddingAnotherJob(String status) throws Exception {
        PushTestRecord existing = testRecord(status);
        when(outbox.findExistingDeviceTest(device.id(), requestId)).thenReturn(Optional.of(existing));

        assertThat(service.enqueueTest(device, requestId)).isSameAs(existing);

        verify(outbox, never()).enqueueTest(any(), any(), any());
        var order = inOrder(connection, dispatcher);
        order.verify(connection).commit();
        order.verify(dispatcher).wakeUp();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACCEPTED", "FAILED", "EXPIRED", "SKIPPED"})
    void replayOfFinishedTestDoesNotWakeTheDispatcher(String status) {
        PushTestRecord existing = testRecord(status);
        when(outbox.findExistingDeviceTest(device.id(), requestId)).thenReturn(Optional.of(existing));

        assertThat(service.enqueueTest(device, requestId)).isSameAs(existing);

        verify(outbox, never()).enqueueTest(any(), any(), any());
        verifyNoInteractions(dispatcher);
    }

    @Test
    void unregisteringActiveEndpointWakesOnlyAfterCommit() throws Exception {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            service.unregister(device);
            verifyNoInteractions(dispatcher);
        });

        verify(outbox).skipPendingForEndpoint(endpoint.id());
        verify(endpoints).setActive(endpoint.id(), false);
        var order = inOrder(connection, dispatcher);
        order.verify(connection).commit();
        order.verify(dispatcher).wakeUp();
    }

    @Test
    void unregisteringWithoutAnActiveEndpointDoesNotWakeTheDispatcher() {
        when(endpoints.findActive(device.id())).thenReturn(Optional.empty());

        service.unregister(device);

        verifyNoInteractions(outbox, dispatcher);
    }

    @Test
    void endpointRotationWakesOnlyAfterCommit() throws Exception {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            service.register(device, TOKEN);
            verifyNoInteractions(dispatcher);
        });

        verify(outbox).skipPendingForEndpoint(endpoint.id());
        verify(endpoints).setActive(endpoint.id(), false);
        verify(endpoints).create(device.id(), PROVIDER_ID, TOKEN);
        var order = inOrder(connection, dispatcher);
        order.verify(connection).commit();
        order.verify(dispatcher).wakeUp();
    }

    @Test
    void failedEndpointRotationDoesNotWakeForItsRolledBackDeactivation() throws Exception {
        when(endpoints.create(device.id(), PROVIDER_ID, TOKEN))
                .thenThrow(new DataIntegrityViolationException("test-only duplicate token"));

        assertThatThrownBy(() -> service.register(device, TOKEN)).isInstanceOf(PushApiException.class);

        verify(connection).rollback();
        verifyNoInteractions(dispatcher);
    }

    @Test
    void keepingAnAlreadyActiveTokenDoesNotWakeTheDispatcher() {
        when(endpoints.findByToken(PROVIDER_ID, TOKEN)).thenReturn(Optional.of(endpoint));

        service.register(device, TOKEN);

        verifyNoInteractions(outbox, dispatcher);
    }

    @Test
    void eventWithoutTransactionDoesNotPretendThatWorkWasCommitted() {
        events.publishEvent(new PushOutboxChanged());

        verifyNoInteractions(dispatcher);
    }

    private PushTestRecord testRecord(String status) {
        Instant now = Instant.now();
        return new PushTestRecord(UUID.randomUUID(), status, now, now.plusSeconds(120), 0, null);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean Connection connection() { return mock(Connection.class); }

        @Bean
        DataSource dataSource(Connection connection) throws Exception {
            DataSource source = mock(DataSource.class);
            when(source.getConnection()).thenReturn(connection);
            return source;
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean PushEndpointRepository endpoints() { return mock(PushEndpointRepository.class); }
        @Bean PushOutboxRepository outbox() { return mock(PushOutboxRepository.class); }
        @Bean PushyClient client() { return mock(PushyClient.class); }
        @Bean PushyProperties properties() { return new PushyProperties(); }
        @Bean PushOutboxDispatcher dispatcher() { return mock(PushOutboxDispatcher.class); }

        @Bean
        DevicePushService service(PushEndpointRepository endpoints, PushOutboxRepository outbox,
                                  PushyClient client, PushyProperties properties, ApplicationEventPublisher events) {
            return new DevicePushService(endpoints, outbox, client, properties, events);
        }

        @Bean
        PushOutboxEventListener listener(PushOutboxDispatcher dispatcher) {
            return new PushOutboxEventListener(dispatcher);
        }
    }
}
