package pl.schoolalarm.backend.controller;

import java.net.URI;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import pl.schoolalarm.backend.dto.PushEndpointRequest;
import pl.schoolalarm.backend.dto.PushBindingConfirmation;
import pl.schoolalarm.backend.dto.PushEndpointResponse;
import pl.schoolalarm.backend.dto.PushTestRequest;
import pl.schoolalarm.backend.dto.PushTestResponse;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.service.DevicePushService;
import pl.schoolalarm.backend.service.PushBindingService;
import pl.schoolalarm.backend.service.PushApiException;

@RestController
@RequestMapping(path = "/api/devices/me", produces = MediaType.APPLICATION_JSON_VALUE)
public class DevicePushController {
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private final DevicePushService devices;
    private final PushBindingService bindings;

    public DevicePushController(DevicePushService devices, PushBindingService bindings) {
        this.devices = devices;
        this.bindings = bindings;
    }

    @PutMapping(path = "/push-endpoint", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PushEndpointResponse> register(@AuthenticationPrincipal DeviceRecord device,
            @Valid @RequestBody PushEndpointRequest body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bindings.initiate(device, body.token(), body.requestUuid()));
    }

    @PostMapping(path = "/push-endpoint/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PushEndpointResponse> confirm(@AuthenticationPrincipal DeviceRecord device,
            @Valid @RequestBody PushBindingConfirmation body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bindings.confirm(device, body.requestUuid(), body.nonce()));
    }

    @DeleteMapping("/push-endpoint")
    public ResponseEntity<Void> unregister(@AuthenticationPrincipal DeviceRecord device) {
        devices.unregister(device);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(path = "/push-tests", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PushTestResponse> test(@AuthenticationPrincipal DeviceRecord device,
            @Valid @RequestBody PushTestRequest body) {
        PushTestResponse result = PushTestResponse.from(devices.enqueueTest(device, body.requestUuid()));
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .location(URI.create("/api/devices/me/push-tests/" + result.eventId())).body(result);
    }

    @GetMapping("/push-tests/{eventId}")
    public ResponseEntity<PushTestResponse> status(@AuthenticationPrincipal DeviceRecord device,
            @PathVariable String eventId) {
        if (!UUID_FORMAT.matcher(eventId).matches()) {
            throw new PushApiException(400, "INVALID_REQUEST", "Podaj poprawny identyfikator testu.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(PushTestResponse.from(devices.findTest(device, UUID.fromString(eventId))));
    }

}
