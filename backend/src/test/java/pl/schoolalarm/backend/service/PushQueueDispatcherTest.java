package pl.schoolalarm.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Status;
import org.springframework.scheduling.TaskScheduler;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.repository.PushQueueSchedule;

abstract class PushQueueDispatcherTest<W extends PushBatchWorker, Q extends PushQueueSchedule> {
    final W worker;
    final Q outbox;
    final PushyClient client = mock(PushyClient.class);
    final PushOutboxProperties properties = new PushOutboxProperties();
    final PushyProperties pushy = new PushyProperties();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-10-19T12:00:00Z"));
    private final AtomicLong ticker = new AtomicLong();
    private final ManualScheduler primary = new ManualScheduler();
    private final ManualScheduler recovery = new ManualScheduler();
    private PushQueueDispatcher dispatcher;

    PushQueueDispatcherTest(W worker, Q outbox) {
        this.worker = worker;
        this.outbox = outbox;
    }

    abstract PushQueueDispatcher createDispatcher(TaskScheduler scheduler, TaskScheduler recoveryScheduler,
            Clock clock, LongSupplier ticker);

    @AfterEach
    void stopDispatcher() {
        if (dispatcher != null) dispatcher.close();
    }

    @Test
    void startupRecoversPersistedWorkOnceAndAnEmptyQueueHasNoPollingTimer() {
        configureDispatcher();
        when(outbox.nextWakeDelay()).thenReturn(Optional.empty());

        dispatcher.start();
        verifyNoInteractions(worker, outbox);
        runDueTasks();

        verify(worker).processBatch(any(Runnable.class));
        verify(outbox).nextWakeDelay();
        assertThat(pendingTasks()).isEmpty();

        advance(Duration.ofHours(1));
        for (int index = 0; index < 5; index++) {
            assertThat(dispatcher.health().getStatus()).isEqualTo(Status.UP);
            runDueTasks();
        }

        verify(worker).processBatch(any(Runnable.class));
        verify(outbox).nextWakeDelay();
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aCommittedNewJobWakesAnIdleDispatcherAndRepeatedSignalsAreCoalesced() {
        configureDispatcher();
        dispatcher.start();
        runDueTasks();

        dispatcher.wakeUp();
        dispatcher.wakeUp();
        dispatcher.wakeUp();

        assertThat(pendingTasks()).hasSize(1);
        runDueTasks();
        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void schedulesThePersistedRetryTimeInsteadOfCheckingTheQueueEverySecond() {
        configureDispatcher();
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(Duration.ofSeconds(17)), Optional.empty());
        dispatcher.start();
        runDueTasks();

        assertThat(pendingTasks()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plusSeconds(17)));

        advance(Duration.ofSeconds(16));
        runDueTasks();
        verify(worker).processBatch(any(Runnable.class));
        verify(outbox).nextWakeDelay();

        advance(Duration.ofSeconds(1));
        runDueTasks();
        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void startupCanWaitForAnUnexpiredProcessingLeaseToBecomeRecoverable() {
        configureDispatcher();
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(properties.getLease()), Optional.empty());

        dispatcher.start();
        runDueTasks();
        assertThat(pendingTasks()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plus(properties.getLease())));

        advance(properties.getLease());
        runDueTasks();
        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aNewJobReplacesALaterRetryAndACancelledTimerCannotStartAnotherBatch() {
        configureDispatcher();
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(Duration.ofSeconds(20)), Optional.empty());
        dispatcher.start();
        runDueTasks();
        ScheduledTask oldRetry = pendingTasks().getFirst();

        dispatcher.wakeUp();

        assertThat(oldRetry.cancelled).isTrue();
        assertThat(pendingTasks()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant()));
        runDueTasks();
        oldRetry.fireEvenIfCancelled();
        runDueTasks();

        verify(worker, times(2)).processBatch(any(Runnable.class));
        verify(outbox, times(2)).nextWakeDelay();
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aSignalDuringDeliveryIsRememberedWithoutRunningOverlappingBatches() {
        configureDispatcher();
        AtomicInteger calls = new AtomicInteger();
        when(worker.processBatch(any(Runnable.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                dispatcher.wakeUp();
                dispatcher.wakeUp();
                assertThat(calls.get()).isEqualTo(1);
            }
            return 0;
        });

        dispatcher.start();
        runDueTasks();

        assertThat(calls.get()).isEqualTo(2);
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aCommitDuringTheFinalQueueReadCannotBeLostWhenThatReadReturnsEmpty() {
        configureDispatcher();
        AtomicInteger reads = new AtomicInteger();
        when(outbox.nextWakeDelay()).thenAnswer(invocation -> {
            if (reads.incrementAndGet() == 1) dispatcher.wakeUp();
            return Optional.empty();
        });

        dispatcher.start();
        runDueTasks();

        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aFullBatchWithMoreDueWorkContinuesImmediately() {
        configureDispatcher();
        when(worker.processBatch(any(Runnable.class))).thenReturn(properties.getBatchSize(), 0);
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(Duration.ZERO), Optional.empty());

        dispatcher.start();
        runDueTasks();

        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void alreadyDueWorkThatCouldNotBeClaimedUsesABoundedContentionDelay(long delayMillis) {
        configureDispatcher();
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(Duration.ofMillis(delayMillis)), Optional.empty());

        dispatcher.start();
        runDueTasks();

        verify(worker).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plus(properties.getContentionBackoff())));

        advance(properties.getContentionBackoff());
        runDueTasks();
        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aDatabaseFailureSchedulesRecoveryAndRecoveryStopsWhenTheQueueIsEmpty() {
        configureDispatcher();
        when(worker.processBatch(any(Runnable.class)))
                .thenThrow(new IllegalStateException("database connection unavailable"))
                .thenReturn(0);

        dispatcher.start();
        runDueTasks();

        assertThat(pendingTasks()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plus(properties.getRecoveryBackoff())));
        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.DOWN);

        advance(properties.getRecoveryBackoff());
        runDueTasks();

        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.UP);
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aFailedFinalQueueReadAlsoSchedulesRecovery() {
        configureDispatcher();
        when(outbox.nextWakeDelay())
                .thenThrow(new IllegalStateException("database connection unavailable"))
                .thenReturn(Optional.empty());

        dispatcher.start();
        runDueTasks();

        assertThat(pendingTasks()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plus(properties.getRecoveryBackoff())));

        advance(properties.getRecoveryBackoff());
        runDueTasks();
        verify(worker, times(2)).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void incomingRequestsDuringAnOutageDoNotBypassTheRecoveryBackoff() {
        configureDispatcher();
        when(worker.processBatch(any(Runnable.class)))
                .thenThrow(new IllegalStateException("database connection unavailable"));
        dispatcher.start();
        runDueTasks();
        ScheduledTask originalRecovery = pendingTasks().getFirst();

        dispatcher.wakeUp();
        dispatcher.wakeUp();
        runDueTasks();

        assertThat(pendingTasks()).containsExactly(originalRecovery);
        assertThat(originalRecovery.cancelled).isFalse();
        verify(worker).processBatch(any(Runnable.class));
    }

    @Test
    void startupAndAnEarlyCommittedChangeStillProduceOnlyOneInitialDispatch() {
        configureDispatcher();

        dispatcher.wakeUp();
        assertThat(pendingTasks()).isEmpty();
        dispatcher.start();
        dispatcher.start();
        runDueTasks();

        verify(worker).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aRejectedPrimarySchedulerUsesTheIndependentRecoveryScheduler() {
        configureDispatcher();
        primary.rejections = 1;

        assertThatCode(dispatcher::start).doesNotThrowAnyException();
        dispatcher.wakeUp();

        verifyNoInteractions(worker, outbox);
        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(dispatcher.health().getDetails()).containsEntry("state", "PRIMARY_SCHEDULER_UNAVAILABLE");
        assertThat(primary.pending()).isEmpty();
        assertThat(recovery.pending()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plus(properties.getRecoveryBackoff())));

        advance(properties.getRecoveryBackoff());
        runDueTasks();

        verify(worker).processBatch(any(Runnable.class));
        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.UP);
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void rejectingBothSchedulersIsVisibleInHealthAndANewSignalCanRecoverIt() {
        configureDispatcher();
        primary.rejections = 1;
        recovery.rejections = 1;

        assertThatCode(dispatcher::start).doesNotThrowAnyException();

        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(dispatcher.health().getDetails()).containsEntry("state", "SCHEDULERS_UNAVAILABLE");
        assertThat(pendingTasks()).isEmpty();
        verifyNoInteractions(worker, outbox);

        dispatcher.wakeUp();
        runDueTasks();

        verify(worker).processBatch(any(Runnable.class));
        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void rejectionOfALaterRetryDoesNotMoveTheRetryBeforeItsPersistedDueTime() {
        configureDispatcher();
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(Duration.ofSeconds(25)));
        when(worker.processBatch(any(Runnable.class))).thenAnswer(invocation -> {
            primary.rejections = 1;
            return 0;
        });

        dispatcher.start();
        runDueTasks();

        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(recovery.pending()).singleElement().satisfies(task ->
                assertThat(task.dueAt).isEqualTo(clock.instant().plusSeconds(25)));
    }

    @Test
    void disabledDispatchingHasNeitherDatabaseCallsNorTimers() {
        properties.setEnabled(false);
        configureDispatcher();

        dispatcher.start();
        dispatcher.wakeUp();

        verifyNoInteractions(worker, outbox, primary.scheduler, recovery.scheduler);
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void anUnconfiguredProviderHasNeitherDatabaseCallsNorTimers() {
        configureDispatcher();
        when(client.isConfigured()).thenReturn(false);

        dispatcher.start();
        dispatcher.wakeUp();

        verifyNoInteractions(worker, outbox, primary.scheduler, recovery.scheduler);
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void healthDetectsAnOverdueTimerWithoutReadingTheDatabase() {
        configureDispatcher();
        dispatcher.start();

        advance(properties.getStallTimeout().plusMillis(1));

        assertThat(dispatcher.health().getStatus()).isEqualTo(Status.DOWN);
        verifyNoInteractions(worker, outbox);
    }

    @Test
    void healthDetectsAStuckBatchFromItsLastProgressWithoutReadingTheDatabase() {
        configureDispatcher();
        when(worker.processBatch(any(Runnable.class))).thenAnswer(invocation -> {
            advance(properties.getStallTimeout().plusMillis(1));
            assertThat(dispatcher.health().getStatus()).isEqualTo(Status.DOWN);
            verifyNoInteractions(outbox);
            return 0;
        });

        dispatcher.start();
        runDueTasks();
    }

    @Test
    void progressingThroughALongBatchKeepsItsHealthUp() {
        configureDispatcher();
        when(worker.processBatch(any(Runnable.class))).thenAnswer(invocation -> {
            Runnable heartbeat = invocation.getArgument(0);
            advance(properties.getStallTimeout().minusSeconds(1));
            heartbeat.run();
            advance(Duration.ofMinutes(1));
            assertThat(dispatcher.health().getStatus()).isEqualTo(Status.UP);
            return 0;
        });

        dispatcher.start();
        runDueTasks();
    }

    @Test
    void closingCancelsThePendingTimerAndPreventsStaleCallbacksAndNewSignals() {
        configureDispatcher();
        dispatcher.start();
        ScheduledTask timer = pendingTasks().getFirst();

        dispatcher.close();
        dispatcher.wakeUp();
        timer.fireEvenIfCancelled();
        runDueTasks();

        assertThat(timer.cancelled).isTrue();
        assertThat(pendingTasks()).isEmpty();
        verifyNoInteractions(worker, outbox);
    }

    @Test
    void aBatchFinishingDuringShutdownCannotRecreateARetryTimer() {
        configureDispatcher();
        when(worker.processBatch(any(Runnable.class))).thenAnswer(invocation -> {
            dispatcher.close();
            return 0;
        });
        when(outbox.nextWakeDelay()).thenReturn(Optional.of(Duration.ofSeconds(2)));

        dispatcher.start();
        runDueTasks();

        verify(worker).processBatch(any(Runnable.class));
        assertThat(pendingTasks()).isEmpty();
    }

    @Test
    void aDispatcherFailureNeverLogsExceptionMessagesCausesOrPrivateProviderDetails() {
        configureDispatcher();
        String secret = "private-api-key-and-routing-token";
        when(worker.processBatch(any(Runnable.class)))
                .thenThrow(new IllegalStateException(secret, new RuntimeException(secret)));
        Logger logger = (Logger) LoggerFactory.getLogger(dispatcher.getClass());
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        logger.addAppender(log);
        try {
            dispatcher.start();
            runDueTasks();

            assertThat(log.list).isNotEmpty();
            assertThat(log.list).allSatisfy(event -> {
                assertThat(event.getFormattedMessage()).doesNotContain(secret);
                assertThat(event.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(log);
            log.stop();
        }
    }

    @Test
    void stallSupervisionAllowsAllFourRecoveryQueriesBeforeReportingAFalseFailure() {
        properties.setQueryTimeout(Duration.ofSeconds(30));
        pushy.setRequestTimeout(Duration.ofSeconds(10));
        properties.setStallTimeout(Duration.ofSeconds(124));

        assertThatThrownBy(this::configureDispatcher).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PUSH_OUTBOX_STALL_TIMEOUT")
                .hasMessageContaining("PUSH_OUTBOX_QUERY_TIMEOUT");

        properties.setStallTimeout(Duration.ofSeconds(125));
        assertThatCode(this::configureDispatcher).doesNotThrowAnyException();
    }

    private void configureDispatcher() {
        when(client.isConfigured()).thenReturn(true);
        when(outbox.nextWakeDelay()).thenReturn(Optional.empty());
        dispatcher = createDispatcher(primary.scheduler, recovery.scheduler, clock, ticker::get);
    }

    private void advance(Duration duration) {
        clock.now = clock.now.plus(duration);
        ticker.addAndGet(duration.toNanos());
    }

    private List<ScheduledTask> pendingTasks() {
        List<ScheduledTask> tasks = new ArrayList<>(primary.pending());
        tasks.addAll(recovery.pending());
        return tasks;
    }

    private void runDueTasks() {
        for (int count = 0; count < 100; count++) {
            var next = pendingTasks().stream().filter(task -> !task.dueAt.isAfter(clock.instant()))
                    .findFirst();
            if (next.isEmpty()) return;
            next.get().fireEvenIfCancelled();
        }
        throw new AssertionError("Dispatcher keeps scheduling immediate callbacks without making progress");
    }

    private static class ManualScheduler {
        private final TaskScheduler scheduler = mock(TaskScheduler.class);
        private final List<ScheduledTask> tasks = new ArrayList<>();
        private int rejections;

        ManualScheduler() {
            when(scheduler.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(invocation -> {
                if (rejections > 0) {
                    rejections--;
                    throw new RejectedExecutionException("scheduler unavailable");
                }
                ScheduledTask task = new ScheduledTask(invocation.getArgument(0), invocation.getArgument(1));
                tasks.add(task);
                return task.future;
            });
        }

        List<ScheduledTask> pending() {
            return tasks.stream().filter(task -> !task.fired && !task.cancelled).toList();
        }
    }

    private static class ScheduledTask {
        private final Runnable callback;
        private final Instant dueAt;
        private final ScheduledFuture<?> future = mock(ScheduledFuture.class);
        private boolean fired;
        private boolean cancelled;

        ScheduledTask(Runnable callback, Instant dueAt) {
            this.callback = callback;
            this.dueAt = dueAt;
            when(future.cancel(anyBoolean())).thenAnswer(invocation -> {
                cancelled = true;
                return !fired;
            });
            when(future.isCancelled()).thenAnswer(invocation -> cancelled);
            when(future.isDone()).thenAnswer(invocation -> fired || cancelled);
        }

        void fireEvenIfCancelled() {
            fired = true;
            callback.run();
        }
    }

    private static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) { this.now = now; }

        @Override
        public ZoneId getZone() { return ZoneOffset.UTC; }

        @Override
        public Clock withZone(ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) throw new UnsupportedOperationException("UTC test clock");
            return this;
        }

        @Override
        public Instant instant() { return now; }
    }
}
