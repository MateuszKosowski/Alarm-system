package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.Set;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.dto.DeviceJoinRequest;
import pl.schoolalarm.backend.dto.DeviceJoinResponse;
import pl.schoolalarm.backend.dto.DeviceResponse;
import pl.schoolalarm.backend.dto.PersonResponse;
import pl.schoolalarm.backend.dto.MembershipInvitationResponse;
import pl.schoolalarm.backend.model.DeviceJoinInvitation;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PersonRecord;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.model.PushBindingChanged;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.repository.PersonRepository;
import pl.schoolalarm.backend.repository.MembershipJoinRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

@Service
public class DeviceService {

    private static final Set<String> JOINING_ROLES = Set.of("STUDENT", "TEACHER");

    private final DeviceRepository repository;
    private final DeviceApiTokenService tokens;
    private final PersonRepository persons;
    private final PersonNameValidator names;
    private final MembershipJoinRepository attempts;
    private final MembershipJoinRecovery recovery;
    private final ApplicationEventPublisher events;

    public DeviceService(DeviceRepository repository, DeviceApiTokenService tokens,
                         PersonRepository persons, PersonNameValidator names,
                         MembershipJoinRepository attempts, MembershipJoinRecovery recovery,
                         ApplicationEventPublisher events) {
        this.repository = repository;
        this.tokens = tokens;
        this.persons = persons;
        this.names = names;
        this.attempts = attempts;
        this.recovery = recovery;
        this.events = events;
    }

    @Transactional
    public DeviceJoinResponse join(DeviceJoinRequest request) {
        recovery.validate(request);
        if (request.requestId() != null) {
            attempts.lockAttempt(request.requestId());
            MembershipJoinRepository.Attempt existing = attempts.find(request.requestId()).orElse(null);
            if (existing != null) {
                if (!recovery.matches(existing.recoveryHash(), recovery.recoveryHash(request.recoveryToken()))
                        || !recovery.matches(existing.requestHash(), recovery.requestHash(request))) {
                    throw new MembershipApiException(409, "JOIN_ATTEMPT_CONFLICT",
                            "Ta próba dołączenia ma już inne dane. Rozpocznij nową próbę.");
                }
                String token = recovery.apiToken(request.requestId(), request.recoveryToken());
                DeviceRecord device = repository.findByTokenHash(tokens.hash(token))
                        .filter(record -> record.id().equals(existing.deviceId()))
                        .orElseThrow(() -> new MembershipApiException(409, "JOIN_ATTEMPT_REVOKED",
                                "Dostęp tej instalacji został już zakończony. Zeskanuj nowe zaproszenie."));
                return joined(device, token);
            }
        }
        DeviceJoinInvitation invitation = validInvitation(request.code());
        short platformId = repository.findPlatformId(request.platform())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        PersonRecord person = null;
        if ("TEACHER".equals(invitation.roleCode())) {
            String firstName = names.normalize(request.firstName());
            String lastName = names.normalize(request.lastName());
            person = persons.create(invitation.schoolId(), firstName, lastName);
        }
        String token = request.requestId() == null ? tokens.generate()
                : recovery.apiToken(request.requestId(), request.recoveryToken());
        DeviceRecord device = repository.create(invitation.schoolId(), platformId, invitation.roleId(),
                tokens.hash(token), person == null ? null : person.id());
        if (request.requestId() != null) {
            attempts.save(request.requestId(), recovery.recoveryHash(request.recoveryToken()),
                    recovery.requestHash(request), device.id());
        }
        return joined(device, token);
    }

    @Transactional
    public MembershipInvitationResponse preview(String code) {
        DeviceJoinInvitation invitation = validInvitation(code);
        String schoolName = repository.findSchoolName(invitation.schoolId())
                .orElseThrow(InvalidJoinCodeException::new);
        return new MembershipInvitationResponse(invitation.schoolId(), schoolName, invitation.roleCode(),
                invitation.expiresAt());
    }

    @Transactional
    public void leave(DeviceRecord device) {
        if (!repository.lockActiveDevice(device.id())) {
            throw new MembershipApiException(401, "UNAUTHORIZED", "Dostęp tej instalacji został zakończony.");
        }
        repository.revoke(device.id());
        events.publishEvent(new PushOutboxChanged());
        events.publishEvent(new PushBindingChanged());
    }

    private DeviceJoinInvitation validInvitation(String code) {
        DeviceJoinInvitation invitation = repository.findJoinInvitation(code)
                .orElseThrow(InvalidJoinCodeException::new);
        if (!JOINING_ROLES.contains(invitation.roleCode())
                || invitation.expiresAt() != null && !invitation.expiresAt().isAfter(Instant.now())) {
            throw new InvalidJoinCodeException();
        }
        return invitation;
    }

    private DeviceJoinResponse joined(DeviceRecord device, String token) {
        return new DeviceJoinResponse(device.id(), device.schoolId(), device.schoolName(), device.roleCode(),
                device.platformCode(), device.createdAt(), token, PersonResponse.from(device.person()));
    }

    public DeviceResponse details(DeviceRecord device) {
        return new DeviceResponse(device.id(), device.schoolId(), device.schoolName(), device.roleCode(),
                device.platformCode(), device.createdAt(), PersonResponse.from(device.person()));
    }
}
