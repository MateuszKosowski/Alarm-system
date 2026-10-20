package pl.schoolalarm.backend.controller;

import jakarta.validation.Valid;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import pl.schoolalarm.backend.dto.MembershipInvitationRequest;
import pl.schoolalarm.backend.dto.MembershipInvitationResponse;
import pl.schoolalarm.backend.service.DeviceService;

@RestController
@RequestMapping(path = "/api/join-invitations", produces = MediaType.APPLICATION_JSON_VALUE)
public class MembershipInvitationController {
    private final DeviceService devices;

    public MembershipInvitationController(DeviceService devices) {
        this.devices = devices;
    }

    @PostMapping(path = "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MembershipInvitationResponse preview(@Valid @RequestBody MembershipInvitationRequest request) {
        return devices.preview(request.code());
    }
}
