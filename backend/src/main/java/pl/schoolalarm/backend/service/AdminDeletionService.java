package pl.schoolalarm.backend.service;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.config.AdminDisplayProperties;
import pl.schoolalarm.backend.dto.AdminDeletionPreview;
import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.model.PushBindingChanged;
import pl.schoolalarm.backend.repository.AdminDeletionRepository;
import pl.schoolalarm.backend.repository.AdminDeletionRepository.Installation;
import pl.schoolalarm.backend.repository.AdminDeletionRepository.Invitation;

@Service
public class AdminDeletionService {
    private static final Logger log = LoggerFactory.getLogger(AdminDeletionService.class);
    private final AdminDeletionRepository repository;
    private final ApplicationEventPublisher events;
    private final MobileStatePushService statePush;
    private final DateTimeFormatter dateFormat;

    public AdminDeletionService(AdminDeletionRepository repository, ApplicationEventPublisher events,
            AdminDisplayProperties displayProperties, MobileStatePushService statePush) {
        this.repository = repository;
        this.events = events;
        this.statePush = statePush;
        this.dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                .withZone(displayProperties.getDisplayZone());
    }

    @Transactional(readOnly = true)
    public AdminDeletionPreview schoolPreview(UUID id) {
        String name = school(id, false);
        return new AdminDeletionPreview("school", id, name, name, name, repository.schoolCounts(id),
                "/admin/schools", "/admin/schools/" + id + "/delete", null, null);
    }

    @Transactional(readOnly = true)
    public AdminDeletionPreview devicePreview(UUID id) {
        Installation device = device(id, false);
        return new AdminDeletionPreview("device", id, id.toString(), device.schoolName(), id.toString(),
                repository.deviceCounts(device), "/admin/records/devices", "/admin/devices/" + id + "/delete",
                null, null);
    }

    @Transactional(readOnly = true)
    public AdminDeletionPreview joinCodePreview(UUID id) {
        Invitation invitation = joinCode(id, false);
        String role = switch (invitation.roleCode()) {
            case "STUDENT" -> "Uczeń";
            case "TEACHER" -> "Nauczyciel";
            default -> invitation.roleCode();
        };
        return new AdminDeletionPreview("join-code", id, "Kod QR", invitation.schoolName(), "USUŃ",
                List.of(), "/admin/join-codes", "/admin/join-codes/" + id + "/delete",
                role, dateFormat.format(invitation.createdAt()));
    }

    @Transactional
    public void deleteSchool(UUID id, String confirmation, String administrator) {
        String name = school(id, true);
        confirm(name, confirmation);
        repository.lockSchoolDevices(id);
        statePush.schoolChanged(id);
        repository.deleteSchool(id);
        events.publishEvent(new PushOutboxChanged());
        events.publishEvent(new PushBindingChanged());
        log.info("Administrator {} deleted school {} and its related data", administrator, id);
    }

    @Transactional
    public void deleteDevice(UUID id, String confirmation, String administrator) {
        confirm(id.toString(), confirmation);
        Installation beforeLock = device(id, false);
        school(beforeLock.schoolId(), true);
        Installation locked = device(id, true);
        statePush.deviceChanged(locked.schoolId(), locked.id());
        repository.deleteDevice(locked);
        events.publishEvent(new PushOutboxChanged());
        events.publishEvent(new PushBindingChanged());
        log.info("Administrator {} deleted installation {} from school {}", administrator, id, locked.schoolId());
    }

    @Transactional
    public void deleteJoinCode(UUID id, String confirmation, String administrator) {
        Invitation beforeLock = joinCode(id, false);
        confirm("USUŃ", confirmation);
        // Use the same school -> invitation lock order as joining and school deletion.
        // A join that committed first keeps its membership; later joins see an invalid code.
        school(beforeLock.schoolId(), true);
        Invitation locked = joinCode(id, true);
        repository.deleteJoinCode(locked.id());
        log.info("Administrator {} deleted invitation {} from school {}", administrator, id, locked.schoolId());
    }

    private String school(UUID id, boolean lock) {
        return repository.school(id, lock).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Installation device(UUID id, boolean lock) {
        return repository.device(id, lock).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Invitation joinCode(UUID id, boolean lock) {
        return repository.joinCode(id, lock).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void confirm(String expected, String actual) {
        if (!expected.equals(actual)) throw new ConfirmationMismatch();
    }

    public static final class ConfirmationMismatch extends RuntimeException { }
}
