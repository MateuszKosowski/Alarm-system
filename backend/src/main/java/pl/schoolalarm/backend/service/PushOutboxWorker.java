package pl.schoolalarm.backend.service;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.repository.PushOutboxRepository;

@Service
public class PushOutboxWorker {
    private static final Logger LOGGER = LoggerFactory.getLogger(PushOutboxWorker.class);
    private final PushOutboxRepository outbox;
    private final PushyClient client;
    private final PushOutboxProperties properties;
    private final AtomicBoolean running = new AtomicBoolean();

    public PushOutboxWorker(PushOutboxRepository outbox, PushyClient client,
                            PushOutboxProperties properties, PushyProperties pushy) {
        if (properties.getLease().compareTo(pushy.getRequestTimeout().plusSeconds(5)) < 0) {
            throw new IllegalStateException("PUSH_OUTBOX_LEASE must exceed PUSHY_REQUEST_TIMEOUT by at least 5s");
        }
        this.outbox = outbox;
        this.client = client;
        this.properties = properties;
    }

    public int processBatch() {
        return processBatch(() -> { });
    }

    public int processBatch(Runnable progress) {
        if (!properties.isEnabled() || !client.isConfigured() || !running.compareAndSet(false, true)) return 0;
        int processed = 0;
        try {
            progress.run();
            outbox.recoverExpiredJobs(properties.getMaxAttempts());
            progress.run();
            for (int index = 0; index < properties.getBatchSize() && !Thread.currentThread().isInterrupted(); index++) {
                var next = outbox.claimNext(properties.getLease(), properties.getMaxAttempts());
                progress.run();
                if (next.isEmpty()) break;
                deliver(next.get());
                processed++;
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

    private void deliver(PushOutboxJob job) {
        if (!outbox.isSendable(job)) {
            outbox.skip(job);
            return;
        }
        try {
            var result = client.sendTest(job.token(), job.id(), job.message(), job.createdAt(), job.expiresAt());
            outbox.accept(job, result.providerMessageId());
        } catch (PushyDeliveryException exception) {
            outbox.fail(job, exception.code().name(), exception.retryable(),
                    properties.retryDelay(job.attemptCount()), properties.getMaxAttempts());
            LOGGER.warn("Push test attempt failed: eventId={}, attempt={}, code={}",
                    job.id(), job.attemptCount(), exception.code());
        }
    }
}
