package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.dto.DeviceJoinRequest;
import pl.schoolalarm.backend.dto.DeviceJoinResponse;
import pl.schoolalarm.backend.dto.DeviceResponse;
import pl.schoolalarm.backend.dto.PersonResponse;
import pl.schoolalarm.backend.model.DeviceJoinInvitation;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PersonRecord;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.repository.PersonRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

@Service
public class DeviceService {

    private static final Set<String> JOINING_ROLES = Set.of("STUDENT", "TEACHER");

    private final DeviceRepository repository;
    private final DeviceApiTokenService tokens;
    private final PersonRepository persons;
    private final PersonNameValidator names;

    public DeviceService(DeviceRepository repository, DeviceApiTokenService tokens,
                         PersonRepository persons, PersonNameValidator names) {
        this.repository = repository;
        this.tokens = tokens;
        this.persons = persons;
        this.names = names;
    }

    @Transactional
    public DeviceJoinResponse join(DeviceJoinRequest request) {
        DeviceJoinInvitation invitation = repository.findJoinInvitation(request.code())
                .orElseThrow(InvalidJoinCodeException::new);
        if (!JOINING_ROLES.contains(invitation.roleCode())
                || invitation.expiresAt() != null && !invitation.expiresAt().isAfter(Instant.now())) {
            throw new InvalidJoinCodeException();
        }
        short platformId = repository.findPlatformId(request.platform())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        PersonRecord person = null;
        if ("TEACHER".equals(invitation.roleCode())) {
            String firstName = names.normalize(request.firstName());
            String lastName = names.normalize(request.lastName());
            person = persons.create(invitation.schoolId(), firstName, lastName);
        }
        String token = tokens.generate();
        DeviceRecord device = repository.create(invitation.schoolId(), platformId, invitation.roleId(),
                tokens.hash(token), person == null ? null : person.id());
        return new DeviceJoinResponse(device.id(), device.schoolId(), device.schoolName(), device.roleCode(),
                device.platformCode(), device.createdAt(), token, PersonResponse.from(device.person()));
    }

    public DeviceResponse details(DeviceRecord device) {
        return new DeviceResponse(device.id(), device.schoolId(), device.schoolName(), device.roleCode(),
                device.platformCode(), device.createdAt(), PersonResponse.from(device.person()));
    }
}
