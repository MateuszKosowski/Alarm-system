package pl.schoolalarm.backend.service;

import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.model.PushOutboxChanged;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.repository.MembershipPushRecoveryRepository;
import pl.schoolalarm.backend.repository.MembershipPushRecoveryRepository.Installation;

@Service
public class MembershipPushRecoveryService {
    private final MembershipPushRecoveryRepository recovery;
    private final DeviceRepository devices;
    private final ApplicationEventPublisher events;

    public MembershipPushRecoveryService(MembershipPushRecoveryRepository recovery, DeviceRepository devices,
                                         ApplicationEventPublisher events) {
        this.recovery = recovery;
        this.devices = devices;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Installation find(UUID deviceId) {
        return recovery.find(deviceId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public void release(UUID deviceId, String administratorUsername) {
        if (!recovery.lockDevice(deviceId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        devices.revoke(deviceId);
        recovery.release(deviceId, administratorUsername);
        events.publishEvent(new PushOutboxChanged());
    }
}
