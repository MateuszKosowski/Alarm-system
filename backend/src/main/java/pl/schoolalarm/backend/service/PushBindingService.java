package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.schoolalarm.backend.config.PushBindingProperties;
import pl.schoolalarm.backend.dto.PushEndpointResponse;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushBindingChanged;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.repository.PushBindingRepository;
import pl.schoolalarm.backend.repository.PushBindingRepository.Challenge;
import pl.schoolalarm.backend.repository.PushEndpointRepository;
import pl.schoolalarm.backend.repository.PushEndpointRepository.Endpoint;
import pl.schoolalarm.backend.repository.PushOutboxRepository;
import pl.schoolalarm.backend.security.PushBindingSecrets;

@Service
public class PushBindingService {
    private final PushBindingRepository bindings;
    private final PushEndpointRepository endpoints;
    private final DeviceRepository devices;
    private final PushOutboxRepository outbox;
    private final PushBindingSecrets secrets;
    private final PushBindingProperties properties;
    private final PushyClient pushy;
    private final ApplicationEventPublisher events;

    public PushBindingService(PushBindingRepository bindings, PushEndpointRepository endpoints,
            DeviceRepository devices, PushOutboxRepository outbox, PushBindingSecrets secrets,
            PushBindingProperties properties, PushyClient pushy, ApplicationEventPublisher events) {
        this.bindings=bindings; this.endpoints=endpoints; this.devices=devices; this.outbox=outbox;
        this.secrets=secrets; this.properties=properties; this.pushy=pushy; this.events=events;
    }

    @Transactional
    public PushEndpointResponse initiate(DeviceRecord device, String token, UUID requestId) {
        requireAndroid(device);
        String digest=PushBindingSecrets.hash(token);
        bindings.lockToken(digest);
        requireMember(device.id(), null);
        Challenge existing=requestId==null ? null : bindings.find(device.id(),requestId,true).orElse(null);
        if (existing!=null && !existing.tokenHash().equals(digest)) throw invalid();
        Endpoint route=endpoints.findByToken(endpoints.pushyProviderId(),token).orElse(null);
        if (route!=null && route.active() && route.deviceId().equals(device.id())) {
            return PushEndpointResponse.active(requestId);
        }
        if (requestId==null) throw new PushApiException(409,"PUSH_VERIFICATION_REQUIRED",
                "Zaktualizuj aplikację, aby potwierdzić odbiór powiadomień.");
        if (existing!=null) {
            requirePending(existing, bindings.now());
            if (!expectedRoute(existing,route)) throw conflict();
            events.publishEvent(new PushBindingChanged());
            return pending(existing);
        }
        if (!pushy.isConfigured()) throw new PushApiException(503,"PUSH_NOT_CONFIGURED",
                "Wysyłanie powiadomień nie jest jeszcze skonfigurowane.");
        long retry=bindings.reserveToken(digest);
        if (retry>0) throw new PushApiException(429,"PUSH_RATE_LIMITED",
                "Zbyt wiele prób konfiguracji powiadomień. Spróbuj ponownie później.",retry);
        Instant now=bindings.now();
        String nonce=secrets.nonce();
        Challenge created=bindings.create(device.id(),requestId,token,digest,route,PushBindingSecrets.hash(nonce),
                secrets.encrypt(device.id(),requestId,digest,nonce),now,now.plus(properties.getTtl()));
        events.publishEvent(new PushBindingChanged());
        return pending(created);
    }

    @Transactional
    public PushEndpointResponse confirm(DeviceRecord device, UUID requestId, String nonce) {
        requireAndroid(device);
        Challenge snapshot=bindings.find(device.id(),requestId,false).orElseThrow(PushBindingService::invalid);
        bindings.lockToken(snapshot.tokenHash());
        requireMember(device.id(),snapshot.expectedOwnerId());
        Challenge challenge=bindings.find(device.id(),requestId,true).orElseThrow(PushBindingService::invalid);
        if (!PushBindingSecrets.matches(nonce,challenge.nonceHash())) throw invalid();
        Endpoint current=endpoints.findByToken(endpoints.pushyProviderId(),challenge.token()).orElse(null);
        if ("CONFIRMED".equals(challenge.status())) {
            if (current!=null && current.active() && device.id().equals(current.deviceId())
                    && current.id().equals(challenge.confirmedEndpointId())) return PushEndpointResponse.active(requestId);
            throw conflict();
        }
        requirePending(challenge,bindings.now());
        if (!expectedRoute(challenge,current)) throw conflict();

        // A receives no mutation until the new authenticated installation proves delivery of this exact challenge.
        if (current!=null && !current.deviceId().equals(device.id())) {
            devices.revoke(current.deviceId());
            endpoints.releaseDevice(current.deviceId());
        }
        Endpoint previous=endpoints.findActive(device.id()).orElse(null);
        if (previous!=null) {
            outbox.skipPendingForEndpoint(previous.id());
            endpoints.setActive(previous.id(),false);
        }
        if (current!=null) endpoints.release(current.id());
        UUID endpoint=endpoints.create(device.id(),endpoints.pushyProviderId(),challenge.token());
        bindings.confirmed(challenge,endpoint);
        bindings.rejectOtherAttempts(challenge.tokenHash(),challenge.id());
        events.publishEvent(new PushOutboxChanged());
        events.publishEvent(new PushBindingChanged());
        return PushEndpointResponse.active(requestId);
    }

    private PushEndpointResponse pending(Challenge challenge) {
        return PushEndpointResponse.pending(challenge.requestId(),challenge.expiresAt(),
                Math.max(5,properties.getRetryDelay().toSeconds()));
    }
    private void requireMember(UUID device,UUID previous) {
        if (!bindings.lockMembers(device,previous)) throw new PushApiException(401,"UNAUTHORIZED",
                "Wymagany jest poprawny token urządzenia.");
    }
    private static void requirePending(Challenge challenge, Instant now) {
        if ("EXPIRED".equals(challenge.status()) || !now.isBefore(challenge.expiresAt()))
            throw new PushApiException(410,"PUSH_REGISTRATION_EXPIRED","Potwierdzenie powiadomień wygasło. Ponów konfigurację.");
        if (!"PENDING".equals(challenge.status())) throw conflict();
    }
    private static boolean expectedRoute(Challenge challenge,Endpoint route) {
        return route==null ? challenge.expectedEndpointId()==null
                : Objects.equals(challenge.expectedEndpointId(),route.id())
                    && Objects.equals(challenge.expectedEndpointVersion(),route.bindingVersion())
                    && Objects.equals(challenge.expectedOwnerId(),route.deviceId());
    }
    private static void requireAndroid(DeviceRecord device) {
        if (!"ANDROID".equals(device.platformCode())) throw new PushApiException(422,"PUSH_PLATFORM_UNSUPPORTED",
                "Konfiguracja powiadomień jest obecnie dostępna na Androidzie.");
    }
    private static PushApiException invalid() {
        return new PushApiException(400,"INVALID_REQUEST","Nie można potwierdzić tych danych powiadomień.");
    }
    private static PushApiException conflict() {
        return new PushApiException(409,"PUSH_REGISTRATION_CONFLICT","Konfiguracja powiadomień zmieniła się. Ponów konfigurację.");
    }
}
