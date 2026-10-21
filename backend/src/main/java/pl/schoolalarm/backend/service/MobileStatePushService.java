package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pl.schoolalarm.backend.config.MobileStatePushProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.repository.MobileStatePushRepository;
import pl.schoolalarm.backend.security.PushBindingSecrets;

/** Persists synchronization hints inside the mutation transaction, before hard deletion of routes. */
@Service
public class MobileStatePushService {
    private final MobileStatePushRepository repository;
    private final PushBindingSecrets secrets;
    private final MobileStatePushProperties properties;
    private final ApplicationEventPublisher events;

    public MobileStatePushService(MobileStatePushRepository repository, PushBindingSecrets secrets,
            MobileStatePushProperties properties, ApplicationEventPublisher events, PushyProperties pushy) {
        if (properties.getTtl().getSeconds() > pushy.getMaxTestTtlSeconds()) {
            throw new IllegalStateException("MOBILE_STATE_PUSH_TTL must not exceed PUSH_TEST_MAX_TTL_SECONDS");
        }
        this.repository = repository;
        this.secrets = secrets;
        this.properties = properties;
        this.events = events;
    }

    /** Caller must lock the school, then the affected devices, before invoking this hook. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void schoolChanged(UUID schoolId) { enqueue(schoolId, null); }

    @Transactional(propagation = Propagation.MANDATORY)
    public void deviceChanged(UUID schoolId, UUID deviceId) { enqueue(schoolId, deviceId); }

    private void enqueue(UUID schoolId, UUID deviceId) {
        Instant issued = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        int count = 0;
        for (var target : repository.targets(schoolId, deviceId)) {
            UUID event = UUID.randomUUID();
            // A challenge's context is a SHA-256 hex digest. This disjoint authenticated context
            // prevents swapping ciphertext between binding challenges and synchronization routes.
            String encrypted = secrets.encrypt(target.deviceId(), event, context(schoolId), target.token());
            repository.enqueue(event, target, encrypted, issued, issued.plus(properties.getTtl()));
            count++;
        }
        if (count > 0) events.publishEvent(new PushOutboxChanged());
    }

    static String context(UUID schoolId) { return "state_changed:v1:" + schoolId; }
}
