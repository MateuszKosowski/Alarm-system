package pl.schoolalarm.backend.service;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Service;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.repository.PushBindingRepository;
import pl.schoolalarm.backend.security.PushBindingSecrets;

/** Claims short DB leases; all provider HTTP happens after the claim transaction has ended. */
@Service
public class PushBindingWorker implements PushBatchWorker {
    private final PushBindingRepository bindings;
    private final PushBindingSecrets secrets;
    private final PushyClient pushy;
    private final PushOutboxProperties properties;
    private final AtomicBoolean running = new AtomicBoolean();

    public PushBindingWorker(PushBindingRepository bindings, PushBindingSecrets secrets,
            PushyClient pushy, PushOutboxProperties properties) {
        this.bindings = bindings;
        this.secrets = secrets;
        this.pushy = pushy;
        this.properties = properties;
    }

    @Override
    public int processBatch(Runnable progress) {
        if (!properties.isEnabled() || !pushy.isConfigured() || !running.compareAndSet(false, true)) return 0;
        int count = 0;
        try {
            bindings.recoverExpiredJobs(properties.getBatchSize(), progress);
            progress.run();
            while (count < properties.getBatchSize() && !Thread.currentThread().isInterrupted()) {
                var next = bindings.claimNext(properties.getLease());
                if (next.isEmpty()) break;
                var job = next.get();
                try {
                    String nonce = secrets.decrypt(job.deviceId(), job.requestId(), job.tokenHash(), job.encryptedNonce());
                    pushy.sendBindingChallenge(job.token(), job.requestId(), job.deviceId(), nonce,
                            job.createdAt(), job.expiresAt());
                    // Acceptance can precede client confirmation. Retransmit the same proof until confirmed.
                    bindings.deliveryFinished(job, null, true);
                } catch (PushyDeliveryException failure) {
                    bindings.deliveryFinished(job, failure.code().name(), failure.retryable());
                }
                count++;
                progress.run();
            }
            return count;
        } finally {
            running.set(false);
        }
    }
}
