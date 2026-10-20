package pl.schoolalarm.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.config.SchoolAlarmProperties;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.model.PushySendResult;
import pl.schoolalarm.backend.repository.PushOutboxRepository;
import pl.schoolalarm.backend.service.PushyDeliveryException.Code;

class PushOutboxWorkerTest {
    private static final String TOKEN = "unit-test-device-token";
    private static final Instant CREATED = Instant.parse("2026-10-19T12:00:00Z");
    private final PushOutboxRepository outbox = mock(PushOutboxRepository.class);
    private final PushyClient client = mock(PushyClient.class);
    private final PushOutboxProperties properties = new PushOutboxProperties();
    private final PushyProperties pushy = new PushyProperties();

    @Test
    void marksAcceptedOnlyAfterTheProviderReturnsItsMessageIdentifier() {
        PushOutboxJob job = job(UUID.randomUUID(), 1);
        configureOneJob(job);
        when(client.sendTest(TOKEN, job.id(), job.message(), job.createdAt(), job.expiresAt()))
                .thenReturn(new PushySendResult("provider-message-id"));

        assertThat(worker().processBatch()).isEqualTo(1);

        verify(outbox).recoverExpiredJobs(properties.getMaxAttempts());
        verify(outbox).accept(job, "provider-message-id");
        verify(outbox, never()).fail(any(), any(), anyBoolean(), any(), anyInt());
        verify(outbox, never()).skip(any());
    }

    @Test
    void retriesKeepTheSameEventIdMessageAndExpiryInsteadOfCreatingANewAlarm() {
        UUID eventId = UUID.randomUUID();
        PushOutboxJob first = job(eventId, 1);
        PushOutboxJob retry = job(eventId, 2);
        when(client.isConfigured()).thenReturn(true);
        when(outbox.claimNext(properties.getLease(), properties.getMaxAttempts()))
                .thenReturn(Optional.of(first), Optional.empty(), Optional.of(retry), Optional.empty());
        when(outbox.isSendable(any())).thenReturn(true);
        when(client.sendTest(TOKEN, eventId, first.message(), CREATED, first.expiresAt()))
                .thenThrow(new PushyDeliveryException(Code.RATE_LIMITED, true))
                .thenReturn(new PushySendResult("accepted-on-retry"));
        PushOutboxWorker worker = worker();

        assertThat(worker.processBatch()).isEqualTo(1);
        assertThat(worker.processBatch()).isEqualTo(1);

        verify(client, times(2)).sendTest(TOKEN, eventId, first.message(), CREATED, first.expiresAt());
        verify(outbox).fail(first, "RATE_LIMITED", true, Duration.ofSeconds(2), properties.getMaxAttempts());
        verify(outbox).accept(retry, "accepted-on-retry");
        verify(outbox, never()).accept(first, "accepted-on-retry");
    }

    @Test
    void marksPermanentProviderFailuresAsNonRetryable() {
        PushOutboxJob job = job(UUID.randomUUID(), 1);
        configureOneJob(job);
        when(client.sendTest(TOKEN, job.id(), job.message(), job.createdAt(), job.expiresAt()))
                .thenThrow(new PushyDeliveryException(Code.INVALID_RECIPIENT, false));

        worker().processBatch();

        verify(client).sendTest(TOKEN, job.id(), job.message(), job.createdAt(), job.expiresAt());
        verify(outbox).fail(job, "INVALID_RECIPIENT", false, Duration.ofSeconds(2), properties.getMaxAttempts());
        verify(outbox, never()).accept(any(), any());
    }

    @Test
    void leavesTheDatabaseUntouchedWhenTheWorkerIsDisabled() {
        properties.setEnabled(false);

        assertThat(worker().processBatch()).isZero();

        verifyNoInteractions(outbox, client);
    }

    @Test
    void leavesTheDatabaseUntouchedUntilTheApiKeyIsConfigured() {
        when(client.isConfigured()).thenReturn(false);

        assertThat(worker().processBatch()).isZero();

        verify(client).isConfigured();
        verifyNoInteractions(outbox);
        verify(client, never()).sendTest(any(), any(), any(), any(), any());
    }

    @Test
    void rechecksEligibilityImmediatelyBeforeSendingAndSkipsADisabledEndpoint() {
        PushOutboxJob job = job(UUID.randomUUID(), 1);
        configureOneJob(job);
        when(outbox.isSendable(job)).thenReturn(false);

        assertThat(worker().processBatch()).isEqualTo(1);

        verify(outbox).skip(job);
        verify(client, never()).sendTest(any(), any(), any(), any(), any());
        verify(outbox, never()).accept(any(), any());
    }

    @Test
    void capsTheAmountOfWorkPerBatch() {
        properties.setBatchSize(2);
        PushOutboxJob first = job(UUID.randomUUID(), 1);
        PushOutboxJob second = job(UUID.randomUUID(), 1);
        when(client.isConfigured()).thenReturn(true);
        when(outbox.claimNext(properties.getLease(), properties.getMaxAttempts()))
                .thenReturn(Optional.of(first), Optional.of(second));
        when(outbox.isSendable(any())).thenReturn(true);
        when(client.sendTest(any(), any(), any(), any(), any()))
                .thenReturn(new PushySendResult("provider-id"));

        assertThat(worker().processBatch()).isEqualTo(2);

        verify(outbox, times(2)).claimNext(properties.getLease(), properties.getMaxAttempts());
        verify(client, times(2)).sendTest(any(), any(), any(), any(), any());
    }

    @Test
    void reportsProgressBeforeAndAfterTheProviderRequestSoAHealthyWorkerIsNotDeclaredStalled() {
        PushOutboxJob job = job(UUID.randomUUID(), 1);
        configureOneJob(job);
        AtomicInteger progress = new AtomicInteger();
        AtomicInteger beforeSend = new AtomicInteger();
        when(client.sendTest(TOKEN, job.id(), job.message(), job.createdAt(), job.expiresAt()))
                .thenAnswer(invocation -> {
                    beforeSend.set(progress.get());
                    return new PushySendResult("provider-message-id");
                });

        assertThat(worker().processBatch(progress::incrementAndGet)).isEqualTo(1);

        assertThat(beforeSend.get()).isPositive();
        assertThat(progress.get()).isGreaterThan(beforeSend.get());
        verify(outbox).accept(job, "provider-message-id");
    }

    @Test
    void rejectsALeaseThatCanExpireBeforeTheHttpRequestFinishes() {
        pushy.setRequestTimeout(Duration.ofSeconds(10));
        properties.setLease(Duration.ofMillis(14_999));

        assertThatThrownBy(this::worker).isInstanceOf(IllegalStateException.class)
                .hasMessage("PUSH_OUTBOX_LEASE must exceed PUSHY_REQUEST_TIMEOUT by at least 5s");

        properties.setLease(Duration.ofSeconds(15));
        assertThatCode(this::worker).doesNotThrowAnyException();
    }

    @Test
    void aSecondInvocationCannotEnterAnAlreadyRunningBatch() {
        when(client.isConfigured()).thenReturn(true);
        when(outbox.claimNext(properties.getLease(), properties.getMaxAttempts())).thenReturn(Optional.empty());
        PushOutboxWorker worker = worker();
        doAnswer(invocation -> {
            assertThat(worker.processBatch()).isZero();
            return null;
        }).when(outbox).recoverExpiredJobs(properties.getMaxAttempts());

        worker.processBatch();

        verify(outbox).recoverExpiredJobs(properties.getMaxAttempts());
        verify(outbox).claimNext(properties.getLease(), properties.getMaxAttempts());
    }

    @Test
    void schoolFanoutRunsInBoundedWavesAndUsesTheLogicalEventPayload() throws Exception {
        SchoolAlarmProperties alarms = new SchoolAlarmProperties();
        alarms.setDeliveryConcurrency(2);
        properties.setBatchSize(3);
        PushOutboxJob first = schoolJob();
        PushOutboxJob second = schoolJob();
        PushOutboxJob third = schoolJob();
        when(client.isConfigured()).thenReturn(true);
        when(outbox.claimNext(properties.getLease(), properties.getMaxAttempts()))
                .thenReturn(Optional.of(first), Optional.of(second), Optional.of(third));
        when(outbox.isSendable(any())).thenReturn(true);
        CountDownLatch twoInFlight = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        when(client.sendAlarm(any())).thenAnswer(invocation -> {
            maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
            twoInFlight.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test did not release delivery");
                return new PushySendResult("test-provider-id");
            } finally {
                active.decrementAndGet();
            }
        });
        PushOutboxWorker worker = new PushOutboxWorker(outbox, client, properties, pushy, alarms);
        try (var testExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            var batch = testExecutor.submit(() -> worker.processBatch());
            try {
                assertThat(twoInFlight.await(3, TimeUnit.SECONDS)).isTrue();
                assertThat(maximum).hasValue(2);
            } finally {
                release.countDown();
            }
            assertThat(batch.get(5, TimeUnit.SECONDS)).isEqualTo(3);
            assertThat(maximum).hasValue(2);
            verify(client, times(3)).sendAlarm(any());
            verify(client, never()).sendTest(any(), any(), any(), any(), any());
            verify(outbox).accept(first, "test-provider-id");
            verify(outbox).accept(second, "test-provider-id");
            verify(outbox).accept(third, "test-provider-id");
        } finally {
            worker.close();
        }
    }

    @Test
    void propagatesDatabaseFailuresForRecoveryWithoutLoggingDetailsAndReleasesTheRunningGuard() {
        Logger logger = (Logger) LoggerFactory.getLogger(PushOutboxWorker.class);
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        logger.addAppender(log);
        String privateDetails = "jdbc-password=private-value token=" + TOKEN;
        IllegalStateException failure = new IllegalStateException(privateDetails, new RuntimeException(privateDetails));
        when(client.isConfigured()).thenReturn(true);
        doThrow(failure)
                .doNothing().when(outbox).recoverExpiredJobs(properties.getMaxAttempts());
        when(outbox.claimNext(properties.getLease(), properties.getMaxAttempts())).thenReturn(Optional.empty());
        PushOutboxWorker worker = worker();
        try {
            assertThatThrownBy(worker::processBatch).isSameAs(failure);
            assertThat(worker.processBatch()).isZero();

            assertThat(log.list).hasSize(1);
            ILoggingEvent event = log.list.getFirst();
            assertThat(event.getFormattedMessage()).contains("java.lang.IllegalStateException")
                    .doesNotContain("private-value", TOKEN, "jdbc-password");
            assertThat(event.getThrowableProxy()).isNull();
            verify(outbox, times(2)).recoverExpiredJobs(properties.getMaxAttempts());
        } finally {
            logger.detachAppender(log);
            log.stop();
        }
    }

    private PushOutboxWorker worker() {
        return new PushOutboxWorker(outbox, client, properties, pushy);
    }

    private void configureOneJob(PushOutboxJob job) {
        when(client.isConfigured()).thenReturn(true);
        when(outbox.claimNext(properties.getLease(), properties.getMaxAttempts()))
                .thenReturn(Optional.of(job), Optional.empty());
        when(outbox.isSendable(job)).thenReturn(true);
    }

    private PushOutboxJob job(UUID eventId, int attempt) {
        return new PushOutboxJob(eventId, UUID.randomUUID(), TOKEN, "Alarm testowy — to tylko próba.",
                CREATED, CREATED.plusSeconds(120), UUID.randomUUID(), attempt);
    }

    private PushOutboxJob schoolJob() {
        return new PushOutboxJob(UUID.randomUUID(), UUID.randomUUID(), TOKEN, "Alarm testowy — to tylko próba.",
                CREATED, CREATED.plusSeconds(120), UUID.randomUUID(), 1, "START", UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), 1, CREATED.plusSeconds(600));
    }
}
