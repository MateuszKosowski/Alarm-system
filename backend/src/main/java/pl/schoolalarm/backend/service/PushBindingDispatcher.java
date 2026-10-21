package pl.schoolalarm.backend.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ScheduledFuture;
import java.util.function.LongSupplier;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.repository.PushBindingRepository;

/** Coalesces committed changes and durable deadlines; an idle dispatcher never reads the queue. */
@Component
public class PushBindingDispatcher implements HealthIndicator {
    private static final Logger LOGGER = LoggerFactory.getLogger(PushBindingDispatcher.class);
    private final Object monitor = new Object();
    private final PushBindingWorker worker;
    private final PushBindingRepository outbox;
    private final PushyClient client;
    private final PushOutboxProperties properties;
    private final TaskScheduler scheduler;
    private final TaskScheduler recoveryScheduler;
    private final Clock clock;
    private final LongSupplier ticker;

    // All mutable state is protected by monitor, including the final query / incoming event race.
    private boolean started;
    private boolean stopped;
    private boolean running;
    private boolean requested;
    private boolean recovering;
    private boolean fallbackScheduler;
    private String failureCode;
    private long generation;
    private long lastProgressNanos;
    private ScheduledFuture<?> pending;
    private Instant scheduledFor;

    @Autowired
    public PushBindingDispatcher(PushBindingWorker worker, PushBindingRepository outbox, PushyClient client,
            PushOutboxProperties properties, @Qualifier("pushBindingScheduler") TaskScheduler scheduler,
            @Qualifier("pushBindingRecoveryScheduler") TaskScheduler recoveryScheduler,
            @Qualifier("pushOutboxClock") Clock clock, PushyProperties pushy) {
        this(worker, outbox, client, properties, scheduler, recoveryScheduler, clock, pushy, System::nanoTime);
    }

    PushBindingDispatcher(PushBindingWorker worker, PushBindingRepository outbox, PushyClient client,
            PushOutboxProperties properties, TaskScheduler scheduler, TaskScheduler recoveryScheduler,
            Clock clock, PushyProperties pushy, LongSupplier ticker) {
        Duration recoveryQueries = properties.getQueryTimeout().multipliedBy(4);
        Duration longestOperation = pushy.getRequestTimeout().compareTo(recoveryQueries) > 0
                ? pushy.getRequestTimeout() : recoveryQueries;
        if (properties.getStallTimeout().compareTo(longestOperation.plusSeconds(5)) < 0) {
            throw new IllegalStateException("PUSH_OUTBOX_STALL_TIMEOUT must allow PUSHY_REQUEST_TIMEOUT "
                    + "and four PUSH_OUTBOX_QUERY_TIMEOUT statements plus 5s");
        }
        this.worker = worker;
        this.outbox = outbox;
        this.client = client;
        this.properties = properties;
        this.scheduler = scheduler;
        this.recoveryScheduler = recoveryScheduler;
        this.clock = clock;
        this.ticker = ticker;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        synchronized (monitor) {
            if (started || stopped) return;
            started = true;
            if (active()) {
                requested = true;
                arm(clock.instant());
            }
        }
    }

    /** Called after commit: schedules only, with no JDBC or provider call on the request thread. */
    public void wakeUp() {
        synchronized (monitor) {
            if (stopped || !active()) return;
            requested = true;
            if (!started || running) return;
            // New requests do not turn an outage recovery timer into a tight retry loop.
            if (recovering && pending != null && !pending.isDone()) return;
            Instant now = clock.instant();
            if (pending != null && !pending.isDone() && !scheduledFor.isAfter(now)) return;
            arm(now);
        }
    }

    private boolean active() {
        return properties.isEnabled() && client.isConfigured();
    }

    /** Invoked only while holding monitor. Cancellation removes obsolete timers from the executor. */
    private void arm(Instant when) {
        long ticket = ++generation;
        if (pending != null) pending.cancel(false);
        pending = null;
        scheduledFor = when;
        try {
            pending = scheduler.schedule(() -> run(ticket), when);
            if (pending == null) throw new IllegalStateException("Scheduler did not accept the push task");
            fallbackScheduler = false;
        } catch (RuntimeException exception) {
            LOGGER.error("Push worker scheduling failed; attempting recovery scheduler: exceptionType={}",
                    exception.getClass().getName());
            fallbackScheduler = true;
            recovering = true;
            failureCode = "PRIMARY_SCHEDULER_UNAVAILABLE";
            Instant retry = clock.instant().plus(properties.getRecoveryBackoff());
            scheduledFor = when.isAfter(retry) ? when : retry;
            try {
                pending = recoveryScheduler.schedule(() -> run(ticket), scheduledFor);
                if (pending == null) throw new IllegalStateException("Recovery scheduler did not accept the push task");
            } catch (RuntimeException recoveryFailure) {
                pending = null;
                scheduledFor = null;
                failureCode = "SCHEDULERS_UNAVAILABLE";
                LOGGER.error("Push worker has no scheduled recovery; restart required: exceptionType={}",
                        recoveryFailure.getClass().getName());
            }
        }
    }

    private void run(long ticket) {
        synchronized (monitor) {
            if (stopped || ticket != generation) return;
            // A callback can be consumed only once, even if an obsolete executor invokes it again.
            generation++;
            pending = null;
            scheduledFor = null;
            if (!active()) return;
            running = true;
            requested = false;
            lastProgressNanos = ticker.getAsLong();
        }

        Optional<Duration> next = Optional.empty();
        int processed = 0;
        boolean completed = false;
        try {
            processed = worker.processBatch(this::progress);
            progress();
            next = outbox.nextWakeDelay();
            completed = true;
        } catch (RuntimeException exception) {
            // Never retain/log JDBC messages, URLs, tokens, provider bodies or nested causes.
            LOGGER.error("Push dispatcher will recover after failure: exceptionType={}",
                    exception.getClass().getName());
        } finally {
            synchronized (monitor) {
                running = false;
                if (!stopped) {
                    if (!completed) {
                        recovering = true;
                        failureCode = "WORKER_RECOVERY_PENDING";
                        arm(clock.instant().plus(properties.getRecoveryBackoff()));
                    } else {
                        recovering = false;
                        fallbackScheduler = false;
                        failureCode = null;
                        if (requested) {
                            arm(clock.instant());
                        } else if (next.isPresent()) {
                            Duration delay = next.get().isNegative() ? Duration.ZERO : next.get();
                            if (delay.isZero() && processed < properties.getBatchSize()) {
                                // A due row can be temporarily locked by another transaction.
                                delay = properties.getContentionBackoff();
                            }
                            arm(clock.instant().plus(delay));
                        }
                    }
                }
            }
        }
    }

    private void progress() {
        synchronized (monitor) {
            if (stopped) throw new CancellationException("Push worker stopped");
            lastProgressNanos = ticker.getAsLong();
        }
    }

    /** Memory-only supervision; health checks never poll push_binding_challenges. */
    @Override
    public Health health() {
        synchronized (monitor) {
            if (stopped) return unhealthy("STOPPED");
            if (!active()) return Health.up().withDetail("state", "DISABLED").build();
            if (!started) return Health.outOfService().withDetail("state", "STARTING").build();
            if (running && ticker.getAsLong() - lastProgressNanos > properties.getStallTimeout().toNanos()) {
                return unhealthy("WORKER_STALLED");
            }
            if (pending != null && (pending.isCancelled() || pending.isDone())) {
                return unhealthy("TIMER_NOT_RUNNING");
            }
            if (scheduledFor != null && clock.instant().isAfter(scheduledFor.plus(properties.getStallTimeout()))) {
                return unhealthy("TIMER_OVERDUE");
            }
            if (failureCode != null) return unhealthy(failureCode);
            if (fallbackScheduler) return unhealthy("RECOVERY_SCHEDULER_ACTIVE");
            return Health.up().withDetail("state", running ? "RUNNING" : pending == null ? "IDLE" : "WAITING")
                    .build();
        }
    }

    private Health unhealthy(String code) {
        return Health.down().withDetail("state", code).build();
    }

    @PreDestroy
    public void close() {
        synchronized (monitor) {
            stopped = true;
            generation++;
            if (pending != null) pending.cancel(false);
            pending = null;
            scheduledFor = null;
        }
    }
}
