package pl.schoolalarm.backend.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.config.SchoolAlarmProperties;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.model.MobileStatePushJob;
import pl.schoolalarm.backend.repository.PushOutboxRepository;
import pl.schoolalarm.backend.repository.MobileStatePushRepository;
import pl.schoolalarm.backend.security.PushBindingSecrets;

@Service
public class PushOutboxWorker implements PushBatchWorker, AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(PushOutboxWorker.class);
    private final PushOutboxRepository outbox;
    private final PushyClient client;
    private final PushOutboxProperties properties;
    private final MobileStatePushRepository stateOutbox;
    private final PushBindingSecrets secrets;
    private final AtomicBoolean running = new AtomicBoolean();
    private final int concurrency;
    private final ExecutorService deliveries;
    private boolean preferState;

    public PushOutboxWorker(PushOutboxRepository outbox, PushyClient client,
                            PushOutboxProperties properties, PushyProperties pushy) {
        this(outbox, client, properties, pushy, 1, null, null);
    }

    public PushOutboxWorker(PushOutboxRepository outbox, PushyClient client,
            PushOutboxProperties properties, PushyProperties pushy, SchoolAlarmProperties alarms) {
        this(outbox, client, properties, pushy, alarms.getDeliveryConcurrency(), null, null);
    }

    @Autowired
    public PushOutboxWorker(PushOutboxRepository outbox, PushyClient client,
            PushOutboxProperties properties, PushyProperties pushy, SchoolAlarmProperties alarms,
            MobileStatePushRepository stateOutbox, PushBindingSecrets secrets) {
        this(outbox, client, properties, pushy, alarms.getDeliveryConcurrency(), stateOutbox, secrets);
    }

    private PushOutboxWorker(PushOutboxRepository outbox, PushyClient client,
            PushOutboxProperties properties, PushyProperties pushy, int concurrency,
            MobileStatePushRepository stateOutbox, PushBindingSecrets secrets) {
        if (properties.getLease().compareTo(pushy.getRequestTimeout().plusSeconds(5)) < 0) {
            throw new IllegalStateException("PUSH_OUTBOX_LEASE must exceed PUSHY_REQUEST_TIMEOUT by at least 5s");
        }
        this.outbox = outbox;
        this.client = client;
        this.properties = properties;
        this.stateOutbox = stateOutbox;
        this.secrets = secrets;
        this.concurrency = concurrency;
        this.deliveries = Executors.newFixedThreadPool(concurrency,
                Thread.ofVirtual().name("push-delivery-", 0).factory());
    }

    public int processBatch() {
        return processBatch(() -> { });
    }

    @Override
    public int processBatch(Runnable progress) {
        if (!properties.isEnabled() || !client.isConfigured() || !running.compareAndSet(false, true)) return 0;
        int processed = 0;
        try {
            progress.run();
            outbox.recoverExpiredJobs(properties.getMaxAttempts());
            progress.run();
            if (stateOutbox != null) stateOutbox.recover(properties.getMaxAttempts());
            progress.run();
            while (processed < properties.getBatchSize() && !Thread.currentThread().isInterrupted()) {
                // Claim only one wave at a time: jobs never wait behind another HTTP wave while their lease runs.
                List<Future<?>> wave = new ArrayList<>();
                int claimed = 0;
                try {
                    for (int index = 0; index < Math.min(concurrency, properties.getBatchSize() - processed); index++) {
                        Runnable next = nextDelivery(preferState);
                        progress.run();
                        if (next == null) break;
                        preferState = !preferState;
                        if (concurrency == 1) next.run();
                        else wave.add(deliveries.submit(next));
                        claimed++;
                    }
                    for (Future<?> delivery : wave) await(delivery);
                } finally {
                    for (Future<?> delivery : wave) if (!delivery.isDone()) delivery.cancel(true);
                }
                if (claimed == 0) break;
                processed += claimed;
                progress.run();
            }
            return processed;
        } catch (RuntimeException exception) {
            // JDBC/HTTP exception messages may contain credentials or routing tokens.
            LOGGER.error("Push outbox processing failed: exceptionType={}", exception.getClass().getName());
            throw exception;
        } finally {
            running.set(false);
        }
    }

    private Runnable nextDelivery(boolean preferState) {
        if (preferState && stateOutbox != null) {
            var state = stateOutbox.claimNext(properties.getLease(), properties.getMaxAttempts());
            if (state.isPresent()) return () -> deliver(state.get());
        }
        var alarm = outbox.claimNext(properties.getLease(), properties.getMaxAttempts());
        if (alarm.isPresent()) return () -> deliver(alarm.get());
        if (!preferState && stateOutbox != null) {
            var state = stateOutbox.claimNext(properties.getLease(), properties.getMaxAttempts());
            if (state.isPresent()) return () -> deliver(state.get());
        }
        return null;
    }

    private void deliver(MobileStatePushJob job) {
        if (!stateOutbox.isSendable(job)) {
            stateOutbox.complete(job, "EXPIRED", false, java.time.Duration.ZERO, properties.getMaxAttempts());
            return;
        }
        final String token;
        try {
            token = secrets.decrypt(job.deviceId(), job.id(), MobileStatePushService.context(job.schoolId()),
                    job.encryptedToken());
        } catch (IllegalStateException invalidCiphertext) {
            stateOutbox.complete(job, "INVALID_ROUTE", false, java.time.Duration.ZERO, properties.getMaxAttempts());
            return;
        }
        try {
            client.sendStateChanged(token, job.id(), job.deviceId(), job.schoolId(), job.createdAt(), job.expiresAt());
            stateOutbox.complete(job, null, false, java.time.Duration.ZERO, properties.getMaxAttempts());
        } catch (PushyDeliveryException exception) {
            stateOutbox.complete(job, exception.code().name(), exception.retryable(),
                    properties.retryDelay(job.attemptCount()), properties.getMaxAttempts());
            LOGGER.warn("Mobile state push attempt failed: eventId={}, attempt={}, code={}",
                    job.id(), job.attemptCount(), exception.code());
        }
    }

    private void deliver(PushOutboxJob job) {
        if (!outbox.isSendable(job)) {
            outbox.skip(job);
            return;
        }
        try {
            var result = "TEST".equals(job.eventType())
                    ? client.sendTest(job.token(), job.eventId(), job.message(), job.createdAt(), job.expiresAt())
                    : client.sendAlarm(job);
            outbox.accept(job, result.providerMessageId());
        } catch (PushyDeliveryException exception) {
            outbox.fail(job, exception.code().name(), exception.retryable(),
                    properties.retryDelay(job.attemptCount()), properties.getMaxAttempts());
            LOGGER.warn("Push attempt failed: eventId={}, attempt={}, code={}",
                    job.eventId(), job.attemptCount(), exception.code());
        }
    }

    private static void await(Future<?> delivery) {
        try {
            delivery.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Push delivery interrupted");
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Push delivery failed");
        }
    }

    @PreDestroy
    @Override
    public void close() { deliveries.shutdownNow(); }
}
