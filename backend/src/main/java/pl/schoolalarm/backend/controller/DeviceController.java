package pl.schoolalarm.backend.controller;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import pl.schoolalarm.backend.dto.DeviceJoinRequest;
import pl.schoolalarm.backend.dto.DeviceJoinResponse;
import pl.schoolalarm.backend.dto.DeviceResponse;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.service.DeviceService;

@RestController
@RequestMapping(path = "/api/devices", produces = MediaType.APPLICATION_JSON_VALUE)
public class DeviceController {

    private final DeviceService devices;

    public DeviceController(DeviceService devices) {
        this.devices = devices;
    }

    @PostMapping(path = "/join", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DeviceJoinResponse join(@Valid @RequestBody DeviceJoinRequest request) {
        return devices.join(request);
    }

    @GetMapping("/me")
    public DeviceResponse me(@AuthenticationPrincipal DeviceRecord device) {
        return devices.details(device);
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal DeviceRecord device) {
        devices.leave(device);
    }
}
