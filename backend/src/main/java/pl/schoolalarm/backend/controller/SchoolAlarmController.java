package pl.schoolalarm.backend.controller;

import java.util.UUID;
import java.util.regex.Pattern;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import pl.schoolalarm.backend.dto.PushTestRequest;
import pl.schoolalarm.backend.dto.SchoolAlarmCommandResponse;
import pl.schoolalarm.backend.dto.SchoolAlarmReceiptRequest;
import pl.schoolalarm.backend.dto.SchoolAlarmStatusResponse;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.service.PushApiException;
import pl.schoolalarm.backend.service.SchoolAlarmService;

@RestController
public class SchoolAlarmController {
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private final SchoolAlarmService alarms;

    public SchoolAlarmController(SchoolAlarmService alarms) { this.alarms = alarms; }

    @GetMapping(path = "/api/alarms/status", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SchoolAlarmStatusResponse> status(@AuthenticationPrincipal DeviceRecord device) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(alarms.status(device));
    }

    @GetMapping(path = "/api/alarms/commands/{requestId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SchoolAlarmCommandResponse> command(@AuthenticationPrincipal DeviceRecord device,
            @PathVariable String requestId) {
        if (!UUID_FORMAT.matcher(requestId).matches()) {
            throw new PushApiException(400, "INVALID_REQUEST", "Podaj poprawny identyfikator polecenia.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(alarms.command(device, UUID.fromString(requestId)));
    }

    @PostMapping(path = "/api/alarms/test", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SchoolAlarmCommandResponse> start(@AuthenticationPrincipal DeviceRecord device,
            @Valid @RequestBody PushTestRequest body) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(alarms.startTest(device, body.requestUuid()));
    }

    @PostMapping(path = "/api/alarms/{alarmId}/cancel", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SchoolAlarmCommandResponse> cancel(@AuthenticationPrincipal DeviceRecord device,
            @PathVariable String alarmId, @Valid @RequestBody PushTestRequest body) {
        if (!UUID_FORMAT.matcher(alarmId).matches()) {
            throw new PushApiException(400, "INVALID_REQUEST", "Podaj poprawny identyfikator alarmu.");
        }
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(alarms.cancel(device, UUID.fromString(alarmId), body.requestUuid()));
    }

    @PostMapping(path = "/api/devices/me/notification-receipts", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> receipt(@AuthenticationPrincipal DeviceRecord device,
            @Valid @RequestBody SchoolAlarmReceiptRequest body) {
        alarms.receipt(device, body);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
