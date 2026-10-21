package pl.schoolalarm.backend.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.config.SchoolAlarmProperties;
import pl.schoolalarm.backend.model.MobileStatePushJob;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.repository.MobileStatePushRepository;
import pl.schoolalarm.backend.repository.PushOutboxRepository;
import pl.schoolalarm.backend.security.PushBindingSecrets;
import pl.schoolalarm.backend.service.PushyDeliveryException.Code;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class MobileStatePushWorkerTest {
    private final PushOutboxRepository alarms = mock(PushOutboxRepository.class);
    private final MobileStatePushRepository state = mock(MobileStatePushRepository.class);
    private final PushyClient client = mock(PushyClient.class);
    private final PushBindingSecrets secrets = mock(PushBindingSecrets.class);
    private final PushOutboxProperties properties = new PushOutboxProperties();
    private final Instant issued = Instant.now();
    private final MobileStatePushJob job = new MobileStatePushJob(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "encrypted-route", issued, issued.plusSeconds(120), UUID.randomUUID(), 1);

    @Test
    void decryptsOnlyAtDeliverySendsSilentScopedHintAndErasesRouteOnlyAfterProviderSuccess() {
        configureState();
        try (PushOutboxWorker worker = worker()) {
            assertThat(worker.processBatch()).isEqualTo(1);
        }
        verify(client).sendStateChanged("test-routing-token", job.id(), job.deviceId(), job.schoolId(), job.createdAt(), job.expiresAt());
        verify(state).complete(job, null, false, Duration.ZERO, properties.getMaxAttempts());
        verify(client, never()).sendAlarm(any());
        verify(client, never()).sendTest(any(), any(), any(), any(), any());
    }

    @Test
    void providerFailuresPersistRetryDeadlineUsingExistingEventAndAttemptPolicy() {
        configureState();
        when(client.sendStateChanged(any(), any(), any(), any(), any(), any()))
                .thenThrow(new PushyDeliveryException(Code.TRANSPORT_ERROR, true));
        try (PushOutboxWorker worker = worker()) { assertThat(worker.processBatch()).isEqualTo(1); }
        verify(state).complete(job, "TRANSPORT_ERROR", true, Duration.ofSeconds(2), properties.getMaxAttempts());
    }

    @Test
    void corruptedCiphertextIsAStateJobFailureAndDoesNotBlockOtherDeliveriesOrLeakTheRoute() {
        configureState();
        when(secrets.decrypt(any(), any(), any(), any())).thenThrow(new IllegalStateException("decryption unavailable"));
        try (PushOutboxWorker worker = worker()) { assertThat(worker.processBatch()).isEqualTo(1); }
        verify(state).complete(job, "INVALID_ROUTE", false, Duration.ZERO, properties.getMaxAttempts());
        verify(client, never()).sendStateChanged(any(), any(), any(), any(), any(), any());
    }

    @Test
    void alarmsAndStateHintsBothProgressEvenWhenBatchSizeIsOneAndBothQueuesRemainBusy() {
        properties.setBatchSize(1);
        when(client.isConfigured()).thenReturn(true);
        when(state.claimNext(any(), anyInt())).thenReturn(Optional.of(job));
        when(state.isSendable(job)).thenReturn(true);
        when(secrets.decrypt(any(), any(), any(), any())).thenReturn("test-routing-token");
        PushOutboxJob alarm = new PushOutboxJob(UUID.randomUUID(), UUID.randomUUID(), "alarm-route", "Test message",
                issued, issued.plusSeconds(120), UUID.randomUUID(), 1, "TEST", UUID.randomUUID(), null, null, 0, null);
        when(alarms.claimNext(any(), anyInt())).thenReturn(Optional.of(alarm));
        when(alarms.isSendable(alarm)).thenReturn(true);
        when(client.sendTest(any(), any(), any(), any(), any())).thenReturn(new pl.schoolalarm.backend.model.PushySendResult("test-id"));
        try (PushOutboxWorker worker = worker()) {
            for (int i = 0; i < 4; i++) assertThat(worker.processBatch()).isEqualTo(1);
        }
        verify(client, times(2)).sendTest(any(), any(), any(), any(), any());
        verify(client, times(2)).sendStateChanged(any(), any(), any(), any(), any(), any());
    }

    private void configureState() {
        when(client.isConfigured()).thenReturn(true);
        when(alarms.claimNext(any(), anyInt())).thenReturn(Optional.empty());
        when(state.claimNext(any(), anyInt())).thenReturn(Optional.of(job), Optional.empty());
        when(state.isSendable(job)).thenReturn(true);
        when(secrets.decrypt(job.deviceId(), job.id(), MobileStatePushService.context(job.schoolId()), job.encryptedToken()))
                .thenReturn("test-routing-token");
    }

    private PushOutboxWorker worker() {
        SchoolAlarmProperties school = new SchoolAlarmProperties();
        school.setDeliveryConcurrency(1);
        return new PushOutboxWorker(alarms, client, properties, new PushyProperties(), school, state, secrets);
    }
}
