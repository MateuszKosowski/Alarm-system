package pl.schoolalarm.backend.service;

import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.model.PushBindingChanged;
import pl.schoolalarm.backend.model.PushTestRecord;
import pl.schoolalarm.backend.repository.PushEndpointRepository;
import pl.schoolalarm.backend.repository.PushEndpointRepository.Endpoint;
import pl.schoolalarm.backend.repository.PushOutboxRepository;

@Service
public class DevicePushService {
    private final PushEndpointRepository endpoints;
    private final PushOutboxRepository outbox;
    private final PushyClient pushy;
    private final PushyProperties properties;
    private final ApplicationEventPublisher events;

    public DevicePushService(PushEndpointRepository endpoints, PushOutboxRepository outbox,
                             PushyClient pushy, PushyProperties properties, ApplicationEventPublisher events) {
        this.endpoints = endpoints;
        this.outbox = outbox;
        this.pushy = pushy;
        this.properties = properties;
        this.events = events;
    }

    @Transactional
    public void register(DeviceRecord device, String token) {
        requireAndroid(device);
        lock(device.id());
        short providerId = endpoints.pushyProviderId();
        Endpoint registered = endpoints.findByToken(providerId, token).orElse(null);
        if (registered != null && registered.active() && device.id().equals(registered.deviceId())) {
            return;
        }
        // Compatibility for internal callers/older clients may check an existing binding, never create one.
        throw new PushApiException(409, "PUSH_VERIFICATION_REQUIRED", "Wymagane jest potwierdzenie odbioru powiadomień.");
    }

    @Transactional
    public void unregister(DeviceRecord device) {
        requireAndroid(device);
        lock(device.id());
        endpoints.cancelPendingBindings(device.id());
        events.publishEvent(new PushBindingChanged());
        endpoints.findActive(device.id()).ifPresent(endpoint -> {
            outbox.skipPendingForEndpoint(endpoint.id());
            endpoints.setActive(endpoint.id(), false);
            events.publishEvent(new PushOutboxChanged());
        });
    }

    @Transactional
    public PushTestRecord enqueueTest(DeviceRecord device, UUID requestId) {
        requireAndroid(device);
        lock(device.id());
        PushTestRecord existing = outbox.findExistingDeviceTest(device.id(), requestId).orElse(null);
        if (existing != null) {
            if ("PENDING".equals(existing.status()) || "PROCESSING".equals(existing.status())) {
                events.publishEvent(new PushOutboxChanged());
            }
            return existing;
        }
        if (!pushy.isConfigured()) {
            throw new PushApiException(503, "PUSH_NOT_CONFIGURED",
                    "Wysyłanie powiadomień nie jest jeszcze skonfigurowane.");
        }
        Endpoint endpoint = endpoints.findActive(device.id()).orElseThrow(() ->
                new PushApiException(409, "PUSH_ENDPOINT_REQUIRED", "Najpierw zarejestruj token powiadomień."));
        PushTestRecord queued = outbox.enqueueTest(endpoint.id(), requestId, properties.getTestTtl());
        events.publishEvent(new PushOutboxChanged());
        return queued;
    }

    @Transactional(readOnly = true)
    public PushTestRecord findTest(DeviceRecord device, UUID eventId) {
        requireAndroid(device);
        return outbox.findTest(device.id(), eventId).orElseThrow(() ->
                new PushApiException(404, "PUSH_TEST_NOT_FOUND", "Nie znaleziono tego testu."));
    }

    private void lock(UUID deviceId) {
        if (!endpoints.lockDevice(deviceId)) {
            throw new PushApiException(401, "UNAUTHORIZED", "Wymagany jest poprawny token urządzenia.");
        }
    }

    private void requireAndroid(DeviceRecord device) {
        if (!"ANDROID".equals(device.platformCode())) {
            throw new PushApiException(422, "PUSH_PLATFORM_UNSUPPORTED",
                    "Testy powiadomień są obecnie dostępne na Androidzie.");
        }
    }

}
