package pl.schoolalarm.backend.dto;

import java.time.Instant;
import java.util.List;
import pl.schoolalarm.backend.model.SchoolAlarmRecord;

public record SchoolAlarmStatusResponse(Instant serverTime, List<SchoolAlarmRecord> alarms,
        boolean canManageAlarms, int cancelledDisplaySeconds) {
}
