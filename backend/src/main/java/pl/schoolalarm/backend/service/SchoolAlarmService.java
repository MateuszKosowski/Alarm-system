package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import pl.schoolalarm.backend.config.SchoolAlarmProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.dto.SchoolAlarmCommandResponse;
import pl.schoolalarm.backend.dto.SchoolAlarmReceiptRequest;
import pl.schoolalarm.backend.dto.SchoolAlarmStatusResponse;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.repository.SchoolAlarmRepository;
import pl.schoolalarm.backend.repository.SchoolAlarmRepository.ExistingCommand;

@Service
public class SchoolAlarmService {
    private static final String CANCEL_MESSAGE = "Alarm testowy został odwołany.";
    private final SchoolAlarmRepository alarms;
    private final SchoolAlarmProperties properties;
    private final PushyClient pushy;
    private final ApplicationEventPublisher events;
    private final PushyProperties pushyProperties;

    public SchoolAlarmService(SchoolAlarmRepository alarms, SchoolAlarmProperties properties,
            PushyClient pushy, ApplicationEventPublisher events, PushyProperties pushyProperties) {
        this.alarms = alarms;
        this.properties = properties;
        this.pushy = pushy;
        this.events = events;
        this.pushyProperties = pushyProperties;
        if (properties.getDeliveryTtl().toSeconds() > pushyProperties.getMaxTestTtlSeconds()
                || properties.getCancelDeliveryTtl().toSeconds() > pushyProperties.getMaxTestTtlSeconds()) {
            throw new IllegalStateException("School alarm delivery TTL must fit PUSH_TEST_MAX_TTL_SECONDS");
        }
    }

    @Transactional(readOnly = true)
    public SchoolAlarmStatusResponse status(DeviceRecord device) {
        Instant now = alarms.now();
        Instant tombstonesSince = now.minusSeconds((long) pushyProperties.getMaxTestTtlSeconds()
                + pushyProperties.getClockSkewSeconds());
        return new SchoolAlarmStatusResponse(now,
                alarms.status(device.schoolId(), now, tombstonesSince, properties.getRecentLimit()),
                "TEACHER".equals(device.roleCode()), Math.toIntExact(properties.getCancelledDisplayTtl().toSeconds()));
    }

    @Transactional(readOnly = true)
    public SchoolAlarmCommandResponse command(DeviceRecord device, UUID requestId) {
        return alarms.command(device.id(), requestId).map(ExistingCommand::response).orElseThrow(() ->
                new PushApiException(404, "ALARM_COMMAND_NOT_FOUND", "Nie znaleziono tego polecenia urządzenia."));
    }

    @Transactional
    public SchoolAlarmCommandResponse startTest(DeviceRecord device, UUID requestId) {
        alarms.lockSchool(device.schoolId());
        alarms.lockTeacher(device);
        ExistingCommand previous = alarms.command(device.id(), requestId).orElse(null);
        if (previous != null) return repeated(previous, "START", null);
        configured();
        Instant now = alarms.now();
        if (alarms.hasActiveTest(device.schoolId(), now)) {
            throw new PushApiException(409, "ALARM_ALREADY_ACTIVE", "W tej szkole trwa już alarm testowy.");
        }
        alarms.consume(device.id(), "START", properties.getStartCapacity(), properties.getStartRefill());
        UUID eventId = UUID.randomUUID();
        Instant expiry = now.plus(properties.getAlarmTtl());
        UUID alarmId = alarms.createTest(device, eventId, now, expiry);
        int queued = alarms.enqueue(device.schoolId(), alarmId, eventId, "START", 1,
                "Alarm testowy — to tylko próba.", now, minimum(expiry, now.plus(properties.getDeliveryTtl())));
        var response = new SchoolAlarmCommandResponse(alarmId, eventId, "ACTIVE", 1, queued, expiry);
        alarms.saveCommand(device.id(), requestId, "START", response);
        events.publishEvent(new PushOutboxChanged());
        return response;
    }

    @Transactional
    public SchoolAlarmCommandResponse cancel(DeviceRecord device, UUID alarmId, UUID requestId) {
        alarms.lockSchool(device.schoolId());
        alarms.lockTeacher(device);
        ExistingCommand previous = alarms.command(device.id(), requestId).orElse(null);
        if (previous != null) return repeated(previous, "CANCEL", alarmId);
        Instant now = alarms.now();
        var alarm = alarms.lockAlarm(device.schoolId(), alarmId, now).orElseThrow(() ->
                new PushApiException(404, "ALARM_NOT_FOUND", "Nie znaleziono tego alarmu w Twojej szkole."));
        if ("CANCELLED".equals(alarm.status())) {
            var response = new SchoolAlarmCommandResponse(alarmId, alarm.eventId(), "CANCELLED", 2,
                    alarms.recipientCount(alarmId, "CANCEL"), alarm.expiresAt());
            alarms.saveCommand(device.id(), requestId, "CANCEL", response);
            return response;
        }
        if ("EXPIRED".equals(alarm.status())) {
            throw new PushApiException(409, "ALARM_EXPIRED", "Ten alarm już wygasł.");
        }
        // Persist cancellation even if provider configuration is temporarily unavailable.
        alarms.consume(device.id(), "CANCEL", properties.getCancelCapacity(), properties.getCancelRefill());
        UUID eventId = UUID.randomUUID();
        alarms.cancel(alarmId, eventId, device.id(), now);
        int queued = alarms.enqueue(device.schoolId(), alarmId, eventId, "CANCEL", 2, CANCEL_MESSAGE,
                now, now.plus(properties.getCancelDeliveryTtl()));
        var response = new SchoolAlarmCommandResponse(alarmId, eventId, "CANCELLED", 2, queued, alarm.expiresAt());
        alarms.saveCommand(device.id(), requestId, "CANCEL", response);
        events.publishEvent(new PushOutboxChanged());
        return response;
    }

    @Transactional
    public void receipt(DeviceRecord device, SchoolAlarmReceiptRequest body) {
        alarms.lockMember(device.id());
        if (!alarms.canAcknowledge(device, body.eventUuid(), body.source())) {
            throw new PushApiException(404, "ALARM_EVENT_NOT_FOUND", "Nie znaleziono tego zdarzenia dla urządzenia.");
        }
        alarms.receipt(device.id(), body.eventUuid(), body.source(), body.stage());
    }

    private SchoolAlarmCommandResponse repeated(ExistingCommand command, String action, UUID alarmId) {
        if (!action.equals(command.action()) || (alarmId != null && !alarmId.equals(command.response().alarmId()))) {
            throw new PushApiException(409, "REQUEST_ID_CONFLICT", "Ten identyfikator żądania dotyczy innej operacji.");
        }
        events.publishEvent(new PushOutboxChanged());
        return command.response();
    }

    private void configured() {
        if (!pushy.isConfigured()) {
            throw new PushApiException(503, "PUSH_NOT_CONFIGURED", "Wysyłanie powiadomień nie jest skonfigurowane.");
        }
    }

    private static Instant minimum(Instant first, Instant second) { return first.isBefore(second) ? first : second; }
}
