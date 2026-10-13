package pl.schoolalarm.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import pl.schoolalarm.backend.config.AdminDisplayProperties;
import pl.schoolalarm.backend.config.AdminTableCatalog;
import pl.schoolalarm.backend.config.JoinCodeProperties;
import pl.schoolalarm.backend.dto.SchoolJoinCodeView;
import pl.schoolalarm.backend.model.AdminTableDefinition;
import pl.schoolalarm.backend.model.SchoolJoinCodeRecord;
import pl.schoolalarm.backend.repository.AdminRepository;
import pl.schoolalarm.backend.repository.SchoolJoinCodeRepository;

class AdminDisplayZoneTest {
    @ParameterizedTest
    @CsvSource({"UTC, 01.07.2026 12:00:00", "Europe/Warsaw, 01.07.2026 14:00:00"})
    void recordBrowserUsesTheConfiguredZoneForEveryDatabaseTimestampType(String zone, String expected) {
        AdminDisplayProperties properties = new AdminDisplayProperties();
        properties.setDisplayZone(ZoneId.of(zone));
        AdminRepository repository = mock(AdminRepository.class);
        AdminTableCatalog catalog = new AdminTableCatalog();
        AdminTableDefinition table = catalog.table("schools");
        Instant instant = Instant.parse("2026-07-01T12:00:00Z");
        when(repository.count(table)).thenReturn(3L);
        when(repository.findPage(table, 10, 0)).thenReturn(List.of(
                Map.of("created_at", instant),
                Map.of("created_at", Timestamp.from(instant)),
                Map.of("created_at", instant.atOffset(ZoneOffset.ofHours(3)))));
        AdminDataService service = new AdminDataService(repository, catalog, properties);

        assertThat(service.page("schools", 0, 10).rows()).extracting(row -> row.get("created_at"))
                .containsExactly(expected, expected, expected);
    }

    @Test
    void invitationDetailsUseTheConfiguredZoneForCreationAndExpiry() {
        AdminDisplayProperties properties = new AdminDisplayProperties();
        properties.setDisplayZone(ZoneId.of("UTC"));
        SchoolJoinCodeRepository repository = mock(SchoolJoinCodeRepository.class);
        UUID id = UUID.randomUUID();
        Instant created = Instant.parse("2026-07-01T12:00:00Z");
        when(repository.find(id)).thenReturn(Optional.of(new SchoolJoinCodeRecord(id, UUID.randomUUID(), "School",
                (short) 1, "STUDENT", "test-code", created, created.plusSeconds(3600))));
        SchoolJoinCodeService service = new SchoolJoinCodeService(repository, new JoinCodeProperties(), properties);

        SchoolJoinCodeView view = service.find(id);

        assertThat(view.createdAt()).isEqualTo("01.07.2026 12:00:00");
        assertThat(view.expiresAt()).isEqualTo("01.07.2026 13:00:00");
    }
}
